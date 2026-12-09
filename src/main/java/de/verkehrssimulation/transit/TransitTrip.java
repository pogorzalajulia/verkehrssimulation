package de.verkehrssimulation.transit;

import java.util.ArrayList;
import java.util.List;

/**
 * Eine Fahrt einer Linie laut Fahrplan (S12): Sollabfahrt am Endpunkt, Sollzeiten der Halte, zugeteiltes
 * Fahrzeug aus dem Umlauf, Istzeiten und Grund bei Verspätung oder Ausfall. Ein in Stau stehendes
 * Fahrzeug wird beim nächsten Solltermin nicht verdoppelt; die betroffene Fahrt beginnt verspätet.
 */
public final class TransitTrip {

    private final String lineId;
    private final int number;
    private final long plannedDeparture;
    private final Timetable timetable;
    private final int vehicleId;
    private TripStatus status = TripStatus.PLANNED;
    private String reason = "";
    private long actualDeparture = -1;
    private long actualEnd = -1;
    private long boardingEnd = -1;
    private PassengerExchange.Result terminusExchange;
    private final List<StopEvent> events = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();

    public TransitTrip(String lineId, int number, long plannedDeparture, Timetable timetable, int vehicleId) {
        this.lineId = lineId;
        this.number = number;
        this.plannedDeparture = plannedDeparture;
        this.timetable = timetable;
        this.vehicleId = vehicleId;
    }

    public String lineId() {
        return lineId;
    }

    public int number() {
        return number;
    }

    /** Kurzbezeichnung, z. B. „1/3“ (Linie 1, Fahrt 3). */
    public String label() {
        return lineId + "/" + number;
    }

    public long plannedDeparture() {
        return plannedDeparture;
    }

    public long plannedEnd() {
        return plannedDeparture + timetable.endOffsetS();
    }

    public Timetable timetable() {
        return timetable;
    }

    public int vehicleId() {
        return vehicleId;
    }

    public TripStatus status() {
        return status;
    }

    public String reason() {
        return reason;
    }

    public long actualDeparture() {
        return actualDeparture;
    }

    public long actualEnd() {
        return actualEnd;
    }

    public long boardingEnd() {
        return boardingEnd;
    }

    public PassengerExchange.Result terminusExchange() {
        return terminusExchange;
    }

    public List<StopEvent> events() {
        return List.copyOf(events);
    }

    public List<String> notes() {
        return List.copyOf(notes);
    }

    /** Sollzeit des i-ten Halts als absolute Ankunft bzw. Abfahrt. */
    public long plannedArrivalAt(int stopIndex) {
        return plannedDeparture + timetable.stops().get(stopIndex).arrivalOffsetS();
    }

    public long plannedDepartureAt(int stopIndex) {
        return plannedDeparture + timetable.stops().get(stopIndex).departureOffsetS();
    }

    public void startBoarding(PassengerExchange.Result exchange, long now) {
        status = TripStatus.BOARDING;
        terminusExchange = exchange;
        boardingEnd = now + exchange.dwellS();
    }

    public void depart(long tick) {
        status = TripStatus.RUNNING;
        actualDeparture = tick;
    }

    public void record(StopEvent event) {
        events.add(event);
    }

    public void complete(long tick) {
        status = TripStatus.COMPLETED;
        actualEnd = tick;
    }

    public void unserved(String why) {
        status = TripStatus.UNSERVED;
        reason = why;
    }

    public void setReason(String why) {
        reason = why;
    }

    public void note(String text) {
        if (!notes.contains(text)) {
            notes.add(text);
        }
    }

    /** Abfahrtsabweichung am Endpunkt (s) oder 0, solange nicht abgefahren. */
    public long departureDeviationS() {
        return actualDeparture < 0 ? 0 : actualDeparture - plannedDeparture;
    }

    /** Ankunftsabweichung am Endpunkt (s) oder 0, solange nicht beendet. */
    public long endDeviationS() {
        return actualEnd < 0 ? 0 : actualEnd - plannedEnd();
    }

    /** Kurzbeschreibung mit Soll/Ist für Detailansicht und Protokoll. */
    public String describe(java.util.function.LongFunction<String> clock) {
        StringBuilder sb = new StringBuilder("Fahrt " + label() + " (V" + vehicleId + "): " + status.label()
                + ", Soll-Abfahrt " + clock.apply(plannedDeparture));
        if (actualDeparture >= 0) {
            sb.append(", Ist ").append(clock.apply(actualDeparture)).append(" (").append(signed(departureDeviationS())).append(")");
        }
        if (actualEnd >= 0) {
            sb.append(", Ankunft Endpunkt ").append(clock.apply(actualEnd)).append(" (").append(signed(endDeviationS())).append(")");
        }
        if (!reason.isEmpty()) {
            sb.append(" – ").append(reason);
        }
        return sb.toString();
    }

    public static String signed(long seconds) {
        return (seconds > 0 ? "+" : seconds < 0 ? "−" : "±") + Math.abs(seconds) + " s";
    }
}
