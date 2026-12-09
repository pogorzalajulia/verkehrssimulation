package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.traffic.sensor.PhaseDemand;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * Adaptive Signalsteuerung (Abschnitt 6.3/6.3.1, Interviewpunkte 11, 13–15) als explizite
 * Zustandsmaschine: Grün → Gelb (3 s) → Alles-Rot (2 s) → nächste Auswahl, ohne Anforderung
 * Alles-Rot-Ruhe.
 *
 * <p><b>Auswertung</b> einmal je Modellsekunde aus dem zuletzt übergebenen Messsatz. Je Phase:
 * {@code Rang = 2·Q + A + min(W, 120)/15} mit Q wartenden, A ankommenden Fahrzeugen und W dem Alter der
 * ältesten ausstehenden Anforderung. Gleichstand: älteste Anforderung, dann feste Phasenreihenfolge.</p>
 *
 * <p><b>Schalten:</b> Grün dauert mindestens 15 s; vorher wird nur die kommende Anforderung bestimmt.
 * Ab 15 s löst eine stärker bewertete unverträgliche Nachfrage den Wechsel aus. Die Phase, für die
 * das Grün beendet wird, ist vorgemerkt und erhält nach Gelb und Alles-Rot Grün – auch wenn die
 * beendete Phase während der Räumzeit neue Nachfrage meldet (kein Hin- und Herschalten); endet die eigene
 * Nachfrage und wartet sonst niemand, folgt der Übergang in die Ruhe. Spätestens bei 50 s beginnt der
 * Übergang. <b>Fairness:</b> Wartet eine Anforderung seit mindestens 90 s, erhält unter den
 * überfälligen Phasen die mit der ältesten Anforderung als nächste Grün – Mindestgrün und Übergänge
 * bleiben wirksam. Gelb und Alles-Rot werden nie verkürzt.</p>
 *
 * <p><b>Anforderungen</b> entstehen, sobald für eine nicht grüne Phase Nachfrage gemessen wird. Sie
 * enden mit dem Grün der Phase (Bedienung) oder bei einer gesunden Nullmeldung (Wegfall); eine
 * Messlücke („unbekannt“) löscht sie nicht.</p>
 */
public final class AdaptiveSignalController implements SignalController {

    public static final int FAIRNESS_S = 90;
    public static final int WAIT_CAP_S = 120;
    public static final double WAIT_DIVISOR = 15.0;
    /** Zahl der vollständig beobachteten Rotzeiten für die Fahrzeitschätzung. */
    public static final int RED_HISTORY = 5;

    private final String intersectionId;
    private final List<SignalPhase> phases;
    private final SignalTiming timing;
    private Map<String, PhaseDemand> demand = Map.of();
    private final long[] requestSince;
    private final long[] redSince;
    private final boolean[] redComplete;
    private final List<Deque<Integer>> redHistory = new ArrayList<>();

    private Stage stage = Stage.REST;
    private int phaseIndex = -1;
    /** Beim Grünende vorgemerkte nächste Phase (−1: nach der Räumzeit neu wählen). */
    private int pendingNext = -1;
    private String pendingReason = "";
    private long stageStart;
    private long tick = -1;
    private String decision = "Ruhe: noch keine Anforderung";
    /** Phase einer vorgemerkten Einsatzanforderung (−1: keine) und Kurzbeschreibung des Fahrzeugs. */
    private int priorityPhase = -1;
    private String priorityLabel = "";
    private String priorityNote;

