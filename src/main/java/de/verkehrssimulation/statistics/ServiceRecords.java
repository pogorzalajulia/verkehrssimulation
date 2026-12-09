package de.verkehrssimulation.statistics;

/**
 * Einzelwerte besonderer Dienste für Auswertung und Ergebnisdatei (S15, Abschnitt 9.1): Anfahrten der
 * Einsatzfahrzeuge und abgeschlossene Linienfahrten. Zeitstempel sind Ticks seit Laufbeginn.
 */
public final class ServiceRecords {

    private ServiceRecords() {
    }

    /**
     * Ankunft eines Einsatzfahrzeugs am Anfahrtspunkt.
     *
     * @param role      Einsatzart (z. B. {@code POLICE})
     * @param alarmTick Alarmierung des Einsatzes
     * @param hindered  ob die Anfahrt behindert war (Rest zu Fuß)
     */
    public record EmergencyArrival(String eventId, String role, int vehicleId, long alarmTick, long arrivalTick, boolean hindered) {
        public long responseSeconds() {
            return arrivalTick - alarmTick;
        }
    }

    /**
     * Abgeschlossene Linienfahrt mit Soll- und Istzeiten am Endpunkt.
     *
     * @param departureDelayS Abfahrt am Endpunkt: Ist − Soll (s)
     * @param endDeviationS   Ankunft am Endpunkt: Ist − Soll (s)
     */
    public record TransitTrip(String lineId, String trip, int vehicleId, long plannedDeparture, long actualDeparture,
                              long actualEnd, long departureDelayS, long endDeviationS) {
    }
}
