package de.verkehrssimulation.events;

/**
 * Schwere eines Unfalls (Abschnitt 6.5.1). Bei einer Kollision ist der Modellwert der Betrag der
 * Differenz der Geschwindigkeitsvektoren beim ersten Kontakt: unter 3 m/s leicht, 3 bis unter 8 m/s
 * mittel, ab 8 m/s schwer. Ein Zufallsunfall zieht einen eigenen vorbereiteten Wert: 60 % leicht,
 * 30 % mittel, 10 % schwer. Die Einteilung steuert nur Aufgaben und Sperrflächen im Modell.
 */
public enum Severity {
    LIGHT("leicht"),
    MEDIUM("mittel"),
    SEVERE("schwer");

    public static final double MEDIUM_FROM_MPS = 3.0;
    public static final double SEVERE_FROM_MPS = 8.0;

    private final String label;

    Severity(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Severity fromRelativeSpeed(double deltaVMps) {
        if (!(deltaVMps >= 0.0)) {
            throw new IllegalArgumentException("Relativgeschwindigkeit muss ≥ 0 sein: " + deltaVMps);
        }
        return deltaVMps < MEDIUM_FROM_MPS ? LIGHT : deltaVMps < SEVERE_FROM_MPS ? MEDIUM : SEVERE;
    }

    /** Vorbereiteter Wert u aus [0, 1): [0; 0,6) leicht, [0,6; 0,9) mittel, [0,9; 1) schwer. */
    public static Severity fromUnit(double u) {
        return u < 0.6 ? LIGHT : u < 0.9 ? MEDIUM : SEVERE;
    }
}
