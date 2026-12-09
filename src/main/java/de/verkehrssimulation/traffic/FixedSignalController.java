package de.verkehrssimulation.traffic;

import java.util.List;

/**
 * Feste Signalsteuerung als explizite Zustandsmaschine (Abschnitt 6.2). Jede Phase durchläuft
 * Grün → Gelb (3 s) → Alles-Rot (2 s); erst danach erhält die nächste Phase Grün. Die Grünzeiten
 * sind vorgegeben und hängen nicht von der Nachfrage ab. Beginnt Hauptgrün bei t = 0, gilt:
 * Hauptgrün [0, 40), Gelb [40, 43), Alles-Rot [43, 45), Nebengrün [45, 65), Gelb [65, 68),
 * Alles-Rot [68, 70), danach wieder Hauptgrün.
 *
 * <p>Die Stufe ergibt sich aus der ganzzahligen Zeit im Umlauf, nicht aus aufsummierten Gleitkommazahlen.</p>
 */
public final class FixedSignalController implements SignalController {

    private final String intersectionId;
    private final List<SignalPhase> phases;
    private final SignalTiming timing;
    private final long offsetSeconds;
    private final int cycleLength;
    private int phaseIndex;
    private Stage stage = Stage.GREEN;
    private int secondsInStage;
    private int remaining;
    private int cyclePosition;

    public FixedSignalController(String intersectionId, List<SignalPhase> phases, SignalTiming timing, long offsetSeconds) {
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("Ampel " + intersectionId + " braucht mindestens eine Phase.");
        }
        this.intersectionId = intersectionId;
        this.phases = List.copyOf(phases);
        this.timing = timing;
        this.offsetSeconds = offsetSeconds;
        int length = 0;
        for (SignalPhase p : phases) {
            length += p.greenSeconds() + timing.clearanceS();
        }
        this.cycleLength = length;
        update(0);
    }

    @Override
    public String intersectionId() {
        return intersectionId;
    }

    @Override
    public void update(long tick) {
        long t = Math.floorMod(tick - offsetSeconds, (long) cycleLength);
        cyclePosition = (int) t;
        for (int i = 0; i < phases.size(); i++) {
            int green = phases.get(i).greenSeconds();
            if (t < green) {
                set(i, Stage.GREEN, (int) t, green - (int) t);
                return;
            }
            t -= green;
            if (t < timing.yellowS()) {
                set(i, Stage.YELLOW, (int) t, timing.yellowS() - (int) t);
                return;
            }
            t -= timing.yellowS();
            if (t < timing.allRedS()) {
                set(i, Stage.ALL_RED, (int) t, timing.allRedS() - (int) t);
                return;
            }
            t -= timing.allRedS();
        }
        throw new IllegalStateException("Umlaufberechnung fehlerhaft");
    }

    private void set(int index, Stage newStage, int inStage, int rest) {
        this.phaseIndex = index;
        this.stage = newStage;
        this.secondsInStage = inStage;
        this.remaining = rest;
    }

    @Override
    public SignalColor colorOf(String movementId) {
        if (!phases.get(phaseIndex).contains(movementId)) {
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
     * Ganze Sekunden bis zum Beginn des nächsten Grüns einer Phase, die die Bewegung enthält; 0 bei
     * aktuellem Grün. Gelb und Alles-Rot zählen nicht als Freigabe. Bewegungen ohne Phase erhalten
     * einen vollen Umlauf als Näherung.
     */
    @Override
    public double secondsUntilGreen(String movementId) {
        int best = cycleLength;
        int start = 0;
        for (int i = 0; i < phases.size(); i++) {
            SignalPhase p = phases.get(i);
            if (p.contains(movementId)) {
                if (i == phaseIndex && stage == Stage.GREEN) {
                    return 0.0;
                }
                best = Math.min(best, Math.floorMod(start - cyclePosition, cycleLength));
            }
            start += p.greenSeconds() + timing.clearanceS();
        }
        return best;
    }

    @Override
    public Status status() {
        SignalPhase p = phases.get(phaseIndex);
        return new Status(intersectionId, "fest", p.id(), p.label(), stage, secondsInStage, remaining);
    }

    @Override
    public List<SignalPhase> phases() {
        return phases;
    }

    public int cycleLengthSeconds() {
        return cycleLength;
    }

    /** Index der aktuellen bzw. zuletzt grünen Phase. */
    public int phaseIndex() {
        return phaseIndex;
    }

    /** Beginn des Grüns der Phase {@code index} im Umlauf (s). */
    int greenStartInCycle(int index) {
        int start = 0;
        for (int i = 0; i < index; i++) {
            start += phases.get(i).greenSeconds() + timing.clearanceS();
        }
        return start;
    }

    /**
     * Sichere Phasengrenze: Zu diesem Tick beginnt ein Grün; Gelb und Alles-Rot der vorigen Phase
     * sind vollständig abgelaufen.
     */
    public boolean phaseBoundaryAt(long tick) {
        int t = (int) Math.floorMod(tick - offsetSeconds, (long) cycleLength);
        for (int i = 0; i < phases.size(); i++) {
            if (t == greenStartInCycle(i)) {
                return true;
            }
        }
        return false;
    }

    /** Fester Umlauf, der zum Tick {@code tick} mit dem Grün der Phase {@code phaseIndex} beginnt. */
    public static FixedSignalController startingAt(String intersectionId, List<SignalPhase> phases, SignalTiming timing,
                                                   long tick, int phaseIndex) {
        FixedSignalController probe = new FixedSignalController(intersectionId, phases, timing, 0);
        FixedSignalController c = new FixedSignalController(intersectionId, phases, timing,
                tick - probe.greenStartInCycle(Math.floorMod(phaseIndex, phases.size())));
        c.update(tick);
        return c;
    }
}
