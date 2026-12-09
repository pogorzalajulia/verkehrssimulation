package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.environment.WeatherController;
import de.verkehrssimulation.events.CollisionKey;
import de.verkehrssimulation.events.EndCondition;
import de.verkehrssimulation.events.EventCause;
import de.verkehrssimulation.events.EventManager;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.RandomAccidentModel;
import de.verkehrssimulation.events.ServiceRole;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.events.TaskPlan;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.routing.RerouteDecision;
import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.TravelerProfile;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.TreeMap;

/**
 * Bindet Ereignisse, Wetter, Zufallsunfälle und Kollisionen in den Simulationskern ein (S10).
 *
 * <p><b>Ablauf je Tick</b> (nach den Befehlen, vor den Signalen): Wetter auswerten → fällige geplante
 * Ereignisse aktivieren → Endtermine prüfen → Aufgaben fortschreiben und erledigte Stellen räumen →
 * zusätzliche Nachfrage verteilen → bei t = 60, 120, … Zufallsversuche je Straßenrichtung → Routen mit
 * Sperrung prüfen. In jedem Subschritt werden Kontakte aus der tatsächlichen Belegung erkannt und
 * Fahrzeuge, die nach Unfall oder Panne zum Stehen kamen, außer Betrieb gesetzt.</p>
 *
 * <p><b>Einsatz (ab S11).</b> Sobald alle beteiligten Fahrzeuge stehen und die Sperrfläche eingerichtet
 * ist, wird der Einsatz alarmiert ({@link EmergencyService}). Eine Einsatzart gilt erst mit der Ankunft
 * ihres Fahrzeugs am Anfahrtspunkt als vor Ort; die Aufgaben laufen nach dem dokumentierten Plan, und
 * die Stelle wird erst nach der letzten Aufgabe frei, nie nach einer Frist. Das Abschleppfahrzeug
 * nimmt die Fahrzeuge mit; ihre Überführung endet mit seiner Ankunft am Betriebshof.</p>
 */
final class IncidentEngine {

    /** Erneute Prüfung gestrandeter Fahrzeuge spätestens nach dieser Zeit (s). */
    static final long CLOSURE_RECHECK_S = 15;
    /** Ein geplanter Unfall bzw. eine Panne wartet höchstens so lange, bis das Fahrzeug auf einer Spur fährt (s). */
    static final long PLANNED_INCIDENT_MAX_WAIT_S = 600;
    /** Sperrflächenzuschläge vor und hinter den Fahrzeugen (m): Panne, leicht, mittel, schwer. */
    static final double MARGIN_BREAKDOWN_M = 1.0;
    static final double MARGIN_LIGHT_M = 2.0;
    static final double MARGIN_MEDIUM_M = 10.0;
    static final double MARGIN_SEVERE_M = 15.0;
    private static final int ATTEMPT_HISTORY = 40;

    /** Ein Hindernis auf der geplanten Route ab dem Fahrzeug. */
    record Blockage(int routeIndex, boolean onCurrentRoad, String text) {
    }

    private record ClosureWait(long since, long nextCheck, long revision, String text) {
    }

    private record Pending(long tick, long firstTick, long sequence, PlannedEvent event) {
    }

    /** Laufende zusätzliche Nachfrage. */
    private static final class Demand {
        final TrafficEvent event;
        final PlannedEvent.HighDemand spec;
        final ArrayDeque<Long> pending = new ArrayDeque<>();
        int issued;
        int started;
        int delayed;
        int dropped;

        Demand(TrafficEvent event, PlannedEvent.HighDemand spec) {
            this.event = event;
            this.spec = spec;
        }

        long requestTick(int i) {
            return event.startTick() + (long) Math.floor((double) i * spec.windowS() / spec.extraTrips());
        }
    }

    private final Simulation sim;
    private RoadNetwork network;
    private final EventManager events;
    private final WeatherController weather;
    private final RandomStream random;
    private final PriorityQueue<Pending> planned = new PriorityQueue<>(
            Comparator.comparingLong(Pending::tick).thenComparingLong(Pending::sequence));
    private long plannedSequence;
    private final Map<String, String> contactEvents = new HashMap<>();
    private final Map<String, CollisionKey> contactKeys = new HashMap<>();
    private final Map<String, Long> established = new HashMap<>();
    private final Map<String, Demand> demands = new TreeMap<>();
    private final Map<Integer, ClosureWait> closureWaits = new TreeMap<>();
    private final ArrayDeque<RandomAccidentModel.Attempt> attempts = new ArrayDeque<>();
    private TrafficEvent weatherEvent;
    private final ArrayDeque<Double> preparedValues = new ArrayDeque<>();

    private long attemptCount;
    private long collisionAccidents;
    private long randomAccidents;
    private long specifiedAccidents;
    private long breakdowns;
    private long abortedTrips;
    private long closureReroutes;
    private long repeatedContacts;

    IncidentEngine(Simulation sim, EventManager events, WeatherController weather, RandomStream random) {
        this.sim = sim;
        this.network = sim.network();
        this.events = events;
        this.weather = weather;
        this.random = random;
    }

    // ===== Tickbeginn ======================================================================

    void beginTick(long t) {
        WeatherController.Change change = weather.update(t);
        if (change != null) {
            onWeatherChange(change);
        }
        activateDue(t);
        endTimed(t);
        progressIncidents(t);
        updateDemand(t);
        if (sim.config().randomAccidents() && RandomAccidentModel.isCheckTick(t)) {
            randomAttempts(t);
        }
        checkClosures(t);
    }

    // ----- Wetter ---------------------------------------------------------------------------

    void setWeatherManually(long t, Weather w) {
        WeatherController.Change c = weather.setManual(t, w);
        if (c != null) {
            onWeatherChange(c);
        } else {
            sim.log(LogEntry.Category.EVENT, "Wetter bleibt " + w.label() + "; Modus jetzt „manuell“");
        }
    }

