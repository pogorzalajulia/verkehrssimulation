package de.verkehrssimulation.statistics;

/**
 * Fahrtbezogene Grundkennzahlen (Vorstufe zu S15). Abgeschlossene Fahrten bilden die Stichprobe;
 * ein leerer Mittelwert ist {@code NaN} und wird in der Anzeige als „noch keine abgeschlossenen
 * Fahrten“ ausgegeben, nie als 0 Sekunden.
 */
public final class TripStatistics {

    /**
     * Abgeschlossene Fahrt als Einzelwert für Messfenster und Ergebnisdateien (S14). Beginn und Ankunft liegen an
     * Tickgrenzen; die Ankunft zählt mit dem Einparken bzw. dem Erreichen des Zielzugangs.
     */
    public record TripRecord(String tripId, int vehicleId, String vehicleType, long departureTick, long arrivalTick,
                             double travelSeconds, double waitingSeconds) {
    }

    /** Abgebrochene Fahrt (Fahrzeug entfernt, Unfall, Panne, Kartenänderung); zählt nie als Ankunft. */
    public record CancelRecord(String tripId, int vehicleId, long departureTick, long endTick, String reason) {
    }

    private final java.util.List<TripRecord> records = new java.util.ArrayList<>();
    private final java.util.List<CancelRecord> cancelRecords = new java.util.ArrayList<>();

    private long completedTrips;
    private double sumTravelSeconds;
    private double sumWaitingSeconds;
    private double maxWaitingSeconds;
    private long rejectedTrips;
    private long cancelledTrips;

    /** Fahrt wurde nicht angetreten (z. B. kein legaler Weg). */
    public void recordRejected() {
        rejectedTrips++;
    }

    /** Begonnene Fahrt wurde abgebrochen; sie zählt nicht als Ankunft. */
    public void recordCancelled() {
        cancelledTrips++;
    }

    /** Wie {@link #recordCancelled()} mit Einzelwert für die Auswertung. */
    public void recordCancelled(CancelRecord record) {
        cancelledTrips++;
        cancelRecords.add(record);
    }

    /** Abgeschlossene Fahrt samt Einzelwert. */
    public void recordCompletedTrip(TripRecord record) {
        recordCompletedTrip(record.travelSeconds(), record.waitingSeconds());
        records.add(record);
    }

    /** Einzelwerte aller abgeschlossenen Fahrten in Ankunftsreihenfolge. */
    public java.util.List<TripRecord> records() {
        return java.util.Collections.unmodifiableList(records);
    }

    /** Einzelwerte aller abgebrochenen Fahrten. */
    public java.util.List<CancelRecord> cancelRecords() {
        return java.util.Collections.unmodifiableList(cancelRecords);
    }

    public long rejectedTrips() {
        return rejectedTrips;
    }

    public long cancelledTrips() {
        return cancelledTrips;
    }

    public void recordCompletedTrip(double travelSeconds, double waitingSeconds) {
        if (!Double.isFinite(travelSeconds) || travelSeconds < 0 || !Double.isFinite(waitingSeconds) || waitingSeconds < 0) {
            throw new IllegalArgumentException("Ungültige Fahrtwerte: " + travelSeconds + " / " + waitingSeconds);
        }
        completedTrips++;
        sumTravelSeconds += travelSeconds;
        sumWaitingSeconds += waitingSeconds;
        maxWaitingSeconds = Math.max(maxWaitingSeconds, waitingSeconds);
    }

    public long completedTrips() {
        return completedTrips;
    }

    /** Mittlere Fahrzeit abgeschlossener Fahrten in s oder {@code NaN} ohne Stichprobe. */
    public double averageTravelSeconds() {
        return completedTrips == 0 ? Double.NaN : sumTravelSeconds / completedTrips;
    }

    /** Mittlere verkehrsbedingte Wartezeit je abgeschlossener Fahrt in s oder {@code NaN}. */
    public double averageWaitingSeconds() {
        return completedTrips == 0 ? Double.NaN : sumWaitingSeconds / completedTrips;
    }

    public double maxWaitingSeconds() {
        return completedTrips == 0 ? Double.NaN : maxWaitingSeconds;
    }
}
