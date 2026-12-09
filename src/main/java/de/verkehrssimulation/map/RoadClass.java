package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Units;

/**
 * Straßentypen mit Modellstandard für Tempolimit und Spurbreite (Abschnitt 5.1.1).
 * Die Werte sind Modellannahmen der Referenzstadt.
 */
public enum RoadClass {
    MAIN("Hauptstraße", 50, 3.50),
    COLLECTOR("Sammelstraße", 40, 3.25),
    RESIDENTIAL("Wohnstraße", 30, 3.00),
    BIKE_PATH("Radweg", 25, 1.80),
    FOOT_PATH("Gehweg", 6, 2.00),
    TRACK("Gleis", 50, 2.60);

    private final String label;
    private final double defaultLimitKmh;
    private final double defaultLaneWidthM;

    RoadClass(String label, double defaultLimitKmh, double defaultLaneWidthM) {
        this.label = label;
        this.defaultLimitKmh = defaultLimitKmh;
        this.defaultLaneWidthM = defaultLaneWidthM;
    }

    public String label() {
        return label;
    }

    public double defaultLimitKmh() {
        return defaultLimitKmh;
    }

    public double defaultLimitMps() {
        return Units.kmhToMps(defaultLimitKmh);
    }

    public double defaultLaneWidthM() {
        return defaultLaneWidthM;
    }

    /**
     * Befahrbarer Seitenraum rechts neben der rechten Spur (Bankett, Parkstreifen; S11) in m. Modellannahme:
     * Er dient nur zum Platzmachen für Einsatzfahrzeuge, nie als Fahrstreifen.
     */
    public double shoulderM() {
        return switch (this) {
            case MAIN -> 2.0;
            case COLLECTOR -> 1.75;
            case RESIDENTIAL -> 0.5;
            default -> 0.0;
        };
    }

    public EdgeKind edgeKind() {
        return switch (this) {
            case BIKE_PATH -> EdgeKind.BIKE_PATH;
            case FOOT_PATH -> EdgeKind.FOOT_PATH;
            case TRACK -> EdgeKind.TRACK;
            default -> EdgeKind.ROAD;
        };
    }
}
