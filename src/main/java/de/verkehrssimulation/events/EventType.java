package de.verkehrssimulation.events;

/** Ereignisarten des Ereignissystems (Abschnitt 6.5, Katalog D1–D8). */
public enum EventType {
    ACCIDENT("Unfall"),
    BREAKDOWN("Panne"),
    CONSTRUCTION("Baustelle"),
    CLOSURE("Sperrung"),
    SIGNAL_FAILURE("Ampelausfall"),
    HIGH_DEMAND("hohe Nachfrage"),
    WEATHER("Wetter");

    private final String label;

    EventType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
