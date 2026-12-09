package de.verkehrssimulation.transit;

/**
 * Ein bedienter Halt: Soll- und Istzeiten sowie Fahrgastwechsel. Abweichungen in Sekunden, positiv =
 * später als geplant.
 */
public record StopEvent(String stopId, String stopName, long plannedArrival, long actualArrival, long plannedDeparture,
                        long actualDeparture, PassengerExchange.Result exchange) {

    public long arrivalDeviationS() {
        return actualArrival - plannedArrival;
    }

    public long departureDeviationS() {
        return actualDeparture - plannedDeparture;
    }
}
