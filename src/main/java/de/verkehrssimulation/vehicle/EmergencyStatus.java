package de.verkehrssimulation.vehicle;

/**
 * Einsatzzustand eines Einsatzfahrzeugs (Abschnitt 6.7). Er ist vom Bewegungszustand
 * ({@link VehicleState}) getrennt, damit Kombinationen wie „am Depot geparkt und gleichzeitig auf
 * Alarmfahrt“ nicht entstehen können: frei ⇒ geparkt an der Wache; Anfahrt ⇒ fährt; vor Ort ⇒ an der
 * Einsatzstelle abgestellt; Rückfahrt ⇒ fährt.
 */
public enum EmergencyStatus {
    /** An der Wache bzw. am Betriebshof abgestellt und disponierbar. */
    FREE("frei an der Wache"),
    /** Einem Einsatz zugeteilt, Ausfahrt aus der Wache steht noch aus. */
    ASSIGNED("zugeteilt, rückt aus"),
    /** Anfahrt mit Sondersignal zum Anfahrtspunkt. */
    EN_ROUTE("Anfahrt mit Sondersignal"),
    /** Am Anfahrtspunkt angekommen und an der Einsatzstelle abgestellt; bis zur Freigabe gebunden. */
    ON_SCENE("vor Ort"),
    /** Nach der Freigabe auf der Rückfahrt ohne Sondersignal. */
    RETURNING("Rückfahrt zur Wache");

    private final String label;

    EmergencyStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
