package de.verkehrssimulation.traffic;

import de.verkehrssimulation.traffic.sensor.MeasurementSet;
import de.verkehrssimulation.traffic.sensor.PhaseDemand;
import de.verkehrssimulation.traffic.sensor.SensorReading;

import java.util.ArrayList;
import java.util.List;

/**
 * Eine Ampelanlage im Betrieb (Abschnitt 6.3/6.3.1): wählt zwischen fester und adaptiver Steuerung,
 * fällt bei Sensorausfall auf das feste Ersatzprogramm zurück und behandelt den technischen
 * Ampelausfall als eigenen Zustand. Nach außen ist sie ein gewöhnlicher {@link SignalController}.
 *
 * <ul>
 *   <li><b>Moduswechsel</b> (Bedienung, Ersatzprogramm, Rückkehr) werden nur an einer sicheren
 *       Phasengrenze übernommen: Gelb und Alles-Rot der vorigen Phase sind abgelaufen, die nächste
 *       Phase hat noch nicht begonnen. Das feste Programm beginnt dort mit der folgenden Phase.</li>
 *   <li><b>Sensorausfall:</b> Fehlen einer Phase drei Modellsekunden in Folge alle verlässlichen
 *       Messungen, gilt das feste Ersatzprogramm; sind alle Phasen fünf Sekunden in Folge wieder
 *       beobachtbar, kehrt die Anlage zum gewählten Modus zurück.</li>
 *   <li><b>Ampelausfall:</b> Die Anlage wird dunkel. Neue Einfahrten warten, bis die Konfliktfläche
 *       geräumt ist; danach gelten die Vorfahrtsschilder der Karte. Beim Einschalten zeigt sie 3 s
 *       Gelb und danach Alles-Rot, bis die Fläche frei ist und mindestens 2 s Räumzeit vergangen sind;
 *       dann startet das gewählte Programm.</li>
 * </ul>
 */
public final class SignalPlant implements SignalController {

    /** Betriebszustand der Anlage. */
    public enum Operation {
        NORMAL("in Betrieb"),
        FAILED_CLEARING("Ampelausfall – Kreuzung wird geräumt"),
        FAILED("Ampelausfall – Vorfahrtsschilder gelten"),
        RESTARTING("Wiederanlauf");

        private final String label;