    private void onWeatherChange(WeatherController.Change c) {
        if (weatherEvent != null && weatherEvent.isActive()) {
            events.end(weatherEvent, c.tick(), "Wetterwechsel zu " + c.to().label());
        }
        EventCause cause = switch (c.cause()) {
            case "manuell" -> EventCause.MANUAL;
            case "Zufallswechsel" -> EventCause.RANDOM;
            default -> EventCause.SCHEDULED;
        };
        Weather w = c.to();
        String text = Units.format("%s: Tempo × %.2f, Bremswirkung × %.2f, Sicht %.0f m, Unfallfaktor %.1f",
                w.label(), w.speedFactor(), w.brakeFactor(), w.visibilityM(), w.accidentFactor());
        weatherEvent = events.open(new EventManager.Spec(EventType.WEATHER, cause, null, "ganze Stadt", null, null, null,
                -1, EndCondition.NEXT_WEATHER, text, List.of()), c.tick());
        sim.applyWeather(w);
        sim.log(LogEntry.Category.EVENT, weatherEvent.id() + " Wetter " + c.from().label() + " → " + w.label() + " ("
                + c.cause() + "); " + text);
    }

    // ----- Geplante und manuelle Ereignisse -----------------------------------------------

    void schedule(PlannedEvent event, long runStartTick) {
        long at = runStartTick + event.atSecond();
        planned.add(new Pending(at, at, plannedSequence++, event));
    }

    private void activateDue(long t) {
        List<Pending> retry = new ArrayList<>();
        while (!planned.isEmpty() && planned.peek().tick() <= t) {
            Pending p = planned.poll();
            try {
                if (!activate(p.event(), EventCause.SCHEDULED, t)) {
                    if (t - p.firstTick() < PLANNED_INCIDENT_MAX_WAIT_S) {
                        retry.add(new Pending(t + 1, p.firstTick(), p.sequence(), p.event()));
                    } else {
                        sim.log(LogEntry.Category.WARNING, "Geplantes Ereignis entfällt: " + p.event().describe()
                                + " – Fahrzeug war " + PLANNED_INCIDENT_MAX_WAIT_S + " s nicht auf einer Spur unterwegs");
                    }
                }
            } catch (RuntimeException ex) {
                sim.log(LogEntry.Category.WARNING, "Geplantes Ereignis abgewiesen: " + p.event().describe() + " – " + ex.getMessage());
            }
        }
        planned.addAll(retry);
    }

    /**
     * Aktiviert ein Ereignis. Liefert {@code false}, wenn das betroffene Fahrzeug gerade nicht auf
     * einer Spur fährt (geplante Ereignisse warten dann auf die nächste Gelegenheit).
     */
    boolean activate(PlannedEvent spec, EventCause cause, long t) {
        switch (spec) {
            case PlannedEvent.Construction c -> startConstruction(c, cause, t);
            case PlannedEvent.Closure c -> startClosure(c, cause, t);
            case PlannedEvent.SignalFailure f -> startSignalFailure(f, cause, t);
            case PlannedEvent.HighDemand d -> startDemand(d, cause, t);
            case PlannedEvent.Breakdown b -> {
                Vehicle v = sim.vehicle(b.vehicleId());
                if (!canStopNow(v)) {
                    return false;
                }
                startIncident(v, EventType.BREAKDOWN, cause, null, t);
            }
            case PlannedEvent.Accident a -> {
                Vehicle v = sim.vehicle(a.vehicleId());
                if (!canStopNow(v)) {
                    return false;
                }
                startIncident(v, EventType.ACCIDENT, cause, a.severity(), t);
            }
            case PlannedEvent.AccidentOnRoad a -> {
                Vehicle v = vehicleAtMark(a.roadId(), a.atM());
                if (v == null) {
                    return false;
                }
                startIncident(v, EventType.ACCIDENT, cause, a.severity(), t);
            }
        }
        return true;
    }

