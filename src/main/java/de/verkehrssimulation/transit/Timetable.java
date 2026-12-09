package de.verkehrssimulation.transit;

import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Stop;
import de.verkehrssimulation.map.TransitLine;
import de.verkehrssimulation.routing.TravelTimeEstimator;
import de.verkehrssimulation.routing.TravelerProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Sollzeiten einer Fahrt relativ zur Abfahrt am Endpunkt (S12).
 * <ul>
 *   <li>Fahrzeit je Straße = freie Fahrzeit des Fahrzeugtyps × {@value #RUNNING_SURCHARGE} (Anfahren, Bremsen),
 *       innerhalb einer Straße anteilig nach Position; je Knotenübergang {@value #NODE_ALLOWANCE_S} s (Abbiegen,
 *       Ampel, Vorfahrt).</li>
 *   <li>Geplante Haltezeit aus der mittleren Nachfrage: Am Endpunkt steigen {@code Takt / Zulaufintervall}
 *       Personen ein, an jedem Halt steigt der Anteil der erwarteten Besetzung aus und {@code Takt /
 *       Zulaufintervall} steigen ein (bis zur Kapazität); Haltezeit nach {@link PassengerExchange#dwellSeconds},
 *       mindestens {@value #MIN_DWELL_S} s.</li>
 * </ul>
 */
public final class Timetable {

    public static final double RUNNING_SURCHARGE = 1.3;
    public static final long NODE_ALLOWANCE_S = 12;
    public static final long MIN_DWELL_S = 10;

    /**
     * Sollzeit eines Halts relativ zur Abfahrt am Endpunkt mit der Planannahme für den Fahrgastwechsel.
     */
    public record PlannedStop(String stopId, String stopName, long arrivalOffsetS, long departureOffsetS,
                              int expectedAlighting, int expectedBoarding) {
        public long plannedDwellS() {
            return departureOffsetS - arrivalOffsetS;
        }
    }

    private final List<PlannedStop> stops;
    private final long endOffsetS;

    private Timetable(List<PlannedStop> stops, long endOffsetS) {
        this.stops = List.copyOf(stops);
        this.endOffsetS = endOffsetS;
    }

    public static Timetable plan(TransitLine line, RoadNetwork network, TravelTimeEstimator estimator, TravelerProfile profile,
                                 int capacity) {
        List<PlannedStop> result = new ArrayList<>();
        double t = 0.0;
        int stopIndex = 0;
        int load = Math.min(capacity, expected(line.headwayS(), line.terminusIntervalS()));
        for (int i = 0; i < line.roadIds().size(); i++) {
            Road road = network.road(line.roadIds().get(i));
            double roadTime = estimator.roadSeconds(road, profile) * RUNNING_SURCHARGE;
            double done = 0.0;
            while (stopIndex < line.stops().size()) {
                Stop st = network.stop(line.stops().get(stopIndex).stopId());
                if (!st.roadId().equals(road.id())) {
                    break;
                }
                double share = Math.min(1.0, st.positionM() / road.lane(0).lengthM());
                t += roadTime * (share - done);
                done = share;
                long arrival = Math.round(t);
                TransitLine.LineStop ls = line.stops().get(stopIndex);
                int alight = PassengerExchange.alighting(load, ls.alightShare(), false);
                int board = Math.min(capacity - (load - alight), expected(line.headwayS(), ls.arrivalIntervalS()));
                long dwell = Math.max(MIN_DWELL_S, PassengerExchange.dwellSeconds(line.mode(), alight, board));
                load = load - alight + board;
                result.add(new PlannedStop(st.id(), st.name(), arrival, arrival + dwell, alight, board));
                t = arrival + dwell;
                stopIndex++;
            }
            t += roadTime * (1.0 - done);
            if (i + 1 < line.roadIds().size()) {
                t += estimator.transitionSeconds(road, network.road(line.roadIds().get(i + 1)), profile) + NODE_ALLOWANCE_S;
            }
        }
        return new Timetable(result, Math.round(t));
    }

    private static int expected(long headwayS, long intervalS) {
        return intervalS <= 0 ? 0 : (int) (headwayS / intervalS);
    }

    public List<PlannedStop> stops() {
        return stops;
    }

    /** Sollankunft am Endpunkt relativ zur Abfahrt. */
    public long endOffsetS() {
        return endOffsetS;
    }

    /** Nötige Fahrzeuge für den Takt: aufrunden(Umlaufzeit / Takt), Umlaufzeit = Fahrzeit + Wendezeit. */
    public int requiredVehicles(long headwayS, long turnaroundS) {
        return (int) Math.max(1, (endOffsetS + turnaroundS + headwayS - 1) / headwayS);
    }
}
