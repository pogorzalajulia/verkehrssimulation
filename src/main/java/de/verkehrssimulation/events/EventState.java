package de.verkehrssimulation.events;

/** Lebenszyklus eines Ereignisses: Es wirkt von der Aktivierung bis zum Erfüllen seiner Ende-Bedingung. */
public enum EventState {
    ACTIVE("aktiv"),
    ENDED("beendet");

    private final String label;

    EventState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
