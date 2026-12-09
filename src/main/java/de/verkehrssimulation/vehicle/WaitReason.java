package de.verkehrssimulation.vehicle;

/**
 * Fachlicher Grund, warum ein Fahrzeug bremst oder steht. Die Detailansicht zeigt den Grund
 * zusammen mit einem konkreten Text (z. B. „wartet hinter V12“). Ab S09 zählt jede Kategorie außer
 * {@link #NONE} und {@link #DESTINATION} als verkehrsbedingtes Warten.
 */
public enum WaitReason {
    NONE("frei"),
    LEADER("Vordermann"),
    JUNCTION_CONFLICT("Kreuzungsfläche belegt"),
    RED_LIGHT("Ampel"),
    YIELD("Vorfahrt achten"),
    STOP_SIGN("Stoppschild"),
    EXIT_BLOCKED("Ausfahrt belegt"),
    SPEED_LIMIT("Tempolimit / Kurve voraus"),
    ENTRY_BLOCKED("Einfahrt belegt"),
    /** Die aktuelle Spur hat keine Fortsetzung zur nächsten Straße der Route (Spurwechsel ab S08). */
    LANE_CHANGE_NEEDED("Spurwechsel nötig"),
    DESTINATION("hält am Ziel"),
    /** Spur oder Straße ist durch ein Ereignis gesperrt; das Fahrzeug wartet vor der Sperrfläche (ab S10). */
    ROAD_CLOSED("Sperrung"),
    /** Macht Platz für ein erkanntes Einsatzfahrzeug (Rettungsgasse bzw. Fahrbahnrand, ab S11). */
    EMERGENCY_YIELD("macht Platz für Einsatzfahrzeug"),
    /** Das Fahrzeug selbst ist von Unfall oder Panne betroffen (kein Verkehrswarten). */
    INCIDENT("Unfall/Panne"),
    /** Wartet am letzten legalen Haltepunkt vor dem Ziel auf einen freien Stellplatz (kein Verkehrswarten). */
    PARKING_FULL("kein Platz am Zielparkplatz"),
    /** Planmäßiger Halt an einer Haltestelle (Fahrgastwechsel, ab S12; kein Verkehrswarten). */
    TRANSIT_STOP("Haltestelle"),
    /** Hält vor einem markierten Übergang für Fußgänger (Zebrastreifen bzw. Fußgängerampel, ab S12). */
    CROSSING("Fußgängerüberweg");

    private final String label;

    WaitReason(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isTrafficRelated() {
        return this == LEADER || this == JUNCTION_CONFLICT || this == EXIT_BLOCKED || this == ENTRY_BLOCKED
                || this == LANE_CHANGE_NEEDED || this == RED_LIGHT || this == YIELD || this == STOP_SIGN
                || this == ROAD_CLOSED || this == EMERGENCY_YIELD || this == CROSSING;
    }
}