        Operation(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Art eines Anlagenereignisses für Protokoll und Kennzahlen. */
    public enum EventKind { MODE_SWITCH, SENSOR_FAILURE, SENSOR_RECOVERY, SIGNAL_FAILURE, SIGNAL_CLEARED, SIGNAL_RESTART,
        PRIORITY_REQUEST, PRIORITY }

    /**
     * Einsatzanforderung über den getrennten Anforderungsweg (Abschnitt 6.3.1): Fahrbeziehung des
     * erfassten Einsatzfahrzeugs, Einsatzschwere und Zeitpunkt der ersten Erfassung.
     */
    public record PriorityRequest(int vehicleId, String movementId, int phaseIndex, int severityRank, long sinceTick,
                                  String label) {
    }

    /** Eingabe für {@link #setPriorityRequests}: erfasstes Fahrzeug mit Fahrbeziehung. */
    public record PriorityInput(int vehicleId, String movementId, int severityRank, String label) {
    }

    /** Reihenfolge gleichzeitiger Anforderungen: Schwere, Anforderungszeit, ID. */
    static final java.util.Comparator<PriorityRequest> PRIORITY_ORDER = java.util.Comparator
            .comparingInt(PriorityRequest::severityRank).reversed()
            .thenComparingLong(PriorityRequest::sinceTick)
            .thenComparingInt(PriorityRequest::vehicleId);

    /** Ein Anlagenereignis. */
    public record Event(EventKind kind, String text) {
    }

    /** Zustand für Anzeige und Tests (unveränderlich). */
    public record Diagnostics(String intersectionId, SignalMode selectedMode, SignalMode activeMode, boolean sensorFallback,
                              Operation operation, String modeText, String decision, List<PhaseDemand> demand,
                              List<String> ranks, List<SensorReading> readings, String limitation) {
    }

    /** Mindestdauer ohne verlässliche Messung bis zum Ersatzprogramm (s). */
    public static final int FALLBACK_AFTER_S = 3;
    /** Dauer durchgehender Beobachtbarkeit bis zur Rückkehr (s). */
    public static final int RECOVER_AFTER_S = 5;

    private final String intersectionId;
    private final List<SignalPhase> phases;
    private final SignalTiming timing;
    private final AdaptiveSignalController adaptive;
    private FixedSignalController fixed;
    private SignalMode selectedMode;
    private SignalMode activeMode;
    private boolean sensorFallback;
    private int unobservableSeconds;
    private int observableSeconds;
    private Operation operation = Operation.NORMAL;
    private boolean failRequested;
    private long restartStart = -1;
    private boolean conflictAreaFree = true;
    private MeasurementSet measurement;
    private long tick;
    private final List<Event> events = new ArrayList<>();
    private final java.util.Map<Integer, PriorityRequest> priority = new java.util.TreeMap<>();
    private long prioritySwitches;

    public SignalPlant(String intersectionId, List<SignalPhase> phases, SignalTiming timing, SignalMode mode) {
        this.intersectionId = intersectionId;
        this.phases = List.copyOf(phases);
        this.timing = timing;
        this.selectedMode = mode;
        this.activeMode = mode;
        this.fixed = new FixedSignalController(intersectionId, phases, timing, 0);
        this.adaptive = new AdaptiveSignalController(intersectionId, phases, timing);
        this.measurement = MeasurementSet.empty(intersectionId);
    }

    @Override
    public String intersectionId() {
        return intersectionId;
    }

    /** Messsatz und Flächenzustand für die nächste Auswertung (vor {@link #update(long)}). */
    public void observe(MeasurementSet set, boolean conflictAreaIsFree) {
        this.measurement = set;
        this.conflictAreaFree = conflictAreaIsFree;
        adaptive.setDemand(set.demand());
    }

    /**
     * Übernimmt die aktuell erfassten Einsatzanforderungen (ersetzt die bisherigen). Bekannte
     * Anforderungen behalten ihren ersten Erfassungszeitpunkt; Fahrbeziehungen ohne Phase werden
     * nicht vorgemerkt.
     */
    public void setPriorityRequests(List<PriorityInput> inputs, long now) {
        java.util.Map<Integer, PriorityRequest> next = new java.util.TreeMap<>();
        for (PriorityInput in : inputs) {
            int phase = phaseOf(in.movementId());
            if (phase < 0) {
                continue;
            }
            PriorityRequest old = priority.get(in.vehicleId());
            long since = old != null && old.movementId().equals(in.movementId()) ? old.sinceTick() : now;
            PriorityRequest r = new PriorityRequest(in.vehicleId(), in.movementId(), phase, in.severityRank(), since, in.label());
            next.put(in.vehicleId(), r);
            if (old == null || !old.movementId().equals(in.movementId())) {
                event(EventKind.PRIORITY_REQUEST, "Einsatzanforderung an " + intersectionId + ": " + in.label() + " für "
                        + phases.get(phase).label() + " vorgemerkt");
            }
        }
        priority.clear();
        priority.putAll(next);
    }

    /** Wirksame Einsatzanforderung nach Schwere, Anforderungszeit und ID oder {@code null}. */
    public PriorityRequest activePriority() {
        return priority.values().stream().min(PRIORITY_ORDER).orElse(null);
    }

    public long prioritySwitches() {
        return prioritySwitches;
    }

    private int phaseOf(String movementId) {
        for (int i = 0; i < phases.size(); i++) {
            if (phases.get(i).contains(movementId)) {
                return i;
            }
        }
        return -1;
    }

    /** Gewählter Modus (Stadtvorgabe oder Überschreibung); wirksam an der nächsten sicheren Grenze. */
    public void select(SignalMode mode) {
        this.selectedMode = mode;
    }

    /** Löst einen technischen Ampelausfall aus ({@code true}) oder schaltet die Anlage wieder ein. */
    public void setFailed(boolean failed) {
        this.failRequested = failed;
    }

    @Override
    public void update(long now) {
        tick = now;
        if (failRequested && (operation == Operation.NORMAL || operation == Operation.RESTARTING)) {
            operation = Operation.FAILED_CLEARING;
            restartStart = -1;
            event(EventKind.SIGNAL_FAILURE, "Ampelausfall an " + intersectionId
                    + ": Anlage dunkel – neue Einfahrten warten, bis die Kreuzung geräumt ist");
        }
        switch (operation) {
            case FAILED_CLEARING -> {
                if (!failRequested) {
                    beginRestart(now);
                } else if (conflictAreaFree) {
                    operation = Operation.FAILED;
                    event(EventKind.SIGNAL_CLEARED, "Ampelausfall an " + intersectionId
                            + ": Kreuzung geräumt – es gelten die Vorfahrtsschilder der Karte");
                }
            }
            case FAILED -> {
                if (!failRequested) {
                    beginRestart(now);
                }
            }
            case RESTARTING -> continueRestart(now);
            case NORMAL -> runProgram(now);
        }
    }

    private void beginRestart(long now) {
        operation = Operation.RESTARTING;
        restartStart = now;
        event(EventKind.SIGNAL_RESTART, "Ampel " + intersectionId + " wird eingeschaltet: 3 s Gelb, dann Alles-Rot bis zur freien Fläche");
    }

    private void continueRestart(long now) {
        long since = now - restartStart;
        if (since >= timing.clearanceS() && conflictAreaFree) {
            operation = Operation.NORMAL;
            activeMode = effectiveMode();
            int first = startProgram(now, -1);
            event(EventKind.SIGNAL_RESTART, "Ampel " + intersectionId + " wieder in Betrieb: Programm " + activeMode.label()
                    + (first >= 0 ? " beginnt mit " + phases.get(first).label() : " in Ruhe"));
        }
    }

    private void runProgram(long now) {
        if (selectedMode == SignalMode.ADAPTIVE) {
            if (measurement.allGroupsObservable()) {
                observableSeconds++;
                unobservableSeconds = 0;
            } else {
                unobservableSeconds++;
                observableSeconds = 0;
            }
            if (!sensorFallback && unobservableSeconds >= FALLBACK_AFTER_S) {
                sensorFallback = true;
                event(EventKind.SENSOR_FAILURE, "Sensorausfall an " + intersectionId + ": " + String.join(", ",
                        measurement.unobservableGroups()) + " seit " + FALLBACK_AFTER_S
                        + " s ohne verlässliche Messung – festes Ersatzprogramm an der nächsten sicheren Phasengrenze");
            } else if (sensorFallback && observableSeconds >= RECOVER_AFTER_S) {
                sensorFallback = false;
                event(EventKind.SENSOR_RECOVERY, "Sensoren an " + intersectionId + " seit " + RECOVER_AFTER_S
                        + " s wieder beobachtbar – Rückkehr zu adaptiv an der nächsten sicheren Phasengrenze");
            }
        } else {
            sensorFallback = false;
            unobservableSeconds = 0;
            observableSeconds = 0;
        }
        SignalMode wanted = effectiveMode();
        if (wanted != activeMode && phaseBoundaryAt(now)) {
            SignalMode from = activeMode;
            int last = lastGreenIndex();
            activeMode = wanted;
            int first = startProgram(now, last);
            event(EventKind.MODE_SWITCH, "Moduswechsel an " + intersectionId + ": " + from.label() + " → " + modeText()
                    + " an sicherer Phasengrenze" + (first >= 0 ? ", beginnt mit " + phases.get(first).label() : ", Ruhe"));
            return;
        }
        PriorityRequest p = activePriority();
        adaptive.setPriority(p == null ? -1 : p.phaseIndex(), p == null ? "" : p.label());
        if (activeMode == SignalMode.FIXED && p != null && fixed.phaseBoundaryAt(now)) {
            // An der nächsten Auswahlstelle (Beginn eines Grüns) die angeforderte Phase vorziehen; das reguläre
            // Grün der laufenden Phase sowie Gelb und Alles-Rot sind dann bereits vollständig abgelaufen.
            fixed.update(now);
            int regular = fixed.phaseIndex();
            if (regular != p.phaseIndex()) {
                fixed = FixedSignalController.startingAt(intersectionId, phases, timing, now, p.phaseIndex());
                prioritySwitches++;
                event(EventKind.PRIORITY, "Einsatzpriorität an " + intersectionId + ": " + phases.get(p.phaseIndex()).label()
                        + " vorgezogen für " + p.label() + " (regulär wäre " + phases.get(regular).label() + " gefolgt)");
            }
        }
        active().update(now);
        if (activeMode == SignalMode.FIXED) {
            adaptive.trackRequests(now, fixed.status().stage() == Stage.GREEN ? fixed.phaseIndex() : -1);
        } else {
            String note = adaptive.drainPriorityNote();
            if (note != null) {
                prioritySwitches++;
                event(EventKind.PRIORITY, note.replace("Einsatzpriorität:", "Einsatzpriorität an " + intersectionId + ":"));
            }
        }
    }

    /** Startet das aktive Programm an einer sicheren Grenze; liefert die erste grüne Phase oder −1 (Ruhe). */
    private int startProgram(long now, int lastGreen) {
        if (activeMode == SignalMode.FIXED) {
            int next = lastGreen < 0 ? 0 : (lastGreen + 1) % phases.size();
            fixed = FixedSignalController.startingAt(intersectionId, phases, timing, now, next);
            adaptive.trackRequests(now, next);
            return next;
        }
        adaptive.resumeAt(now, lastGreen);
        return adaptive.stage() == Stage.GREEN ? adaptive.phaseIndex() : -1;
    }

    private boolean phaseBoundaryAt(long now) {
        return activeMode == SignalMode.FIXED ? fixed.phaseBoundaryAt(now) : adaptive.phaseBoundaryAt(now);
    }

    private int lastGreenIndex() {
        return activeMode == SignalMode.FIXED ? fixed.phaseIndex() : adaptive.phaseIndex();
    }

    private SignalController active() {
        return activeMode == SignalMode.FIXED ? fixed : adaptive;
    }

    private SignalMode effectiveMode() {
        return sensorFallback ? SignalMode.FIXED : selectedMode;
    }

    private void event(EventKind kind, String text) {
        events.add(new Event(kind, text));
    }

    /** Liefert die seit dem letzten Aufruf entstandenen Ereignisse und leert die Liste. */
    public List<Event> drainEvents() {
        List<Event> copy = List.copyOf(events);
        events.clear();
        return copy;
    }

    @Override
    public SignalColor colorOf(String movementId) {
        return switch (operation) {
            case NORMAL -> active().colorOf(movementId);
            case FAILED_CLEARING, FAILED -> SignalColor.OFF;
            case RESTARTING -> inPhase(movementId) && tick - restartStart < timing.yellowS() ? SignalColor.YELLOW : SignalColor.RED;
        };
    }

    private boolean inPhase(String movementId) {
        for (SignalPhase p : phases) {
            if (p.contains(movementId)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean holdsEntries() {
        return operation == Operation.FAILED_CLEARING;
    }

    @Override
    public double secondsUntilGreen(String movementId) {
        return switch (operation) {
            case NORMAL -> active().secondsUntilGreen(movementId);
            case FAILED_CLEARING, FAILED -> 0.0;
            case RESTARTING -> Math.max(0.0, timing.clearanceS() - (tick - restartStart));
        };
    }

    @Override
    public Status status() {
        return switch (operation) {
            case NORMAL -> {
                Status s = active().status();
                yield new Status(s.intersectionId(), modeText(), s.phaseId(), s.phaseLabel(), s.stage(), s.secondsInStage(),
                        s.remainingSeconds());
            }
            case FAILED_CLEARING, FAILED -> new Status(intersectionId, modeText(), "–", operation.label(), Stage.OFF,
                    0, 0);
            case RESTARTING -> {
                long since = tick - restartStart;
                boolean yellow = since < timing.yellowS();
                yield new Status(intersectionId, modeText(), "–", "Wiederanlauf", yellow ? Stage.YELLOW : Stage.ALL_RED,
                        (int) (yellow ? since : since - timing.yellowS()), yellow ? (int) (timing.yellowS() - since) : 0);
            }
        };
    }

    /** Lesbarer Modus, z. B. „adaptiv“, „fest (Ersatzprogramm, Sensorausfall)“, „aus (Ampelausfall)“. */
    public String modeText() {
        return switch (operation) {
            case FAILED_CLEARING, FAILED -> "aus (Ampelausfall)";
            case RESTARTING -> "Wiederanlauf";
            case NORMAL -> {
                String text = activeMode.label();
                if (sensorFallback) {
                    text += activeMode == SignalMode.FIXED ? " (Ersatzprogramm, Sensorausfall)" : " (Sensorausfall, Ersatzprogramm folgt)";
                } else if (activeMode != selectedMode) {
                    text += " (Wechsel zu " + selectedMode.label() + " an der nächsten Phasengrenze)";
                }
                yield text;
            }
        };
    }

    public Diagnostics diagnostics() {
        List<PhaseDemand> demand = new ArrayList<>(measurement.demand().values());
        String decision = switch (operation) {
            case NORMAL -> activeMode == SignalMode.ADAPTIVE ? adaptive.decision()
                    : "fester Umlauf: Grünzeiten " + phasesSummary() + ", unabhängig von der Nachfrage";
            default -> operation.label();
        };
        PriorityRequest p = activePriority();
        if (p != null && operation == Operation.NORMAL) {
            decision += " · Einsatzanforderung " + p.label() + " für " + phases.get(p.phaseIndex()).label()
                    + " seit t = " + p.sinceTick() + " s";
        }
        List<String> limits = new ArrayList<>();
        if (!measurement.unobservableGroups().isEmpty()) {
            limits.add("ohne Messung: " + String.join(", ", measurement.unobservableGroups()));
        }
        for (PhaseDemand d : demand) {
            if (d.limited() && !d.note().isEmpty()) {
                limits.add(d.phaseId() + ": " + d.note());
            }
        }
        return new Diagnostics(intersectionId, selectedMode, activeMode, sensorFallback, operation, modeText(), decision,
                demand, adaptive.phaseRanks(), measurement.readings(), String.join("; ", limits));
    }

    private String phasesSummary() {
        List<String> parts = new ArrayList<>();
        for (SignalPhase p : phases) {
            parts.add(p.label() + " " + p.greenSeconds() + " s");
        }
        return String.join(", ", parts);
    }

    @Override
    public List<SignalPhase> phases() {
        return phases;
    }

    public SignalMode selectedMode() {
        return selectedMode;
    }

    public SignalMode activeMode() {
        return activeMode;
    }

    public boolean sensorFallback() {
        return sensorFallback;
    }

    public Operation operation() {
        return operation;
    }

    public AdaptiveSignalController adaptive() {
        return adaptive;
    }
}
