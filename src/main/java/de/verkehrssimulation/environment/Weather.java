package de.verkehrssimulation.environment;

/**
 * Wetterarten mit festen Modellwerten (Abschnitt 6.6.1, Interviewpunkte 35, 37, 39). Das freie Zieltempo
 * wird mit dem Geschwindigkeitsfaktor multipliziert, Betriebs- und Notbremsung des Typs mit dem
 * Bremsfaktor. Die optische Reichweite begrenzt die Sicht auf Fahrzeuge und Sperrflächen entlang des
 * Fahrwegs. Die Werte sind Modellannahmen für vergleichbare Läufe, keine realen Messgrößen.
 */
public enum Weather {
    CLEAR("trocken und klar", 1.00, 1.00, 150.0, 1.0),
    RAIN("Regen", 0.85, 0.75, 100.0, 1.4),
    SNOW("Schnee", 0.70, 0.55, 75.0, 1.9),
    ICE("Glätte", 0.55, 0.30, 100.0, 2.4),
    FOG("Nebel", 0.65, 1.00, 35.0, 1.6);

    private final String label;
    private final double speedFactor;
    private final double brakeFactor;
    private final double visibilityM;
    private final double accidentFactor;

    Weather(String label, double speedFactor, double brakeFactor, double visibilityM, double accidentFactor) {
        this.label = label;
        this.speedFactor = speedFactor;
        this.brakeFactor = brakeFactor;
        this.visibilityM = visibilityM;
        this.accidentFactor = accidentFactor;
    }

    public String label() {
        return label;
    }

    public double speedFactor() {
        return speedFactor;
    }

    public double brakeFactor() {
        return brakeFactor;
    }

    public double visibilityM() {
        return visibilityM;
    }

    public double accidentFactor() {
        return accidentFactor;
    }

    /** Nebel verkürzt zusätzlich die Reichweite von Radar und Kamera. */
    public boolean fog() {
        return this == FOG;
    }
}
