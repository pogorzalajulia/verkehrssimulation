package de.verkehrssimulation.vehicle;

/**
 * Betriebszustand eines Fahrzeugs. Ein Fahrzeug ist zu jedem Zeitpunkt in genau einem Zustand.
 * Ein geparktes Fahrzeug kann auf seine nächste Abfahrt warten oder einfach abgestellt sein; bei
 * Ankunft oder neuer Abfahrt entsteht keine neue Instanz.
 */
public enum VehicleState {
    /** Abgestellt an einem Ort (Wohnung, Ziel, Parkplatz, Depot, Wache) bzw. an einem Kartenrand. */
    PARKED("geparkt"),
    /** Befindet sich mit der Front auf einer Spur oder Fahrbeziehung. */
    DRIVING("fährt"),
    /**
     * Steht nach Unfall oder Panne außer Betrieb auf der Fahrbahn (ab S10). Das Fahrzeug belegt seine
     * Fläche weiter, bewegt sich aber nicht mehr, bis die Räumaufgabe es abtransportiert.
     */
    OUT_OF_SERVICE("außer Betrieb"),
    /**
     * Einsatzfahrzeug an der Einsatzstelle abgestellt (ab S11). Es steht neben bzw. in der gesperrten
     * Fläche und belegt keine offene Spur; die Ansicht zeichnet es an seiner Abstelllage.
     */
    ON_SCENE("an der Einsatzstelle"),
    /** Unfall- oder Pannenfahrzeug auf dem Abschleppwagen bis zur Überführung an den Stellplatz (ab S11). */
    TOWED("wird abgeschleppt");

    private final String label;

    VehicleState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Belegt Fahrfläche (Spur oder Fahrbeziehung). */
    public boolean isOnRoad() {
        return this == DRIVING || this == OUT_OF_SERVICE;
    }

    /** Wird auf der Karte gezeichnet (Fahrfläche oder Einsatzstelle). */
    public boolean isVisibleOnMap() {
        return isOnRoad() || this == ON_SCENE;
    }
}
