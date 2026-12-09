package de.verkehrssimulation.environment;

/** Wettersteuerung je Szenario (Abschnitt 6.6, Interviewpunkt 36). */
public enum WeatherMode {
    /** Das gewählte Wetter gilt bis zur nächsten Bedienaktion. */
    MANUAL("manuell"),
    /** Alle 900 s mit Wahrscheinlichkeit 0,30 Wechsel zu einer der vier anderen Arten (Strom 4). */
    RANDOM("Zufallswechsel"),
    /** Vorgegebene, nach Modellzeit sortierte Folge mit höchstens einem Eintrag je Zeitpunkt. */
    PLAN("Wetterplan");

    private final String label;

    WeatherMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
