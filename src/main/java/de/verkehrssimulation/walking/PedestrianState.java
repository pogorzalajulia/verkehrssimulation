package de.verkehrssimulation.walking;

/** Zustand einer gehenden Person (S12, Abschnitt 6.9). */
public enum PedestrianState {
    WALKING("geht"),
    WAITING_AT_CROSSING("wartet am Übergang"),
    CROSSING("quert"),
    STAYING("hält sich auf"),
    LEFT("hat den Bereich verlassen");

    private final String label;

    PedestrianState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
