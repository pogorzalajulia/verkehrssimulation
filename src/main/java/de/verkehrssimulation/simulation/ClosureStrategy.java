package de.verkehrssimulation.simulation;

/**
 * Verhalten bei einer Sperrung auf der geplanten Route (Abschnitt 5.4 Nr. 4, Interviewpunkt 10).
 * Fehlt eine legale Ersatzroute, wartet das Fahrzeug in beiden Modi.
 */
public enum ClosureStrategy {
    /** Jede verfügbare legale Ersatzroute wird gewählt – ohne Ersparnisschwelle. */
    DETOUR("Umleiten"),
    /** Das Fahrzeug hält an einer geeigneten Stelle vor der Sperre bis zur Freigabe. */
    WAIT("Warten");

    private final String label;

    ClosureStrategy(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