    /** Erstes fahrendes Fahrzeug, dessen Front die Marke auf der Straße erreicht hat, oder {@code null}. */
    private Vehicle vehicleAtMark(String roadId, double atM) {
        Road road = network.road(roadId);
        Vehicle best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Vehicle v : sim.vehicles()) {
            if (!canStopNow(v) || v.type().isEmergencyType() || v.type() == VehicleType.TRAM
                    || !(network.segment(v.segmentId()) instanceof Lane lane) || lane.road() != road) {
                continue;
            }
            double distance = v.frontPositionM() - atM;
            if (distance >= 0.0 && v.frontPositionM() < lane.lengthM() - 20.0
                    && (distance < bestDistance - 1e-9 || (Math.abs(distance - bestDistance) <= 1e-9 && v.id() < best.id()))) {
                best = v;
                bestDistance = distance;
            }
        }
        return best;
    }

    private void startConstruction(PlannedEvent.Construction c, EventCause cause, long t) {
        Lane lane = network.lane(c.laneId());
        double from = Math.max(0.0, Math.min(c.fromM(), lane.lengthM()));
        double to = Math.max(from, Math.min(c.toM(), lane.lengthM()));
        TrafficEvent e = events.open(new EventManager.Spec(EventType.CONSTRUCTION, cause, null, "Spur " + lane.id(),
                lane.road().id(), null, null, t + c.durationS(), EndCondition.AT_TIME, c.describe(), List.of()), t);
        events.restrict(e, LaneRestriction.block(e.id(), lane.id(), from, to));
        if (c.neighborLimitKmh() > 0) {
            for (Lane other : lane.road().lanes()) {
                if (Math.abs(other.index() - lane.index()) == 1) {
                    events.restrict(e, LaneRestriction.limit(e.id(), other.id(),
                            OccupancyIndex.mapPosition(from, lane.lengthM(), other.lengthM()),
                            OccupancyIndex.mapPosition(to, lane.lengthM(), other.lengthM()), Units.kmhToMps(c.neighborLimitKmh())));
                }
            }
        }
        e.setStatus("bis t = " + e.plannedEndTick() + " s");
        sim.log(LogEntry.Category.EVENT, e.title() + " beginnt: " + e.effects() + "; Ende " + e.endCondition().label()
                + " t = " + e.plannedEndTick() + " s");
    }

    private TrafficEvent startClosure(PlannedEvent.Closure c, EventCause cause, long t) {
        Road road = network.road(c.roadId());
        boolean timed = c.durationS() > 0;
        TrafficEvent e = events.open(new EventManager.Spec(EventType.CLOSURE, cause, null, "Richtung " + road.id(),
                road.id(), null, null, timed ? t + c.durationS() : -1, timed ? EndCondition.AT_TIME : EndCondition.MANUAL_RELEASE,
                c.describe(), List.of()), t);
        for (Lane lane : road.lanes()) {
            events.restrict(e, LaneRestriction.block(e.id(), lane.id(), 0.0, lane.lengthM()));
        }
        e.setStatus(timed ? "bis t = " + e.plannedEndTick() + " s" : "bis zur manuellen Freigabe");
        sim.log(LogEntry.Category.EVENT, e.title() + ": " + road.id() + " voll gesperrt, " + e.endCondition().label()
                + (timed ? " t = " + e.plannedEndTick() + " s" : "") + "; Fahrzeuge im Abschnitt dürfen ihn verlassen");
        return e;
    }

    private void startSignalFailure(PlannedEvent.SignalFailure f, EventCause cause, long t) {
        SignalPlant plant = sim.plants().get(f.intersectionId());
        if (plant == null) {
            throw new IllegalArgumentException("Knoten " + f.intersectionId() + " hat keine Ampelanlage.");
        }
        TrafficEvent e = events.open(new EventManager.Spec(EventType.SIGNAL_FAILURE, cause, null, "Ampel " + f.intersectionId(),
                null, f.intersectionId(), null, t + f.durationS(), EndCondition.SIGNAL_RESTART, f.describe(), List.of()), t);
        plant.setFailed(true);
        e.setStatus("Rückfallbetrieb bis t = " + e.plannedEndTick() + " s");
        sim.log(LogEntry.Category.EVENT, e.title() + ": Anlage " + f.intersectionId() + " fällt aus (geordneter Übergang, "
                + "danach Vorfahrt nach Beschilderung) bis t = " + e.plannedEndTick() + " s");
    }

    private void startDemand(PlannedEvent.HighDemand d, EventCause cause, long t) {
        Place place = network.place(d.placeId());
        TrafficEvent e = events.open(new EventManager.Spec(EventType.HIGH_DEMAND, cause, null, place.name(), null, null,
                place.id(), t + d.windowS(), EndCondition.WINDOW_END, d.describe(), List.of()), t);
        demands.put(e.id(), new Demand(e, d));
        sim.log(LogEntry.Category.EVENT, e.title() + ": " + d.extraTrips() + " zusätzliche Fahrten zu " + place.name()
                + " im Fenster bis t = " + e.plannedEndTick() + " s");
    }

    /** Manueller Freigabebefehl für genau diesen Sperrgrund. */
    void releaseClosure(String eventId, long t) {
        TrafficEvent e = events.event(eventId);
        if (e.type() != EventType.CLOSURE) {
            throw new IllegalArgumentException(eventId + " ist keine Sperrung (" + e.type().label() + ").");
        }
        if (!e.isActive()) {
            throw new IllegalArgumentException(eventId + " ist bereits beendet.");
        }
        events.end(e, t, "manuell freigegeben");
        sim.log(LogEntry.Category.EVENT, e.title() + " manuell freigegeben" + remainingText(e));
    }

    TrafficEvent closeRoadManually(String roadId, long t) {
        return startClosure(new PlannedEvent.Closure(0, roadId, 0), EventCause.MANUAL, t);
    }

    // ----- Endtermine ------------------------------------------------------------------------

    private void endTimed(long t) {
        for (TrafficEvent e : events.active()) {
            if (e.plannedEndTick() < 0 || e.plannedEndTick() > t) {
                continue;
            }
            switch (e.type()) {
                case SIGNAL_FAILURE -> {
                    sim.plants().get(e.intersectionId()).setFailed(false);
                    events.end(e, t, "Endtermin; Anlage startet geordnet neu");
                    sim.log(LogEntry.Category.EVENT, e.title() + " beendet: Anlage " + e.intersectionId()
                            + " startet geordnet neu (Gelb, Alles-Rot bis Fläche frei)");
                }
                case HIGH_DEMAND -> {
                    Demand d = demands.remove(e.id());
                    if (d != null) {
                        d.dropped += d.pending.size();
                        d.pending.clear();
                        e.setStatus(demandStatus(d));
                    }
                    events.end(e, t, "Fenster beendet");
                    sim.log(LogEntry.Category.EVENT, e.title() + " beendet: " + e.status()
                            + "; entstandene Fahrten laufen regulär weiter");
                }
                default -> {
                    events.end(e, t, "Endtermin");
                    sim.log(LogEntry.Category.EVENT, e.title() + " beendet (Endtermin): nur die eigenen Wirkungen entfernt"
                            + remainingText(e));
                }
            }
        }
    }

    /** „; Spur X bleibt gesperrt durch E4“ für alle Spuren des Ereignisses, auf denen andere Gründe bestehen. */
    private String remainingText(TrafficEvent ended) {
        List<String> parts = new ArrayList<>();
        for (LaneRestriction r : ended.restrictions()) {
            List<String> reasons = events.reasonsOn(r.laneId());
            if (!reasons.isEmpty()) {
                String text = r.laneId() + " weiter betroffen durch " + String.join(", ", reasons);
                if (!parts.contains(text)) {
                    parts.add(text);
                }
            }
        }
        return parts.isEmpty() ? "" : "; " + String.join("; ", parts);
    }

    // ----- Unfall und Panne -----------------------------------------------------------------

    /** Einsatzfahrt: Anfahrt und Sperrungen regelt der Einsatzbetrieb (Ziel ist die gesperrte Stelle selbst). */
    static boolean onMission(Vehicle v) {
        return v.emergencyStatus() == de.verkehrssimulation.vehicle.EmergencyStatus.EN_ROUTE
                || v.emergencyStatus() == de.verkehrssimulation.vehicle.EmergencyStatus.ASSIGNED;
    }

    /** Fährt auf einer Spur, ganz auf der Straße, ohne laufenden Spurwechsel und ohne eigenes Ereignis. */
    static boolean canStopNow(Vehicle v) {
        return v.state() == VehicleState.DRIVING && !v.stopRequested() && v.incidentEventId() == null
                && v.trail().isEmpty() && v.laneChange() == null && v.frontPositionM() >= v.type().lengthM()
                && v.route() != null;
    }

    TrafficEvent startIncident(Vehicle v, EventType type, EventCause cause, Severity severity, long t) {
        Lane lane = (Lane) network.segment(v.segmentId());
        TrafficEvent e = events.open(new EventManager.Spec(type, cause, severity, v.label() + " auf " + lane.id(),
                lane.road().id(), null, null, -1, EndCondition.TASKS_COMPLETE,
                type.label() + " von " + v.label() + " (" + v.type().label() + ")", List.of(v.id())), t);
        v.requestStop(e.id(), type == EventType.ACCIDENT);
        interruptTrip(v, e, t);
        e.setStatus(type == EventType.ACCIDENT ? "Fahrzeug kommt zum Stehen" : "Fahrzeug rollt aus");
        switch (cause) {
            case RANDOM -> randomAccidents++;
            case COLLISION -> collisionAccidents++;
            default -> {
                if (type == EventType.ACCIDENT) {
                    specifiedAccidents++;
                }
            }
        }
        if (type == EventType.BREAKDOWN) {
            breakdowns++;
        }
        sim.log(LogEntry.Category.EVENT, e.title() + ": " + v.label() + " auf " + lane.id() + Units.format(" bei %.0f m", v.frontPositionM())
                + " – Fahrt unterbrochen, Aufgaben: " + roles(e.tasks()));
        return e;
    }

    private static String roles(TaskPlan plan) {
        List<String> names = new ArrayList<>();
        for (ServiceRole r : plan.requiredRoles()) {
            names.add(r.label());
        }
        return String.join(", ", names);
    }

    /** Die Ursprungsfahrt wird unterbrochen und gesondert gezählt; Stellplatzreservierungen entfallen. */
    private void interruptTrip(Vehicle v, TrafficEvent e, long t) {
        TripSchedule.Entry entry = sim.tripSchedule().next(v.id());
        if (entry != null && entry.status() == TripSchedule.Status.ACTIVE) {
            sim.tripSchedule().close(entry, TripSchedule.Status.CANCELLED, t, "Fahrt unterbrochen: " + e.title());
            sim.tripStatistics().recordCancelled(new de.verkehrssimulation.statistics.TripStatistics.CancelRecord(entry.id(), v.id(),
                    entry.departureTick(), t, "Fahrt unterbrochen: " + e.title()));
            abortedTrips++;
        }
        sim.parking().releaseAll(v.id());
        closureWaits.remove(v.id());
    }

    /** Im Subschritt: Ein Fahrzeug mit Haltewunsch steht. */
    void vehicleStopped(Vehicle v, long t) {
        TrafficEvent e = events.event(v.incidentEventId());
        v.putOutOfService(e.id(), t);
        sim.forgetEntryState(v);
        establishIfReady(e, t);
    }

    /** Setzt ein beteiligtes Fahrzeug sofort außer Betrieb (Kollision). */
    private void immobilize(Vehicle v, TrafficEvent collision, long t) {
        if (v.state() != VehicleState.DRIVING) {
            return;
        }
        String own = v.incidentEventId();
        v.putOutOfService(own != null ? own : collision.id(), t);
        sim.forgetEntryState(v);
        if (own == null) {
            interruptTrip(v, collision, t);
        } else {
            establishIfReady(events.event(own), t);
        }
    }

    /** Sobald alle beteiligten Fahrzeuge stehen, wird die Sperrfläche eingerichtet und die Aufgaben beginnen. */
    private void establishIfReady(TrafficEvent e, long t) {
        if (established.containsKey(e.id()) || !e.isActive()) {
            return;
        }
        for (int id : e.vehicleIds()) {
            Vehicle v = sim.vehicleOrNull(id);
            if (v != null && v.state() == VehicleState.DRIVING) {
                return;
            }
        }
        double margin = e.type() == EventType.BREAKDOWN ? MARGIN_BREAKDOWN_M : switch (e.severity()) {
            case LIGHT -> MARGIN_LIGHT_M;
            case MEDIUM -> MARGIN_MEDIUM_M;
            case SEVERE -> MARGIN_SEVERE_M;
        };
        boolean wholeDirection = e.type() == EventType.ACCIDENT && e.severity() == Severity.SEVERE;
        Map<String, List<double[]>> intervals = new TreeMap<>();
        for (int id : e.vehicleIds()) {
            Vehicle v = sim.vehicleOrNull(id);
            if (v != null && v.state() == VehicleState.OUT_OF_SERVICE) {
                collectBody(v, margin, wholeDirection, intervals);
            }
        }
        for (Map.Entry<String, List<double[]>> entry : intervals.entrySet()) {
            for (double[] iv : merge(entry.getValue())) {
                events.restrict(e, LaneRestriction.block(e.id(), entry.getKey(), iv[0], iv[1]));
            }
        }
        established.put(e.id(), t);
        e.setStatus("steht; Einsatz alarmiert");
        sim.log(LogEntry.Category.EVENT, e.title() + ": Sperrfläche eingerichtet – " + e.effects()
                + "; Aufgaben " + e.tasks().describe());
        sim.emergency().alarm(e, t);
    }

    private void collectBody(Vehicle v, double margin, boolean wholeDirection, Map<String, List<double[]>> out) {
        PathSegment seg = network.segment(v.segmentId());
        double front = v.frontPositionM();
        double length = v.type().lengthM();
        if (seg instanceof Lane lane) {
            addInterval(lane, Math.max(0.0, front - length - margin), Math.min(lane.lengthM(), front + margin), wholeDirection, out);
        }
        double remaining = length - front;
        for (Vehicle.TrailEntry entry : v.trail()) {
            if (remaining <= 0.0) {
                break;
            }
            if (network.segment(entry.segmentId()) instanceof Lane previous) {
                addInterval(previous, Math.max(0.0, previous.lengthM() - remaining - margin), previous.lengthM(), wholeDirection, out);
            }
            remaining -= entry.lengthM();
        }
    }

    private static void addInterval(Lane lane, double from, double to, boolean wholeDirection, Map<String, List<double[]>> out) {
        if (!wholeDirection) {
            out.computeIfAbsent(lane.id(), k -> new ArrayList<>()).add(new double[]{from, to});
            return;
        }
        for (Lane other : lane.road().lanes()) {
            out.computeIfAbsent(other.id(), k -> new ArrayList<>()).add(new double[]{
                    OccupancyIndex.mapPosition(from, lane.lengthM(), other.lengthM()),
                    OccupancyIndex.mapPosition(to, lane.lengthM(), other.lengthM())});
        }
    }

    private static List<double[]> merge(List<double[]> list) {
        list.sort(Comparator.comparingDouble(a -> a[0]));
        List<double[]> merged = new ArrayList<>();
        for (double[] iv : list) {
            if (!merged.isEmpty() && iv[0] <= merged.get(merged.size() - 1)[1] + 1e-9) {
                double[] last = merged.get(merged.size() - 1);
                last[1] = Math.max(last[1], iv[1]);
            } else {
                merged.add(new double[]{iv[0], iv[1]});
            }
        }
        return merged;
    }

    private void progressIncidents(long t) {
        for (TrafficEvent e : events.active()) {
            if (e.tasks() == null || !established.containsKey(e.id())) {
                continue;
            }
            e.tasks().advance(t);
            if (e.tasks().isComplete()) {
                clearIncident(e, t);
            } else {
                e.setStatus(e.tasks().describe());
            }
        }
    }

    /** Alle Aufgaben erledigt: Fahrzeuge abtransportieren, genau diese Sperrgründe aufheben. */
    private void clearIncident(TrafficEvent e, long t) {
        List<String> moved = new ArrayList<>();
        List<Vehicle> towed = new ArrayList<>();
        boolean towPresent = e.tasks().isPresent(ServiceRole.TOW);
        for (int id : e.vehicleIds()) {
            Vehicle v = sim.vehicleOrNull(id);
            if (v == null || v.state() != VehicleState.OUT_OF_SERVICE || !e.id().equals(v.incidentEventId())) {
                continue;
            }
            if (towPresent) {
                // Räumen erledigt: das Fahrzeug verlässt die Fahrbahn auf dem Abschleppwagen.
                sim.forgetEntryState(v);
                sim.reservations().releaseAll(v.id());
                v.loadForTow();
                towed.add(v);
                moved.add(v.label() + " aufgeladen");
            } else {
                Place place = transferPlace(v);
                sim.removeFromRoadAfterIncident(v, place, t);
                moved.add(v.label() + " → " + place.name());
            }
        }
        String done = e.tasks().describe();
        events.end(e, t, "alle Aufgaben abgeschlossen");
        e.setStatus(done);
        contactEvents.values().removeIf(id -> id.equals(e.id()));
        sim.log(LogEntry.Category.EVENT, e.title() + " freigegeben bei t = " + t + " s nach " + done
                + (moved.isEmpty() ? "" : "; " + String.join(", ", moved)) + remainingText(e));
        sim.emergency().release(e, towed, t);
    }

    /** Wohnort, falls dort Platz ist; sonst Depot oder Parkplatz mit freiem Platz (kleinste ID); sonst Wohnort. */
    private Place transferPlace(Vehicle v) {
        String home = v.homePlaceId();
        ParkingManager parking = sim.parking();
        if (home != null && (!parking.isLimited(home) || parking.free(home) > 0)) {
            return network.place(home);
        }
        for (Place p : new TreeMap<>(network.places()).values()) {
            if ((p.kind() == PlaceKind.DEPOT || p.kind() == PlaceKind.PARKING) && (!parking.isLimited(p.id()) || parking.free(p.id()) > 0)) {
                return p;
            }
        }
        return network.place(home != null ? home : new TreeMap<>(network.places()).firstKey());
    }

    // ----- Kollisionen ------------------------------------------------------------------------

    /**
     * Kontakt zweier Fahrzeuge aus der tatsächlichen Belegung. Ein fortbestehender Kontakt desselben
     * Paares führt zur selben Unfall-ID.
     *
     * @return {@code true} bei einem neuen Kontakt
     */
    boolean contact(Vehicle a, Vehicle b, String segmentId, Map<Integer, Double> speedsBefore, long t) {
        CollisionKey key = CollisionKey.of(a.id(), b.id(), t);
        if (contactEvents.containsKey(key.pair())) {
            repeatedContacts++;
            return false;
        }
        Vec2 va = sim.bodyPose(a).front().minus(sim.bodyPose(a).rear());
        Vec2 vb = sim.bodyPose(b).front().minus(sim.bodyPose(b).rear());
        double sa = speedsBefore.getOrDefault(a.id(), a.speedMps());
        double sb = speedsBefore.getOrDefault(b.id(), b.speedMps());
        Vec2 velocityA = va.length() < 1e-9 ? new Vec2(0, 0) : va.times(sa / va.length());
        Vec2 velocityB = vb.length() < 1e-9 ? new Vec2(0, 0) : vb.times(sb / vb.length());
        double deltaV = velocityA.minus(velocityB).length();
        Severity severity = Severity.fromRelativeSpeed(deltaV);
        PathSegment seg = network.segment(segmentId);
        String roadId = seg instanceof Lane lane ? lane.road().id() : null;
        String intersectionId = seg instanceof Movement m ? m.intersectionId() : null;
        TrafficEvent e = events.open(new EventManager.Spec(EventType.ACCIDENT, EventCause.COLLISION, severity,
                "V" + key.lowerVehicleId() + "/V" + key.higherVehicleId() + " auf " + segmentId, roadId, intersectionId, null,
                -1, EndCondition.TASKS_COMPLETE, Units.format("Kontakt %s, |Δv| = %.1f m/s", key, deltaV),
                List.of(key.lowerVehicleId(), key.higherVehicleId())), t);
        contactEvents.put(key.pair(), e.id());
        contactKeys.put(key.pair(), key);
        collisionAccidents++;
        sim.log(LogEntry.Category.EVENT, e.title() + ": Kollision " + key + " auf " + segmentId
                + Units.format(", |Δv| = %.1f m/s → %s", deltaV, severity.label()) + "; Aufgaben: " + roles(e.tasks()));
        immobilize(a, e, t);
        immobilize(b, e, t);
        establishIfReady(e, t);
        return true;
    }

    // ----- Zufallsunfälle ---------------------------------------------------------------------

    private void randomAttempts(long t) {
        OccupancyIndex occupancy = sim.currentOccupancy();
        Weather current = weather.current();
        for (Road road : new TreeMap<>(network.roads()).values()) {
            double available = 0.0;
            double occupied = 0.0;
            for (Lane lane : road.lanes()) {
                if (!lane.allows(AccessClass.CAR)) {
                    continue;
                }
                double blocked = 0.0;
                List<double[]> spans = new ArrayList<>();
                for (LaneRestriction r : events.restrictionsOn(lane.id())) {
                    if (r.blocked()) {
                        spans.add(new double[]{r.fromM(), r.toM()});
                    }
                }
                for (double[] iv : merge(spans)) {
                    blocked += iv[1] - iv[0];
                }
                available += Math.max(0.0, lane.lengthM() - blocked);
                for (OccupancyIndex.Occupant o : occupancy.on(lane.id())) {
                    if (!o.laneChangeGhost()) {
                        occupied += Math.max(0.0, Math.min(lane.lengthM(), o.frontM()) - Math.max(0.0, o.rearM()));
                    }
                }
            }
            double density = RandomAccidentModel.density(occupied, available);
            List<Integer> candidates = new ArrayList<>();
            for (Vehicle v : sim.vehicles()) {
                if (canStopNow(v) && !v.type().isEmergencyType() && v.speedMps() >= RandomAccidentModel.MIN_CANDIDATE_SPEED_MPS
                        && network.segment(v.segmentId()) instanceof Lane lane && lane.road() == road) {
                    candidates.add(v.id());
                }
            }
            java.util.function.DoubleSupplier values = this::nextAccidentValue;
            if (sim.config().accidentDraws() == AccidentDraws.PREPARED && preparedValues.isEmpty()) {
                double[] prepared = AccidentDraws.prepared(sim.config().seed(), t, road.id());
                int[] next = {0};
                values = () -> prepared[next[0]++];
            }
            Optional<RandomAccidentModel.Attempt> attempt = RandomAccidentModel.attempt(road.id(), t, density, current,
                    candidates, values);
            if (attempt.isEmpty()) {
                continue;
            }
            attemptCount++;
            attempts.addLast(attempt.get());
            sim.measurements().addAccidentAttempt(new de.verkehrssimulation.statistics.MeasurementLog.AccidentAttempt(t, road.id(),
                    attempt.get().probability(), attempt.get().triggered()));
            while (attempts.size() > ATTEMPT_HISTORY) {
                attempts.removeFirst();
            }
            if (attempt.get().triggered()) {
                Vehicle v = sim.vehicle(attempt.get().vehicleId());
                sim.log(LogEntry.Category.EVENT, attempt.get().describe());
                startIncident(v, EventType.ACCIDENT, EventCause.RANDOM, attempt.get().severity(), t);
            }
        }
    }

    /** Nächster vorbereiteter Wert: zuerst ausdrücklich vorgegebene (Prüffall), sonst der Ereignisstrom. */
    private double nextAccidentValue() {
        Double prepared = preparedValues.pollFirst();
        return prepared != null ? prepared : random.nextUnit();
    }

    /** Prüfzugang: Werte, die die nächsten Zufallsversuche anstelle des Ereignisstroms verwenden. */
    void prepareAccidentValues(double... values) {
        for (double v : values) {
            if (!(v >= 0.0 && v < 1.0)) {
                throw new IllegalArgumentException("Vorbereitete Werte liegen in [0, 1): " + v);
            }
            preparedValues.addLast(v);
        }
    }

    // ----- Zusätzliche Nachfrage --------------------------------------------------------------

    private void updateDemand(long t) {
        for (Demand d : demands.values()) {
            while (d.issued < d.spec.extraTrips() && d.requestTick(d.issued) <= t) {
                d.pending.addLast(d.requestTick(d.issued));
                d.issued++;
            }
            while (!d.pending.isEmpty()) {
                Vehicle v = availableFor(d.spec.placeId(), t);
                if (v == null) {
                    break; // alle geeigneten Fahrzeuge belegt: Anforderung wartet und wird als verzögert gekennzeichnet
                }
                long requested = d.pending.pollFirst();
                String origin = v.currentPlaceId();
                sim.planTrip(v.id(), d.spec.placeId(), t, d.spec.stayS(), "Veranstaltung " + d.event.id(), List.of());
                if (origin != null && !origin.equals(d.spec.placeId())) {
                    sim.planTrip(v.id(), origin, -1, 0, "Rückfahrt " + d.event.id(), List.of());
                }
                d.started++;
                if (t > requested) {
                    d.delayed++;
                    sim.log(LogEntry.Category.EVENT, d.event.id() + ": " + v.label() + " übernimmt Anforderung von t = " + requested
                            + " s verzögert um " + (t - requested) + " s (Fahrzeuge waren belegt)");
                }
            }
            d.event.setStatus(demandStatus(d));
        }
    }

    private static String demandStatus(Demand d) {
        return d.started + "/" + d.spec.extraTrips() + " Fahrten angefordert, " + d.delayed + " verzögert"
                + (d.pending.isEmpty() ? "" : ", " + d.pending.size() + " warten auf ein freies Fahrzeug")
                + (d.dropped > 0 ? ", " + d.dropped + " entfallen" : "");
    }

    /** Freies Fahrzeug (kleinste ID): geparkt, bereit, ohne offene Fahrten, kein Einsatzfahrzeug, Ziel erreichbar. */
    private Vehicle availableFor(String placeId, long t) {
        for (Vehicle v : sim.vehicles()) {
            if (v.state() == VehicleState.PARKED && v.type().accessClass() == AccessClass.CAR && !v.type().isEmergencyType()
                    && v.readyAtTick() <= t && v.currentPlaceId() != null && !v.currentPlaceId().equals(placeId)
                    && sim.tripSchedule().pending(v.id()).isEmpty() && sim.reachable(v.type(), v.currentPlaceId(), placeId)) {
                return v;
            }
        }
        return null;
    }

    // ----- Sperrung auf der Route -------------------------------------------------------------

    /**
     * Prüft Fahrzeuge, deren geplante Route ab dem Verzweigungspunkt gesperrt ist: im Modus
     * „Umleiten“ jede legale Ersatzroute (ohne Ersparnisschwelle), sonst bzw. ohne Ersatz warten.
     * Unveränderte Lage wird spätestens nach 15 s erneut geprüft, eine Änderung der Sperrlage sofort.
     */
    private void checkClosures(long t) {
        long revision = events.revision();
        for (Vehicle v : sim.vehicles()) {
            if (v.state() != VehicleState.DRIVING || v.route() == null || v.stopRequested() || onMission(v)) {
                continue;
            }
            Blockage b = blockageAhead(v);
            ClosureWait wait = closureWaits.get(v.id());
            if (b == null) {
                if (wait != null) {
                    closureWaits.remove(v.id());
                    sim.log(LogEntry.Category.ROUTING, v.label() + ": Weg wieder frei (" + wait.text() + " aufgehoben) nach "
                            + (t - wait.since()) + " s");
                }
                continue;
            }
            if (wait != null && wait.revision() == revision && t < wait.nextCheck()) {
                continue;
            }
            if (sim.config().closureStrategy() == ClosureStrategy.DETOUR && !v.route().fixed() && !b.onCurrentRoad()
                    && detour(v, b, t)) {
                closureWaits.remove(v.id());
                continue;
            }
            if (wait == null) {
                String why = b.onCurrentRoad() ? "Sperrfläche auf der aktuellen Straße – wartet davor"
                        : v.route().fixed() ? "feste Strecke – wartet vor der Sperre"
                        : sim.config().closureStrategy() == ClosureStrategy.WAIT ? "Modus „Warten“ – hält vor der Sperre"
                        : "kein legaler Ersatzweg – wartet vor der Sperre";
                sim.log(LogEntry.Category.ROUTING, v.label() + ": " + b.text() + "; " + why);
            }
            closureWaits.put(v.id(), new ClosureWait(wait == null ? t : wait.since(), t + CLOSURE_RECHECK_S, revision, b.text()));
        }
        closureWaits.keySet().removeIf(id -> {
            Vehicle v = sim.vehicleOrNull(id);
            return v == null || v.state() != VehicleState.DRIVING;
        });
    }

    /** Erstes gesperrtes Element der Route ab dem Fahrzeug oder {@code null}. */
    Blockage blockageAhead(Vehicle v) {
        List<String> roads = v.route().roadIds();
        int index = v.routeIndex();
        AccessClass access = v.type().accessClass();
        PathSegment seg = network.segment(v.segmentId());
        if (seg instanceof Lane current) {
            boolean allBlocked = true;
            for (Lane lane : current.road().lanes()) {
                if (!lane.allows(access)) {
                    continue;
                }
                double pos = OccupancyIndex.mapPosition(v.frontPositionM(), current.lengthM(), lane.lengthM());
                boolean blocked = false;
                for (LaneRestriction r : events.restrictionsOn(lane.id())) {
                    if (r.blocked() && r.fromM() >= pos - 1e-9) {
                        blocked = true;
                        break;
                    }
                }
                if (!blocked) {
                    allBlocked = false;
                    break;
                }
            }
            if (allBlocked) {
                return new Blockage(index, true, "Sperrung voraus auf " + current.road().id() + " (" + reasons(current.road()) + ")");
            }
        }
        boolean committed = seg instanceof Movement || sim.holdsNextReservation(v);
        for (int k = index; k < roads.size() - 1; k++) {
            if (!(k == index && committed) && !transitionUsable(roads.get(k), roads.get(k + 1), access)) {
                return new Blockage(k, false, "Übergang " + roads.get(k) + " → " + roads.get(k + 1) + " gesperrt ("
                        + reasons(network.road(roads.get(k + 1))) + ")");
            }
            Road next = network.road(roads.get(k + 1));
            if (!events.roadUsable(next, access)) {
                return new Blockage(k + 1, false, "Sperrung auf " + next.id() + " (" + reasons(next) + ")");
            }
        }
        return null;
    }

    private boolean transitionUsable(String fromRoad, String toRoad, AccessClass access) {
        for (Movement m : network.movementsBetween(fromRoad, toRoad)) {
            if (m.allows(access) && events.movementUsable(m, access)) {
                return true;
            }
        }
        return false;
    }

    private String reasons(Road road) {
        List<String> titles = new ArrayList<>();
        for (Lane lane : road.lanes()) {
            for (String id : events.reasonsOn(lane.id())) {
                String title = events.event(id).title();
                if (!titles.contains(title)) {
                    titles.add(title);
                }
            }
        }
        return titles.isEmpty() ? "Zufahrt" : String.join(", ", titles);
    }

    /** Umleitung ab dem Verzweigungspunkt vor der Sperre; jede legale Ersatzroute wird gewählt. */
    private boolean detour(Vehicle v, Blockage b, long t) {
        List<String> roads = v.route().roadIds();
        int index = v.routeIndex();
        PathSegment seg = network.segment(v.segmentId());
        int branch = seg instanceof Movement || sim.holdsNextReservation(v) ? index + 1 : index;
        TravelerProfile profile = sim.travelerProfile(v.type());
        String destination = v.trip().destination().accessIntersectionId();
        for (int k = branch; k <= Math.min(branch + 1, b.routeIndex()); k++) {
            if (k == b.routeIndex() && !events.roadUsable(network.road(roads.get(k)), v.type().accessClass())) {
                break; // die Verzweigungsstraße selbst ist gesperrt
            }
            RouteResult result = sim.planner().planFromRoad(network, roads.get(k), destination, profile);
            if (!(result instanceof RouteResult.Found found) || found.route().size() < 2) {
                continue;
            }
            List<String> alternative = found.route().roadIds();
            if (k == index && seg instanceof Lane lane && !sim.reachableFrom(lane, alternative.get(1), v)) {
                continue; // nicht mehr legal erreichbar: ab der nächsten Straße prüfen
            }
            List<String> chosen = new ArrayList<>(roads.subList(index, k));
            chosen.addAll(alternative);
            RerouteDecision decision = RerouteDecision.forClosure(found.route().estimatedSeconds(), sim.config().rerouteThresholdS());
            RerouteRecord record = new RerouteRecord(t, v.id(), v.trip().id(), b.text(), decision,
                    network.road(roads.get(k)).toId(), chosen, true, sim.planner().estimator().describe());
            v.replaceRoute(v.trip(), new Route(chosen, found.route().estimatedSeconds(), false));
            sim.recordReroute(record);
            closureReroutes++;
            sim.log(LogEntry.Category.ROUTING, v.label() + ": Umleitung wegen " + b.text() + " – " + decision.describe()
                    + "; ab " + record.switchNodeId() + ": " + String.join(" → ", alternative));
            return true;
        }
        return false;
    }

    // ===== Kartenänderung (S13) ==============================================================

    /** Geplante Ereignisse, die nach einer Kartenänderung keinen Bezug mehr hätten (Text für die Vorschau). */
    List<String> invalidPlans(RoadNetwork candidate, java.util.Set<Integer> removedVehicles) {
        List<String> out = new ArrayList<>();
        for (Pending p : planned) {
            String why = invalidReason(p.event(), candidate, removedVehicles);
            if (why != null) {
                out.add("geplantes Ereignis „" + p.event().describe() + "“ entfällt: " + why);
            }
        }
        return out;
    }

    private static String invalidReason(PlannedEvent e, RoadNetwork n, java.util.Set<Integer> removedVehicles) {
        if (e instanceof PlannedEvent.Construction c && !n.hasLane(c.laneId())) {
            return "Spur " + c.laneId() + " existiert nicht mehr";
        }
        if (e instanceof PlannedEvent.Closure c && !n.hasRoad(c.roadId())) {
            return "Straße " + c.roadId() + " existiert nicht mehr";
        }
        if (e instanceof PlannedEvent.AccidentOnRoad a && !n.hasRoad(a.roadId())) {
            return "Straße " + a.roadId() + " existiert nicht mehr";
        }
        if (e instanceof PlannedEvent.SignalFailure f && !n.hasIntersection(f.intersectionId())) {
            return "Knoten " + f.intersectionId() + " existiert nicht mehr";
        }
        if (e instanceof PlannedEvent.HighDemand d && !n.places().containsKey(d.placeId())) {
            return "Ziel " + d.placeId() + " existiert nicht mehr";
        }
        if (e instanceof PlannedEvent.Breakdown b && removedVehicles.contains(b.vehicleId())) {
            return "V" + b.vehicleId() + " wird entfernt";
        }
        if (e instanceof PlannedEvent.Accident a && removedVehicles.contains(a.vehicleId())) {
            return "V" + a.vehicleId() + " wird entfernt";
        }
        return null;
    }

    /** Übernimmt das neue Netz und verwirft geplante Ereignisse ohne Bezug. */
    void rebind(RoadNetwork newNetwork, java.util.Set<Integer> removedVehicles) {
        this.network = newNetwork;
        List<Pending> keep = new ArrayList<>();
        for (Pending p : planned) {
            String why = invalidReason(p.event(), newNetwork, removedVehicles);
            if (why == null) {
                keep.add(p);
            } else {
                sim.log(LogEntry.Category.EVENT, "Geplantes Ereignis „" + p.event().describe() + "“ entfällt: " + why);
            }
        }
        planned.clear();
        planned.addAll(keep);
        removedVehicles.forEach(closureWaits::remove);
    }

    // ===== Lesezugriffe ======================================================================

    EventManager events() {
        return events;
    }

    WeatherController weather() {
        return weather;
    }

    List<RandomAccidentModel.Attempt> recentAttempts() {
        return List.copyOf(attempts);
    }

    /** Wartegrund wegen Sperrung für die Detailansicht oder {@code null}. */
    String closureText(Vehicle v, long t) {
        ClosureWait w = closureWaits.get(v.id());
        return w == null ? null : w.text() + " – wartet seit " + (t - w.since()) + " s";
    }

    int waitingAtClosures() {
        return closureWaits.size();
    }

    long attemptCount() {
        return attemptCount;
    }

    long collisionAccidents() {
        return collisionAccidents;
    }

    long randomAccidents() {
        return randomAccidents;
    }

    long specifiedAccidents() {
        return specifiedAccidents;
    }

    long breakdowns() {
        return breakdowns;
    }

    long abortedTrips() {
        return abortedTrips;
    }

    long closureReroutes() {
        return closureReroutes;
    }

    long repeatedContacts() {
        return repeatedContacts;
    }

    CollisionKey contactKey(int a, int b) {
        return contactKeys.get(Math.min(a, b) + "/" + Math.max(a, b));
    }

    String contactEvent(int a, int b) {
        return contactEvents.get(Math.min(a, b) + "/" + Math.max(a, b));
    }
}
