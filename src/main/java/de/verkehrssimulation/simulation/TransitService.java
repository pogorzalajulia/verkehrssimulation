package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Stop;
import de.verkehrssimulation.map.TransitLine;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.routing.Destination;
import de.verkehrssimulation.routing.FreeFlowTravelTimeEstimator;
import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.Trip;
import de.verkehrssimulation.transit.PassengerExchange;
import de.verkehrssimulation.transit.StopEvent;
import de.verkehrssimulation.transit.Timetable;
import de.verkehrssimulation.transit.TransitTrip;
import de.verkehrssimulation.transit.TripStatus;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Linienbetrieb von Bus und Straßenbahn (S12, Abschnitt 6.8).
 *
 * <ul>
 *   <li><b>Umlauf:</b> Fahrt k einer Linie fährt das Fahrzeug {@code k mod n} der am Endpunkt stationierten
 *       Fahrzeuge (sortiert nach ID). Ist es noch auf seiner vorherigen Fahrt, beginnt die Fahrt verspätet;
 *       ein zweites Fahrzeug wird nicht erzeugt. Ohne Fahrzeug oder bei einem außer Betrieb gesetzten
 *       Fahrzeug bleibt die Fahrt mit Grund unbedient.</li>
 *   <li><b>Endpunkt:</b> Einstieg beginnt frühestens {@value #BOARDING_LEAD_S} s vor der Sollabfahrt; Abfahrt
 *       frühestens zur Sollabfahrt und nach abgeschlossenem Wechsel. Am Ende einer Fahrt steigen alle aus,
 *       das Fahrzeug steht abseits der Fahrbahn auf der Abstellfläche des Endpunkts.</li>
 *   <li><b>Halt:</b> Die Front hält am Haltepunkt; erst aussteigen (Anteil der Haltestelle, abgerundet), dann
 *       einsteigen bis zur Kapazität. Haltezeit nach {@link PassengerExchange}; Abfahrt frühestens zur
 *       Sollabfahrt.</li>
 *   <li><b>Zulauf:</b> je Haltestelle und Linie eine wartende Person alle {@code arrivalIntervalS} Sekunden.</li>
 *   <li><b>Verspätung</b> = Istzeit − Sollzeit, getrennt für Ankunft und Abfahrt (positiv = später).</li>
 * </ul>
 * Busse und Straßenbahnen folgen ihrer festen Linie; bei einer Sperrung warten sie und melden eine
 * Linienunterbrechung.
 */
final class TransitService implements StopPoints {

    /** Einstieg am Endpunkt beginnt frühestens so lange vor der Sollabfahrt (s). */
    static final long BOARDING_LEAD_S = 60;
    /** Trips werden so weit im Voraus angelegt (s). */
    static final long PLANNING_HORIZON_S = 1800;
    /** Wendezeit am Endpunkt für die Bestandsprüfung (s). */
    static final long TURNAROUND_S = 60;
    /** Haltepunkt gilt als erreicht, wenn die Front so nahe davor steht (m). */
    static final double STOP_TOLERANCE_M = 2.5;
    private static final int HISTORY = 12;

    /** Laufzustand einer Linie. */
    static final class LineState {
        final TransitLine line;
        final Timetable timetable;
        final List<Integer> fleet = new ArrayList<>();
        final Map<String, Integer> waiting = new LinkedHashMap<>();
        final List<TransitTrip> recent = new ArrayList<>();
        int nextNumber = 1;
        String check = "";
        int required;
        long completed;
        long unserved;
        long departures;
        long departureDelaySum;
        long maxDepartureDelay;
        long generated;
        long boarded;
        long alighted;
        long leftBehind;

        LineState(TransitLine line, Timetable timetable) {
            this.line = line;
            this.timetable = timetable;
        }

        String terminusKey() {
            return "endpunkt";
        }
    }

    /** Laufzustand eines Linienfahrzeugs. */
    static final class Run {
        final Vehicle vehicle;
        final LineState state;
        final Deque<TransitTrip> queue = new ArrayDeque<>();
        TransitTrip current;
        int nextStop;
        int onBoard;
        long atStopSince = -1;
        long departAllowed = -1;
        PassengerExchange.Result exchange;
        boolean lateNoted;

        Run(Vehicle vehicle, LineState state) {
            this.vehicle = vehicle;
            this.state = state;
        }
    }

    private final Simulation sim;
    private RoadNetwork network;
    private final Map<String, LineState> lines = new TreeMap<>();
    private final Map<Integer, Run> runs = new TreeMap<>();
    private boolean initialized;
    private long startTick;

    TransitService(Simulation sim) {
        this.sim = sim;
        this.network = sim.network();
    }

    // ===== Einrichtung ==============================================================================

    private void initialize(long t) {
        initialized = true;
        startTick = t;
        FreeFlowTravelTimeEstimator free = new FreeFlowTravelTimeEstimator();
        for (TransitLine line : network.lines().values()) {
            VehicleType type = line.mode() == AccessClass.TRAM ? VehicleType.TRAM : VehicleType.BUS;
            LineState st = new LineState(line, Timetable.plan(line, network, free, sim.travelerProfile(type), type.passengerCapacity()));
            st.waiting.put(st.terminusKey(), 0);
            for (TransitLine.LineStop ls : line.stops()) {
                st.waiting.put(ls.stopId(), 0);
            }
            for (Vehicle v : sim.vehicles()) {
                if (v.type() == type && line.terminusPlaceId().equals(v.homePlaceId()) && !runs.containsKey(v.id())) {
                    st.fleet.add(v.id());
                    runs.put(v.id(), new Run(v, st));
                }
            }
            st.required = st.timetable.requiredVehicles(line.headwayS(), TURNAROUND_S);
            if (st.fleet.isEmpty()) {
                st.check = "kein " + line.modeLabel() + " am Endpunkt " + network.place(line.terminusPlaceId()).name()
                        + " – alle Fahrten bleiben unbedient";
            } else if (st.fleet.size() < st.required) {
                st.check = Units.format("Umlauf %d s bei Takt %d s braucht %d Fahrzeuge, vorhanden %d – Fahrten verspäten sich",
                        st.timetable.endOffsetS() + TURNAROUND_S, line.headwayS(), st.required, st.fleet.size());
            } else {
                st.check = Units.format("Fahrplan bedienbar: Fahrzeit %d s, Takt %d s, %d von %d Fahrzeugen nötig",
                        st.timetable.endOffsetS(), line.headwayS(), st.required, st.fleet.size());
            }
            sim.log(st.fleet.isEmpty() || st.fleet.size() < st.required ? LogEntry.Category.WARNING : LogEntry.Category.TRAFFIC,
                    line.modeLabel() + "linie " + line.id() + " (" + line.name() + "): " + st.check);
            lines.put(line.id(), st);
        }
    }

    boolean isLineVehicle(Vehicle v) {
        return runs.containsKey(v.id());
    }

    // ===== Takt =====================================================================================

    void beginTick(long t) {
        if (!initialized) {
            initialize(t);
        }
        for (LineState st : lines.values()) {
            planTrips(st, t);
            arrivals(st, t);
        }
        for (Run run : runs.values()) {
            operate(run, t);
        }
    }

    private void planTrips(LineState st, long t) {
        while (true) {
            long planned = startTick + st.line.firstDepartureS() + (long) (st.nextNumber - 1) * st.line.headwayS();
            if (planned > t + PLANNING_HORIZON_S) {
                return;
            }
            int number = st.nextNumber++;
            if (st.fleet.isEmpty()) {
                TransitTrip trip = new TransitTrip(st.line.id(), number, planned, st.timetable, -1);
                trip.unserved("kein " + st.line.modeLabel() + " im Bestand");
                remember(st, trip);
                st.unserved++;
                continue;
            }
            int vehicleId = st.fleet.get((number - 1) % st.fleet.size());
            runs.get(vehicleId).queue.add(new TransitTrip(st.line.id(), number, planned, st.timetable, vehicleId));
        }
    }

    /** Wiederholbarer Zulauf: je Haltestelle eine Person alle {@code arrivalIntervalS} Sekunden. */
    private void arrivals(LineState st, long t) {
        long since = t - startTick;
        if (since <= 0) {
            return;
        }
        if (st.line.terminusIntervalS() > 0 && since % st.line.terminusIntervalS() == 0) {
            st.waiting.merge(st.terminusKey(), 1, Integer::sum);
            st.generated++;
        }
        for (TransitLine.LineStop ls : st.line.stops()) {
            if (ls.arrivalIntervalS() > 0 && since % ls.arrivalIntervalS() == 0) {
                st.waiting.merge(ls.stopId(), 1, Integer::sum);
                st.generated++;
            }
        }
    }

    private void operate(Run run, long t) {
        Vehicle v = run.vehicle;
        LineState st = run.state;
        if (sim.vehicleOrNull(v.id()) == null || v.state() == VehicleState.OUT_OF_SERVICE || v.state() == VehicleState.TOWED) {
            dropCurrent(run, v.state() == VehicleState.OUT_OF_SERVICE ? "Unfall/Panne – Fahrt abgebrochen" : "Fahrzeug nicht verfügbar");
            failDue(run, t, sim.vehicleOrNull(v.id()) == null ? "Fahrzeug V" + v.id() + " aus der Flotte entfernt"
                    : "Fahrzeug " + v.label() + " außer Betrieb");
            return;
        }
        if (run.current != null && run.current.status() == TripStatus.RUNNING) {
            departFromStop(run, t);
            if (v.waitReason() == WaitReason.ROAD_CLOSED) {
                String note = "Linienunterbrechung: " + v.waitDetail();
                if (!run.current.notes().contains(note)) {
                    run.current.note(note);
                    sim.log(LogEntry.Category.WARNING, st.line.modeLabel() + " " + v.label() + " (Fahrt " + run.current.label()
                            + "): " + note + " – wartet auf der festen Linie");
                }
            }
            noteLate(run, t);
            return;
        }
        if (v.state() != VehicleState.PARKED || !st.line.terminusPlaceId().equals(v.currentPlaceId())) {
            return;
        }
        TransitTrip trip = run.current != null ? run.current : run.queue.peek();
        if (trip == null) {
            return;
        }
        if (trip.status() == TripStatus.PLANNED) {
            if (t < trip.plannedDeparture() - BOARDING_LEAD_S) {
                return;
            }
            run.queue.poll();
            run.current = trip;
            if (t > trip.plannedDeparture()) {
                String late = v.label() + " erst " + (t - trip.plannedDeparture()) + " s nach der Sollabfahrt am Endpunkt";
                trip.setReason(trip.reason().startsWith("verspätet") ? trip.reason() + " – " + late : "verspätet: " + late);
            }
            int waiting = st.waiting.get(st.terminusKey());
            PassengerExchange.Result ex = PassengerExchange.exchange(st.line.mode(), run.onBoard, 0, waiting, v.type().passengerCapacity());
            apply(run, st, st.terminusKey(), ex);
            trip.startBoarding(ex, t);
        }
        if (trip.status() == TripStatus.BOARDING && t >= Math.max(trip.plannedDeparture(), trip.boardingEnd())) {
            Place terminus = network.place(st.line.terminusPlaceId());
            Trip routeTrip = new Trip("linie-" + trip.label().replace('/', '-'), "Linie " + st.line.id() + " (" + st.line.name() + ")",
                    terminus.accessIntersectionId(), Destination.of(terminus), trip.plannedDeparture(), st.line.roadIds(), false);
            Route route = new Route(st.line.roadIds(), st.timetable.endOffsetS(), true);
            if (sim.departDirect(v, routeTrip, route, t)) {
                trip.depart(t);
                run.nextStop = 0;
                run.lateNoted = false;
                st.departures++;
                st.departureDelaySum += Math.max(0, trip.departureDeviationS());
                st.maxDepartureDelay = Math.max(st.maxDepartureDelay, trip.departureDeviationS());
                sim.log(LogEntry.Category.TRAFFIC, st.line.modeLabel() + " " + v.label() + " fährt Fahrt " + trip.label() + " ab "
                        + terminus.name() + " mit " + run.onBoard + " Fahrgästen (Abfahrt " + TransitTrip.signed(trip.departureDeviationS()) + ")");
            }
        }
    }

    private void apply(Run run, LineState st, String key, PassengerExchange.Result ex) {
        run.onBoard = ex.onBoardAfter();
        st.waiting.put(key, ex.stillWaiting());
        st.boarded += ex.boarding();
        st.alighted += ex.alighting();
        if (ex.boarding() == ex.capacity() - (ex.onBoardBefore() - ex.alighting()) && ex.stillWaiting() > 0) {
            st.leftBehind += ex.stillWaiting();
            sim.log(LogEntry.Category.TRAFFIC, run.vehicle.label() + " voll (" + ex.onBoardAfter() + "/" + ex.capacity() + "): "
                    + ex.stillWaiting() + " Person(en) warten an " + stopName(st, key) + " auf die nächste Verbindung");
        }
    }

    private String stopName(LineState st, String key) {
        return key.equals(st.terminusKey()) ? network.place(st.line.terminusPlaceId()).name() : network.stop(key).name();
    }

    /** Nächste Fahrt ist fällig, aber das Fahrzeug fährt noch die vorherige: Verspätung mit Grund vermerken. */
    private void noteLate(Run run, long t) {
        TransitTrip next = run.queue.peek();
        if (next != null && !run.lateNoted && t > next.plannedDeparture()) {
            run.lateNoted = true;
            next.setReason("verspätet: " + run.vehicle.label() + " noch auf Fahrt " + run.current.label());
            sim.log(LogEntry.Category.TRAFFIC, "Fahrt " + next.label() + " verspätet: " + run.vehicle.label() + " noch auf Fahrt "
                    + run.current.label() + " (kein zusätzliches Fahrzeug)");
        }
    }

    private void dropCurrent(Run run, String why) {
        if (run.current != null && run.current.status() != TripStatus.COMPLETED && run.current.status() != TripStatus.UNSERVED) {
            run.current.unserved(why);
            run.state.unserved++;
            remember(run.state, run.current);
            sim.log(LogEntry.Category.WARNING, "Fahrt " + run.current.label() + " unbedient: " + why);
            run.current = null;
        }
    }

    private void failDue(Run run, long t, String why) {
        while (!run.queue.isEmpty() && run.queue.peek().plannedDeparture() <= t) {
            TransitTrip trip = run.queue.poll();
            trip.unserved(why);
            run.state.unserved++;
            remember(run.state, trip);
            sim.log(LogEntry.Category.WARNING, "Fahrt " + trip.label() + " unbedient: " + why);
        }
    }

    private void remember(LineState st, TransitTrip trip) {
        st.recent.remove(trip);
        st.recent.add(trip);
        while (st.recent.size() > HISTORY) {
            st.recent.remove(0);
        }
    }

    // ===== Halte =====================================================================================

    @Override
    public Point next(Vehicle v, Lane lane, int routeIndex, double fromM, double startDistanceM, OccupancyIndex occupancy) {
        Run run = runs.get(v.id());
        if (run == null || run.current == null || run.current.status() != TripStatus.RUNNING
                || run.nextStop >= run.state.line.stops().size() || routeIndex < v.routeIndex()) {
            return null;
        }
        Stop stop = network.stop(run.state.line.stops().get(run.nextStop).stopId());
        if (!stop.roadId().equals(lane.road().id())) {
            return null;
        }
        double p = OccupancyIndex.mapPosition(stop.positionM(), lane.road().lane(0).lengthM(), lane.lengthM());
        if (p < fromM - STOP_TOLERANCE_M) {
            return null;
        }
        long plannedDep = run.current.plannedDepartureAt(run.nextStop);
        String detail = run.atStopSince >= 0
                ? "Fahrgastwechsel an " + stop.name() + ": " + run.exchange.alighting() + " aus, " + run.exchange.boarding()
                + " ein (" + run.exchange.dwellS() + " s) – Abfahrt frühestens " + sim.timeOfDayAt(run.departAllowed)
                : "hält an " + stop.name() + " (Soll-Abfahrt " + sim.timeOfDayAt(plannedDep) + ")";
        return new Point(p, WaitReason.TRANSIT_STOP, detail);
    }

    /** Im Subschritt: Ankunft am Haltepunkt erkennen und den Fahrgastwechsel ausführen. */
    void afterSubStep(long tick) {
        for (Run run : runs.values()) {
            Vehicle v = run.vehicle;
            if (run.current == null || run.current.status() != TripStatus.RUNNING || run.atStopSince >= 0
                    || run.nextStop >= run.state.line.stops().size() || v.state() != VehicleState.DRIVING
                    || !(network.segment(v.segmentId()) instanceof Lane lane)) {
                continue;
            }
            Stop stop = network.stop(run.state.line.stops().get(run.nextStop).stopId());
            if (!stop.roadId().equals(lane.road().id()) || v.speedMps() > 0.3) {
                continue;
            }
            double p = OccupancyIndex.mapPosition(stop.positionM(), lane.road().lane(0).lengthM(), lane.lengthM());
            if (v.frontPositionM() < p - STOP_TOLERANCE_M || v.frontPositionM() > p + 1.0) {
                continue;
            }
            TransitLine.LineStop ls = run.state.line.stops().get(run.nextStop);
            int alight = PassengerExchange.alighting(run.onBoard, ls.alightShare(), false);
            PassengerExchange.Result ex = PassengerExchange.exchange(run.state.line.mode(), run.onBoard, alight,
                    run.state.waiting.get(ls.stopId()), v.type().passengerCapacity());
            apply(run, run.state, ls.stopId(), ex);
            run.exchange = ex;
            run.atStopSince = tick + 1;
            run.departAllowed = Math.max(tick + 1 + ex.dwellS(), run.current.plannedDepartureAt(run.nextStop));
        }
    }

    private void departFromStop(Run run, long t) {
        if (run.atStopSince < 0 || t < run.departAllowed) {
            return;
        }
        TransitTrip trip = run.current;
        Stop stop = network.stop(run.state.line.stops().get(run.nextStop).stopId());
        StopEvent event = new StopEvent(stop.id(), stop.name(), trip.plannedArrivalAt(run.nextStop), run.atStopSince,
                trip.plannedDepartureAt(run.nextStop), t, run.exchange);
        trip.record(event);
        run.nextStop++;
        run.atStopSince = -1;
        run.departAllowed = -1;
        run.exchange = null;
    }

    /** Aus {@code Simulation.checkArrival}: Ende der Fahrt am Endpunkt. */
    void checkTerminus(Vehicle v, long tick) {
        Run run = runs.get(v.id());
        if (run == null || !(network.segment(v.segmentId()) instanceof Lane lane) || !v.route().isLastIndex(v.routeIndex())
                || lane.lengthM() - v.frontPositionM() > Simulation.ARRIVAL_DISTANCE_M || v.speedMps() > Simulation.ARRIVAL_SPEED_MPS) {
            return;
        }
        LineState st = run.state;
        Place terminus = network.place(st.line.terminusPlaceId());
        PassengerExchange.Result ex = PassengerExchange.exchange(st.line.mode(), run.onBoard, run.onBoard, 0, v.type().passengerCapacity());
        run.onBoard = 0;
        st.alighted += ex.alighting();
        sim.reservations().releaseAll(v.id());
        sim.forgetEntryState(v);
        v.park(terminus.id(), terminus.accessIntersectionId(), tick + 1, tick + 1);
        TransitTrip trip = run.current;
        if (trip != null) {
            trip.complete(tick + 1);
            st.completed++;
            completedRecords.add(new de.verkehrssimulation.statistics.ServiceRecords.TransitTrip(st.line.id(), trip.label(), v.id(),
                    trip.plannedDeparture(), trip.actualDeparture(), trip.actualEnd(), trip.departureDeviationS(),
                    trip.endDeviationS()));
            remember(st, trip);
            sim.log(LogEntry.Category.TRAFFIC, st.line.modeLabel() + " " + v.label() + " beendet Fahrt " + trip.label() + " an "
                    + terminus.name() + ": " + ex.alighting() + " steigen aus (Ankunft " + TransitTrip.signed(trip.endDeviationS()) + ")");
        }
        run.current = null;
    }

    private final List<de.verkehrssimulation.statistics.ServiceRecords.TransitTrip> completedRecords = new ArrayList<>();

    /** Einzelwerte aller abgeschlossenen Linienfahrten (S15). */
    List<de.verkehrssimulation.statistics.ServiceRecords.TransitTrip> completedRecords() {
        return java.util.Collections.unmodifiableList(completedRecords);
    }

    // ===== Lesezugriffe =============================================================================

    /** Text für die Detailansicht eines Linienfahrzeugs oder {@code null}. */
    String serviceText(Vehicle v) {
        Run run = runs.get(v.id());
        if (run == null) {
            return null;
        }
        LineState st = run.state;
        StringBuilder sb = new StringBuilder(st.line.modeLabel() + "linie " + st.line.id() + " (" + st.line.name() + ") · "
                + run.onBoard + "/" + v.type().passengerCapacity() + " Fahrgäste");
        TransitTrip trip = run.current;
        if (trip == null) {
            TransitTrip next = run.queue.peek();
            sb.append(next == null ? " · keine weitere Fahrt geplant"
                    : " · nächste Fahrt " + next.label() + " ab " + sim.timeOfDayAt(next.plannedDeparture()));
        } else if (trip.status() == TripStatus.BOARDING) {
            sb.append(" · Fahrt ").append(trip.label()).append(": Einstieg am Endpunkt, Abfahrt frühestens ")
                    .append(sim.timeOfDayAt(Math.max(trip.plannedDeparture(), trip.boardingEnd())));
        } else {
            sb.append(" · Fahrt ").append(trip.label()).append(", Abfahrt ").append(TransitTrip.signed(trip.departureDeviationS()));
            if (run.nextStop < st.line.stops().size()) {
                Stop stop = network.stop(st.line.stops().get(run.nextStop).stopId());
                sb.append(" · nächster Halt ").append(stop.name()).append(" (Soll-Ankunft ")
                        .append(sim.timeOfDayAt(trip.plannedArrivalAt(run.nextStop))).append(")");
            } else {
                sb.append(" · zum Endpunkt (Soll ").append(sim.timeOfDayAt(trip.plannedEnd())).append(")");
            }
            if (!trip.events().isEmpty()) {
                StopEvent last = trip.events().get(trip.events().size() - 1);
                sb.append(" · zuletzt ").append(last.stopName()).append(": Ankunft ").append(TransitTrip.signed(last.arrivalDeviationS()))
                        .append(", Abfahrt ").append(TransitTrip.signed(last.departureDeviationS()));
            }
        }
        if (trip != null && !trip.reason().isEmpty()) {
            sb.append(" · ").append(trip.reason());
        }
        return sb.toString();
    }

    SimulationSnapshot.TransitView view() {
        List<SimulationSnapshot.LineView> lineViews = new ArrayList<>();
        Map<String, Map<String, Integer>> waitingByStop = new TreeMap<>();
        for (LineState st : lines.values()) {
            List<String> recent = new ArrayList<>();
            for (int i = st.recent.size() - 1; i >= 0; i--) {
                recent.add(st.recent.get(i).describe(sim::timeOfDayAt));
            }
            for (Run run : runs.values()) {
                if (run.state == st && run.current != null) {
                    recent.add(0, run.current.describe(sim::timeOfDayAt));
                }
            }
            lineViews.add(new SimulationSnapshot.LineView(st.line.id(), st.line.name(), st.line.modeLabel(), st.line.headwayS(),
                    List.copyOf(st.fleet), st.required, st.check, st.completed, st.unserved, st.departures,
                    st.departures == 0 ? 0.0 : (double) st.departureDelaySum / st.departures, st.maxDepartureDelay,
                    st.generated, st.boarded, st.alighted, st.leftBehind, onBoard(st), waitingTotal(st), List.copyOf(recent)));
            for (Map.Entry<String, Integer> e : st.waiting.entrySet()) {
                String key = e.getKey().equals(st.terminusKey()) ? st.line.terminusPlaceId() : e.getKey();
                waitingByStop.computeIfAbsent(key, k -> new TreeMap<>()).put(st.line.id(), e.getValue());
            }
        }
        List<SimulationSnapshot.StopView> stopViews = new ArrayList<>();
        for (Stop stop : network.stops().values()) {
            Lane lane = network.road(stop.roadId()).lane(0);
            de.verkehrssimulation.map.Pose pose = lane.poseAt(Math.min(lane.lengthM(), stop.positionM()));
            Vec2 sign = pose.position().plus(pose.direction().rightNormal().times(lane.widthM() / 2.0 + 1.2));
            stopViews.add(new SimulationSnapshot.StopView(stop.id(), stop.name(), stop.mode() == AccessClass.TRAM, stop.roadId(),
                    stop.positionM(), sign, waitingByStop.getOrDefault(stop.id(), Map.of())));
        }
        for (LineState st : lines.values()) {
            Place p = network.place(st.line.terminusPlaceId());
            stopViews.add(new SimulationSnapshot.StopView(p.id(), p.name() + " (Endpunkt)", st.line.mode() == AccessClass.TRAM, null,
                    0.0, p.position(), waitingByStop.getOrDefault(p.id(), Map.of())));
        }
        Map<Integer, String> tags = new TreeMap<>();
        for (Run run : runs.values()) {
            tags.put(run.vehicle.id(), run.state.line.id() + " · " + run.onBoard + "/" + run.vehicle.type().passengerCapacity());
        }
        return new SimulationSnapshot.TransitView(List.copyOf(lineViews), List.copyOf(stopViews), java.util.Collections.unmodifiableSortedMap(new java.util.TreeMap<>(tags)));
    }

    private int onBoard(LineState st) {
        int sum = 0;
        for (Run run : runs.values()) {
            if (run.state == st) {
                sum += run.onBoard;
            }
        }
        return sum;
    }

    private static int waitingTotal(LineState st) {
        int sum = 0;
        for (int w : st.waiting.values()) {
            sum += w;
        }
        return sum;
    }

    /** Linien, die nach einer Kartenänderung entfallen (S13). */
    List<String> removedLineEffects(RoadNetwork candidate) {
        List<String> out = new ArrayList<>();
        for (LineState st : lines.values()) {
            if (!candidate.lines().containsKey(st.line.id())) {
                List<String> vs = new ArrayList<>();
                for (int id : st.fleet) {
                    vs.add("V" + id);
                }
                out.add(st.line.modeLabel() + "linie " + st.line.id() + " entfällt: offene Fahrten werden unbedient, "
                        + String.join(", ", vs) + " fahren zum Endpunkt und bleiben dort");
            }
        }
        return out;
    }

    /**
     * Nach einer übernommenen Kartenänderung (S13): entfallene Linien beenden ihre Fahrten (unbedient mit Grund),
     * ihre Fahrzeuge fahren als gewöhnliche Fahrt zum Endpunkt; übrige Linien bleiben mit ihrem Stand erhalten.
     */
    void rebind(RoadNetwork newNetwork, long tick) {
        this.network = newNetwork;
        for (LineState st : new ArrayList<>(lines.values())) {
            if (newNetwork.lines().containsKey(st.line.id())) {
                continue;
            }
            for (Run run : new ArrayList<>(runs.values())) {
                if (run.state != st) {
                    continue;
                }
                dropCurrent(run, "Linie entfernt (Kartenänderung)");
                while (!run.queue.isEmpty()) {
                    TransitTrip trip = run.queue.poll();
                    trip.unserved("Linie entfernt (Kartenänderung)");
                    st.unserved++;
                    remember(st, trip);
                }
                runs.remove(run.vehicle.id());
            }
            lines.remove(st.line.id());
            sim.log(LogEntry.Category.WARNING, st.line.modeLabel() + "linie " + st.line.id() + " entfernt (Kartenänderung, t = " + tick + ")");
        }
    }

    long completedTrips() {
        return lines.values().stream().mapToLong(st -> st.completed).sum();
    }

    long unservedTrips() {
        return lines.values().stream().mapToLong(st -> st.unserved).sum();
    }

    long leftBehind() {
        return lines.values().stream().mapToLong(st -> st.leftBehind).sum();
    }

    /** Mittlere Abfahrtsabweichung am Endpunkt über alle Linien (s). */
    double averageDepartureDelayS() {
        long n = lines.values().stream().mapToLong(st -> st.departures).sum();
        return n == 0 ? 0.0 : (double) lines.values().stream().mapToLong(st -> st.departureDelaySum).sum() / n;
    }

    /** Für Tests: Laufzustand einer Linie. */
    LineState line(String lineId) {
        return lines.get(lineId);
    }

    Run run(int vehicleId) {
        return runs.get(vehicleId);
    }

    Map<String, LineState> lineStates() {
        return lines;
    }

    /** Für Tests: wartende Personen direkt setzen (z. B. 20 an einer Haltestelle). */
    void setWaiting(String lineId, String stopKey, int count) {
        LineState st = lines.get(lineId);
        Integer old = st.waiting.put(stopKey, count);
        st.generated += count - (old == null ? 0 : old); // gilt als Zulauf: Summen bleiben erhalten
    }

    /** Für Tests: Fahrgäste an Bord setzen. */
    void setOnBoard(int vehicleId, int count) {
        Run run = runs.get(vehicleId);
        run.state.generated += count - run.onBoard; // gelten als zugestiegen: Summen bleiben erhalten
        run.state.boarded += count - run.onBoard;
        run.onBoard = count;
    }

    static Map<String, Integer> copy(Map<String, Integer> m) {
        return new HashMap<>(m);
    }
}
