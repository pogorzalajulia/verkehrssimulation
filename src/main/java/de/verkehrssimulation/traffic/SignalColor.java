package de.verkehrssimulation.traffic;

/**
 * Signalbild einer Fahrbeziehung. Die Anzeige verwendet neben der Farbe immer auch das Kürzel,
 * damit der Zustand ohne Farberkennung lesbar ist.
 */
public enum SignalColor {
    GREEN("grün", "G"),
    YELLOW("gelb", "Y"),
    RED("rot", "R"),
    /** Anlage außer Betrieb (S09/S10): Vorfahrtsregeln der Karte gelten. */
    OFF("aus", "–");

    private final String label;
    private final String symbol;

    SignalColor(String label, String symbol) {
        this.label = label;
        this.symbol = symbol;
    }

    public String label() {
        return label;
    }

    public String symbol() {
        return symbol;
    }
}
