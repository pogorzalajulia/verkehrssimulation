package de.verkehrssimulation.traffic;

import java.util.List;

/**
 * Austauschbare Signalsteuerung einer Kreuzung (fest in S07, adaptiv und Anlagenbetrieb in S09). Sie wird genau einmal
 * je simulierter Sekunde an der Tickgrenze ausgewertet und legt den Zustand für [t, t + 1) fest.
 * Unverträgliche Freigaben verhindert sie über Phasen; zusätzlich sperrt die belegte Konfliktfläche
 * (Freigaben in {@link IntersectionReservations}) widersprüchliche Einfahrten.
 */
public interface SignalController {

    /** Zustand der Anlage für die Anzeige. */
    enum Stage { GREEN("Grün"), YELLOW("Gelb"), ALL_RED("Alles-Rot"),
        /** Gekennzeichneter Alles-Rot-Ruhezustand der adaptiven Steuerung ohne Anforderung. */
        REST("Alles-Rot-Ruhe"),
        /** Anlage dunkel (Ampelausfall). */
        OFF("aus");
        private final String label;

        Stage(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Lesbarer Zustand: aktuelle bzw. zuletzt grüne Phase, Stufe, Zeit in der Stufe, Restzeit. */
    record Status(String intersectionId, String mode, String phaseId, String phaseLabel, Stage stage,
                  int secondsInStage, int remainingSeconds) {
        public String describe() {
            return phaseLabel + " " + stage.label() + " (noch " + remainingSeconds + " s)";
        }
    }

    String intersectionId();

    /** Wertet die Steuerung für die Sekunde [tick, tick + 1) aus. */
    void update(long tick);

    /** Signalbild der Fahrbeziehung im aktuellen Tick; Bewegungen ohne Phase sind rot. */
    SignalColor colorOf(String movementId);

    Status status();

    List<SignalPhase> phases();

    /** Anfängliche geschätzte Rotdauer ohne Vorgeschichte (Abschnitt 5.4, Fahrzeitschätzung). */
    double INITIAL_RED_ESTIMATE_S = 20.0;

    /**
     * Geschätzte Zeit bis zum nächsten Grün dieser Fahrbeziehung auf Grundlage des aktuellen
     * (für eine Routensuche eingefrorenen) Signalstands. Eine freigegebene Bewegung erhält 0 s.
     * Ohne genaueres Wissen gelten 20 s; die feste Steuerung rechnet aus ihrem Umlauf.
     */
    default double secondsUntilGreen(String movementId) {
        return colorOf(movementId) == SignalColor.GREEN ? 0.0 : INITIAL_RED_ESTIMATE_S;
    }

    /**
     * {@code true}, solange die Anlage neue Einfahrten zurückhält, obwohl sie kein Signalbild zeigt
     * (Ampelausfall: erst warten, bis die Konfliktfläche geräumt ist).
     */
    default boolean holdsEntries() {
        return false;
    }

    /** Label der Phase, zu der eine Fahrbeziehung gehört (z. B. „Nebenrichtung“), oder {@code null}. */
    default String phaseLabelOf(String movementId) {
        for (SignalPhase p : phases()) {
            if (p.contains(movementId)) {
                return p.label();
            }
        }
        return null;
    }
}
