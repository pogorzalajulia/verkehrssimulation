package de.verkehrssimulation.simulation;

/**
 * Zeitprofil der automatischen Tagesabläufe (Abschnitt 5.3.1). Alle Zeiten in Sekunden.
 *
 * <p>Bei einem uhrzeitgebundenen Profil ({@code clockBased}) sind Fenster Sekunden des Tages;
 * {@code returnFrom/To} ist das Fenster der Rückfahrt von der Arbeit. Beim Lehrprofil gelten die
 * Fenster ab Planungsbeginn, und {@code returnFrom/To} ist die Aufenthaltsdauer am Arbeitsort.
 * Verkürzte Profile sind ausdrücklich als solche bezeichnet.</p>
 */
public record DayProfile(String id, String label, boolean clockBased,
                         int homeDepartureFromS, int homeDepartureToS,
                         int returnFromS, int returnToS,
                         double shopProbability, int shopStayMinS, int shopStayMaxS,
                         int truckFirstDepartureS, int truckDispatchIntervalS,
                         int deliveryStayMinS, int deliveryStayMaxS, int deliveriesPerTruck) {

    /** Referenzszenario: ab Wohnung 06:00–08:00, Rückfahrt 15:00–18:00, Einkauf p = 0,25 für 10–30 min. */
    public static final DayProfile REFERENCE = new DayProfile("REFERENCE", "Referenztag (Uhrzeit)", true,
            6 * 3600, 8 * 3600, 15 * 3600, 18 * 3600, 0.25, 600, 1800, 6 * 3600, 60, 300, 900, 2);

    /**
     * Beschleunigter Lehr- und Testlauf – <b>verkürzte, ausdrücklich ausgewiesene Zeiten</b>:
     * Abfahrt in den ersten 5 min, 5–10 min Arbeit, Einkauf 2–5 min, Lieferungen 1–3 min.
     */
    public static final DayProfile TEACHING = new DayProfile("TEACHING", "Lehrlauf (verkürzte Zeiten)", false,
            0, 300, 300, 600, 0.25, 120, 300, 0, 30, 60, 180, 2);

    public DayProfile {
        if (homeDepartureToS <= homeDepartureFromS || returnToS <= returnFromS || shopStayMaxS < shopStayMinS
                || deliveryStayMaxS < deliveryStayMinS || shopProbability < 0 || shopProbability > 1
                || deliveriesPerTruck < 1) {
            throw new IllegalArgumentException("Ungültiges Tagesprofil " + id);
        }
    }

    public static DayProfile byId(String id) {
        return switch (id) {
            case "REFERENCE" -> REFERENCE;
            case "TEACHING" -> TEACHING;
            default -> throw new IllegalArgumentException("Unbekanntes Tagesprofil '" + id + "'.");
        };
    }
}
