package de.verkehrssimulation.events;

/** Auslöser eines Ereignisses; Kollision und Zufallsunfall sind getrennte Ursachen (Interviewpunkt 22). */
public enum EventCause {
    SCHEDULED("Szenario"),
    MANUAL("manuell"),
    RANDOM("Zufallsereignis"),
    COLLISION("Kollision");

    private final String label;

    EventCause(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