    public AdaptiveSignalController(String intersectionId, List<SignalPhase> phases, SignalTiming timing) {
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("Ampel " + intersectionId + " braucht mindestens eine Phase.");
        }
        this.intersectionId = intersectionId;
        this.phases = List.copyOf(phases);
        this.timing = timing;
        this.requestSince = new long[phases.size()];
        this.redSince = new long[phases.size()];
        this.redComplete = new boolean[phases.size()];
        for (int i = 0; i < phases.size(); i++) {
            requestSince[i] = -1;
            redHistory.add(new ArrayDeque<>());
        }
    }

    /** Messsatz für die nächste Auswertung (Phasen-ID → Nachfrage). */
    public void setDemand(Map<String, PhaseDemand> demand) {
        this.demand = Map.copyOf(demand);
    }

    @Override
    public String intersectionId() {
        return intersectionId;
    }

    /**
     * Übernahme an einer sicheren Phasengrenze (Moduswechsel, Wiederanlauf): Die Räumzeit ist
     * abgelaufen, die Steuerung wählt sofort aus dem Ruhezustand. {@code lastGreen} ist die zuletzt
     * grüne Phase oder −1.
     */
    public void resumeAt(long now, int lastGreen) {
        stage = Stage.REST;
        phaseIndex = lastGreen;
        stageStart = now;
        for (int i = 0; i < phases.size(); i++) {
            redSince[i] = now;
            redComplete[i] = false;
        }
        if (lastGreen >= 0) {
            redSince[lastGreen] = now - timing.clearanceS();
        }
        update(now);
    }

    @Override
    public void update(long now) {
        if (tick < 0) {
            for (int i = 0; i < phases.size(); i++) {
                redSince[i] = now;
            }
        }
        tick = now;
        updateRequests(now);
        switch (stage) {
            case GREEN -> decideDuringGreen(now);
            case YELLOW -> {
                if (now - stageStart >= timing.yellowS()) {
                    enter(Stage.ALL_RED, now);
                }
            }
            case ALL_RED -> {
                if (now - stageStart >= timing.allRedS()) {
                    chooseNext(now);
                }
            }
            case REST -> chooseNext(now);
            case OFF -> throw new IllegalStateException("adaptive Steuerung ist nie dunkel");
        }
    }

    /** Sichere Phasengrenze: Die Räumzeit endet zu diesem Tick oder die Anlage ruht. */
    public boolean phaseBoundaryAt(long now) {
        return stage == Stage.REST || (stage == Stage.ALL_RED && now - stageStart >= timing.allRedS());
    }

    /**
     * Führt die Anforderungen weiter, während eine andere Steuerung schaltet (festes Programm,
     * Ersatzprogramm): {@code servedPhase} ist die dort gerade grüne Phase oder −1. So kennt die
     * adaptive Steuerung bei der Übernahme das tatsächliche Alter jeder Anforderung.
     */
    public void trackRequests(long now, int servedPhase) {
        tick = now;
        requestsWith(now, servedPhase);
    }

    private void updateRequests(long now) {
        requestsWith(now, stage == Stage.GREEN ? phaseIndex : -1);
    }

    private void requestsWith(long now, int servedPhase) {
        for (int i = 0; i < phases.size(); i++) {
            PhaseDemand d = demand.get(phases.get(i).id());
            boolean served = i == servedPhase;
            if (served) {
                requestSince[i] = -1;
            } else if (d != null && d.hasDemand()) {
                if (requestSince[i] < 0) {
                    requestSince[i] = now;
                }
            } else if (d != null && d.observed()) {
                requestSince[i] = -1; // gesunde Nullmeldung: Anforderung entfällt
            }
        }
    }

    /**
     * Getrennter Anforderungsweg für Einsatzfahrzeuge (Abschnitt 6.3.1): Die angeforderte Phase wird
     * nach erfülltem Mindestgrün vorgezogen bzw. bei eigenem Grün gehalten (höchstens bis zum
     * Höchstgrün). Gelb und Alles-Rot bleiben unverändert.
     *
     * @param phase Index der angeforderten Phase oder −1
     */
    public void setPriority(int phase, String label) {
        this.priorityPhase = phase;
        this.priorityLabel = label == null ? "" : label;
    }

    /** Liefert und löscht den Hinweis, dass eine Einsatzanforderung eine Entscheidung bestimmt hat. */
    public String drainPriorityNote() {
        String note = priorityNote;
        priorityNote = null;
        return note;
    }

    private void decideDuringGreen(long now) {
        long elapsed = now - stageStart;
        int candidate = bestCandidate(now, phaseIndex);
        String next = candidate < 0 ? "keine" : describeRank(candidate, now);
        if (elapsed < timing.adaptiveMinS()) {
            decision = "Mindestgrün " + phases.get(phaseIndex).label() + ": noch " + (timing.adaptiveMinS() - elapsed)
                    + " s; kommende Anforderung: " + (priorityPhase >= 0 && priorityPhase != phaseIndex
                    ? "Einsatz " + phases.get(priorityPhase).label() + " (" + priorityLabel + ")" : next);
            return;
        }
        if (priorityPhase >= 0 && elapsed < timing.adaptiveMaxS()) {
            if (priorityPhase == phaseIndex) {
                decision = "Einsatzpriorität: " + phases.get(phaseIndex).label() + " bleibt grün für " + priorityLabel
                        + " (höchstens bis " + timing.adaptiveMaxS() + " s)";
                return;
            }
            String reason = "Einsatzpriorität: " + phases.get(priorityPhase).label() + " vorgezogen für " + priorityLabel
                    + " nach " + elapsed + " s " + phases.get(phaseIndex).label();
            priorityNote = reason;
            endGreen(now, priorityPhase, reason);
            return;
        }
        int overdue = oldestOverdue(now, phaseIndex);
        if (elapsed >= timing.adaptiveMaxS()) {
            endGreen(now, overdue >= 0 ? overdue : candidate, "Höchstgrün " + timing.adaptiveMaxS() + " s erreicht; danach "
                    + (overdue >= 0 ? describeRank(overdue, now) : next));
            return;
        }
        if (overdue >= 0) {
            endGreen(now, overdue, "Fairness: " + phases.get(overdue).label() + " wartet seit " + waitOf(overdue, now)
                    + " s (≥ " + FAIRNESS_S + " s)");
            return;
        }
        double own = rank(phaseIndex, now);
        if (candidate >= 0 && rank(candidate, now) > own + 1e-9) {
            endGreen(now, candidate, "Wechsel: " + describeRank(candidate, now) + " > " + describeRank(phaseIndex, now));
            return;
        }
        if (candidate < 0 && !hasDemand(phaseIndex)) {
            endGreen(now, -1, "keine Nachfrage mehr – Übergang in die Ruhe");
            return;
        }
        decision = "verlängert: " + describeRank(phaseIndex, now) + (candidate < 0 ? ", keine andere Anforderung"
                : " ≥ " + describeRank(candidate, now)) + " (höchstens bis " + timing.adaptiveMaxS() + " s)";
    }

    private void endGreen(long now, int next, String reason) {
        decision = reason;
        pendingNext = next;
        pendingReason = reason.startsWith("Fairness") ? "Fairness" : reason.startsWith("Höchstgrün") ? "nach Höchstgrün"
                : "vorgemerkt";
        redSince[phaseIndex] = now;
        redComplete[phaseIndex] = true;
        enter(Stage.YELLOW, now);
    }

    private void chooseNext(long now) {
        if (priorityPhase >= 0) {
            pendingNext = -1;
            decision = "Einsatzpriorität: Grün für " + phases.get(priorityPhase).label() + " (" + priorityLabel + ")";
            if (stage == Stage.REST) {
                priorityNote = decision + " aus der Ruhe";
            }
            if (redComplete[priorityPhase]) {
                Deque<Integer> history = redHistory.get(priorityPhase);
                history.addLast((int) (now - redSince[priorityPhase]));
                while (history.size() > RED_HISTORY) {
                    history.removeFirst();
                }
            }
            phaseIndex = priorityPhase;
            requestSince[priorityPhase] = -1;
            enter(Stage.GREEN, now);
            return;
        }
        int overdue = oldestOverdue(now, -1);
        boolean reserved = pendingNext >= 0 && requested(pendingNext);
        int next = reserved ? pendingNext : overdue >= 0 ? overdue : bestCandidate(now, -1);
        pendingNext = -1;
        if (next < 0) {
            if (stage != Stage.REST) {
                decision = "Ruhe: keine Anforderung";
            }
            enter(Stage.REST, now);
            return;
        }
        decision = (reserved ? pendingReason + ": Grün für " : overdue == next ? "Fairness: Grün für " : "Grün für ")
                + describeRank(next, now);
        if (redComplete[next]) {
            Deque<Integer> history = redHistory.get(next);
            history.addLast((int) (now - redSince[next]));
            while (history.size() > RED_HISTORY) {
                history.removeFirst();
            }
        }
        phaseIndex = next;
        requestSince[next] = -1;
        enter(Stage.GREEN, now);
    }

    private void enter(Stage newStage, long now) {
        stage = newStage;
        stageStart = now;
    }

    private boolean hasDemand(int i) {
        PhaseDemand d = demand.get(phases.get(i).id());
        return d != null && d.hasDemand();
    }

    private boolean requested(int i) {
        return requestSince[i] >= 0 || hasDemand(i);
    }

    long waitOf(int i, long now) {
        return requestSince[i] < 0 ? 0 : now - requestSince[i];
    }

    /** Rangzahl 2·Q + A + min(W, 120)/15 einer Phase. */
    public double rank(int i, long now) {
        PhaseDemand d = demand.get(phases.get(i).id());
        int q = d == null ? 0 : d.queued();
        int a = d == null ? 0 : d.arriving();
        return 2.0 * q + a + Math.min(waitOf(i, now), WAIT_CAP_S) / WAIT_DIVISOR;
    }

    /** Beste andere angeforderte Phase nach Rang, Alter der Anforderung und Phasenreihenfolge; −1 ohne. */
    private int bestCandidate(long now, int exclude) {
        int best = -1;
        for (int i = 0; i < phases.size(); i++) {
            if (i == exclude || !requested(i)) {
                continue;
            }
            if (best < 0 || better(i, best, now)) {
                best = i;
            }
        }
        return best;
    }

    private boolean better(int i, int j, long now) {
        double ri = rank(i, now);
        double rj = rank(j, now);
        if (Math.abs(ri - rj) > 1e-9) {
            return ri > rj;
        }
        long si = requestSince[i] < 0 ? Long.MAX_VALUE : requestSince[i];
        long sj = requestSince[j] < 0 ? Long.MAX_VALUE : requestSince[j];
        if (si != sj) {
            return si < sj;
        }
        return i < j;
    }

    /** Überfällige Phase (Anforderung ≥ 90 s) mit der ältesten Anforderung; −1 ohne. */
    private int oldestOverdue(long now, int exclude) {
        int best = -1;
        for (int i = 0; i < phases.size(); i++) {
            if (i != exclude && requestSince[i] >= 0 && now - requestSince[i] >= FAIRNESS_S
                    && (best < 0 || requestSince[i] < requestSince[best])) {
                best = i;
            }
        }
        return best;
    }

    private String describeRank(int i, long now) {
        PhaseDemand d = demand.get(phases.get(i).id());
        int q = d == null ? 0 : d.queued();
        int a = d == null ? 0 : d.arriving();
        return Units.format("%s (Q=%d, A=%d, W=%d s → Rang %.1f)", phases.get(i).label(), q, a, waitOf(i, now), rank(i, now));
    }

    @Override
    public SignalColor colorOf(String movementId) {
        if (phaseIndex < 0 || !phases.get(phaseIndex).contains(movementId)) {
            return SignalColor.RED;
        }
        return switch (stage) {
            case GREEN -> SignalColor.GREEN;
            case YELLOW -> SignalColor.YELLOW;
            case ALL_RED, REST -> SignalColor.RED;
            case OFF -> SignalColor.OFF;
        };
    }

    /**
     * Mittel der letzten bis zu fünf vollständig beobachteten Rotzeiten der Phase, während Rot um die
     * bereits verstrichene Rotzeit vermindert und nicht negativ; ohne Vorgeschichte 20 s, bei Grün 0 s.
     * Gelb zählt dabei zur Rotzeit (keine Freigabe für Ankommende).
     */
    @Override
    public double secondsUntilGreen(String movementId) {
        if (colorOf(movementId) == SignalColor.GREEN) {
            return 0.0;
        }
        for (int i = 0; i < phases.size(); i++) {
            if (phases.get(i).contains(movementId)) {
                Deque<Integer> history = redHistory.get(i);
                double estimate = history.isEmpty() ? INITIAL_RED_ESTIMATE_S
                        : history.stream().mapToInt(Integer::intValue).average().orElse(INITIAL_RED_ESTIMATE_S);
                return Math.max(0.0, estimate - Math.max(0, tick - redSince[i]));
            }
        }
        return INITIAL_RED_ESTIMATE_S;
    }

    @Override
    public Status status() {
        int remaining = switch (stage) {
            case GREEN -> (int) Math.max(0, timing.adaptiveMaxS() - (tick - stageStart));
            case YELLOW -> (int) Math.max(0, timing.yellowS() - (tick - stageStart));
            case ALL_RED -> (int) Math.max(0, timing.allRedS() - (tick - stageStart));
            case REST, OFF -> 0;
        };
        String id = phaseIndex < 0 ? "–" : phases.get(phaseIndex).id();
        String label = stage == Stage.REST ? "Ruhe" : phaseIndex < 0 ? "–" : phases.get(phaseIndex).label();
        return new Status(intersectionId, SignalMode.ADAPTIVE.label(), id, label, stage, (int) (tick - stageStart), remaining);
    }

    @Override
    public List<SignalPhase> phases() {
        return phases;
    }

    public int phaseIndex() {
        return phaseIndex;
    }

    public Stage stage() {
        return stage;
    }

    /** Begründung der letzten Entscheidung für Detailansicht und Protokoll. */
    public String decision() {
        return decision;
    }

    /** Rang, Wartezeit und Nachfrage je Phase für die Anzeige. */
    public List<String> phaseRanks() {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < phases.size(); i++) {
            list.add(describeRank(i, tick));
        }
        return list;
    }

    /** Vollständig beobachtete Rotzeiten einer Phase (älteste zuerst). */
    public List<Integer> redHistory(int phase) {
        return List.copyOf(redHistory.get(phase));
    }
}
