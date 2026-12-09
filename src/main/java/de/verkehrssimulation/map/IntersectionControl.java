package de.verkehrssimulation.map;

/**
 * Regelungsart eines Knotens. Die vollständigen Vorfahrtsregeln folgen in S07; bis dahin
 * behandelt {@code BasicTrafficRules} alle Knoten als konfliktgeprüfte Einfahrt nach Anforderungsreihenfolge.
 */
public enum IntersectionControl {
    /** Kartenrand oder Durchgangsknoten ohne Konflikte. */
    NONE("ohne Regelung"),
    /** Unbeschildert: rechts vor links. */
    RIGHT_BEFORE_LEFT("rechts vor links"),
    /** Vorfahrtstraße mit Vorfahrt-gewähren-Schildern an den Nebenzufahrten. */
    PRIORITY_SIGNS("Vorfahrtsschilder"),
    /** Stoppschilder an den Nebenzufahrten. */
    STOP_SIGNS("Stoppschilder"),
    /** Lichtsignalanlage. */
    TRAFFIC_LIGHT("Ampel"),
    /** Kreisverkehr mit Vorfahrt im Ring. */
    ROUNDABOUT("Kreisverkehr");

    private final String label;

    IntersectionControl(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
