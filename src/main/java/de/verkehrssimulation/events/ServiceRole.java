package de.verkehrssimulation.events;

/** Zuständigkeiten an einer Unfall- oder Pannenstelle (Abschnitt 6.7). */
public enum ServiceRole {
    POLICE("Polizei"),
    FIRE("Feuerwehr"),
    AMBULANCE("Rettungswagen"),
    TOW("Abschleppdienst");

    private final String label;

    ServiceRole(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
