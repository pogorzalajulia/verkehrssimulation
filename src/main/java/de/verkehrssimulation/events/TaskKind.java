package de.verkehrssimulation.events;

/** Aufgaben an einer Ereignisstelle mit zuständiger Einsatzart und fester Dauer (Abschnitt 6.7.1). */
public enum TaskKind {
    SECURE("Absichern", ServiceRole.POLICE, 45),
    TREAT("Versorgen", ServiceRole.AMBULANCE, 90),
    RESCUE("Bergen", ServiceRole.FIRE, 120),
    CLEAR("Räumen", ServiceRole.TOW, 60);

    private final String label;
    private final ServiceRole role;
    private final int durationS;

    TaskKind(String label, ServiceRole role, int durationS) {
        this.label = label;
        this.role = role;
        this.durationS = durationS;
    }

    public String label() {
        return label;
    }

    public ServiceRole role() {
        return role;
    }

    public int durationS() {
        return durationS;
    }
}
