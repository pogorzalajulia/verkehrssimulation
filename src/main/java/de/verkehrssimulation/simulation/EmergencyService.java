package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.events.DispatchPolicy;
import de.verkehrssimulation.events.EventManager;
import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.events.Mission;
import de.verkehrssimulation.events.ServiceRole;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.routing.Destination;
import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.Trip;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.traffic.TrafficRules;
import de.verkehrssimulation.traffic.sensor.Sensor;
import de.verkehrssimulation.traffic.sensor.SensorNetwork;
import de.verkehrssimulation.traffic.sensor.SensorType;
import de.verkehrssimulation.vehicle.EmergencyStatus;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Einsatzbetrieb (S11, Abschnitt 6.7 und 6.7.1).
 *
 * <p><b>Disposition</b> sofort zu Beginn des Ticks nach der Alarmierung, nach Freigabe eines Fahrzeugs
 * oder einer Strecke und alle 15 s: wartende Einsätze nach Schwere, Eingang und ID; je erforderlicher
 * Einsatzart das freie Fahrzeug mit der kürzesten legalen Anfahrt (Gleichstand: kleinere ID). Fehlt ein
 * Fahrzeug oder ein Weg, bleibt die Einsatzart mit sichtbarem Grund offen.</p>
 *
 * <p><b>Anfahrtspunkt:</b> auf der Ereignisstraße vor der Sperrfläche. Ein Fahrzeug ist angekommen,
 * sobald es höchstens {@value #ARRIVAL_DISTANCE_M} m entlang des Fahrwegs davor ist; steht es länger
 * als {@value #HINDERED_STANDSTILL_S} s höchstens {@value #HINDERED_ZONE_M} m davor fest, gilt die
 * Anfahrt als behindert und die letzten Meter werden zu Fuß zurückgelegt. Danach stellt sich das
 * Fahrzeug an der Einsatzstelle ab (Seitenraum bzw. Sperrfläche) und belegt keine offene Spur.</p>
 *
 * <p><b>Freigabe:</b> erst nach der letzten Aufgabe. Gebundene Fahrzeuge fahren dann ohne Sondersignal
 * zurück und werden an ihrer Wache wieder disponierbar. Das Abschleppfahrzeug nimmt Unfall- bzw.
 * Pannenfahrzeuge mit; mit seiner Ankunft am Betriebshof ist die Überführung abgeschlossen.</p>
 *
 * <p><b>Platzmachen:</b> Fahrzeuge auf dem Fahrweg eines Einsatzfahrzeugs mit Sondersignal reagieren,
 * wenn das Horn entlang des Weges höchstens den Hörabstand (Standard 300 m) entfernt ist oder das
 * Fahrzeug innerhalb der optischen Reichweite (Wetter) liegt. Parallele Straßen liegen nicht auf dem
 * Fahrweg und reagieren nicht.</p>
 */
final class EmergencyService {

    static final double ARRIVAL_DISTANCE_M = 15.0;
    static final double HINDERED_ZONE_M = 100.0;
    static final double HINDERED_STANDSTILL_S = 3.0;
    /** Festgefahren weiter entfernt: nach so langem Stillstand innerhalb dieser Entfernung zu Fuß weiter. */
    static final double BLOCKED_ZONE_M = 300.0;
    static final double BLOCKED_STANDSTILL_S = 30.0;
    static final double JUNCTION_YIELD_DISTANCE_M = 120.0;
    static final double YIELD_RATE_MPS = 1.0;
    static final double PASS_RATE_MPS = 1.5;
    static final double SCENE_SPACING_M = 2.0;
    /** Erst wenn das Heck so weit hinter dem Knoten ist, hält ein Fahrzeug zum Platzmachen an (m). */
    static final double CLEAR_OF_JUNCTION_M = 2.0;
    private static final int HISTORY = 20;

    /** Kanal, über den ein Einsatzfahrzeug erkannt wurde. */
    enum Perception {
        HORN("Martinshorn"), SIGHT("Sicht"), NONE("nicht erkannt");

        private final String label;

        Perception(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    /** Anfahrtspunkt einer Einsatzstelle: Straße, Spur und Längsposition auf dieser Spur. */
    record Target(Road road, Lane lane, double positionM) {
    }

    private record YieldOrder(Vehicle emergency, double target, boolean room, String note, double distance) {
    }

    private final Simulation sim;
    private RoadNetwork network;
    private final EventManager events;
    private final Map<String, Mission> missions = new LinkedHashMap<>();
    private final List<Mission> history = new ArrayList<>();
    private final Map<Integer, Double> standstill = new HashMap<>();
    private final Map<Integer, List<Integer>> towLoads = new TreeMap<>();
    private final Map<Integer, String> towEvents = new HashMap<>();
    private final Map<Integer, de.verkehrssimulation.simulation.VehicleSnapshot.BodyPose> scenePoses = new HashMap<>();
    private final Map<Integer, Route> plannedRoutes = new HashMap<>();
    private final Map<Integer, Target> vehicleTargets = new HashMap<>();
    /** Bereits belegte Abstelllänge je Einsatzstelle (Fahrzeuge stehen hintereinander im Seitenraum). */
    private final Map<String, Double> sceneSlots = new HashMap<>();
    private boolean dispatchPending;
    private boolean freed;
    private long lastDispatchTick = Long.MIN_VALUE / 2;
    private long lastRevision = -1;

    private long arrivals;
    private final List<de.verkehrssimulation.statistics.ServiceRecords.EmergencyArrival> arrivalRecords = new ArrayList<>();
    private double responseSum;
    private long hinderedArrivals;
    private long yieldStarts;
    private long transfers;

    EmergencyService(Simulation sim, EventManager events) {
        this.sim = sim;
        this.network = sim.network();
        this.events = events;
    }

    static VehicleType typeFor(ServiceRole role) {
        return switch (role) {
            case POLICE -> VehicleType.POLICE;
            case FIRE -> VehicleType.FIRE_ENGINE;
            case AMBULANCE -> VehicleType.AMBULANCE;
            case TOW -> VehicleType.TOW_TRUCK;
        };
    }

    static String noFreeText(ServiceRole role) {
        return switch (role) {
            case POLICE -> "kein freier Polizeiwagen";
            case FIRE -> "kein freies Feuerwehrfahrzeug";
            case AMBULANCE -> "kein freier Rettungswagen";
            case TOW -> "kein freies Abschleppfahrzeug";
        };
    }

    /** Hörabstand (Horn) oder Sicht; „genau 300 m“ zählt noch. */
    static Perception perceive(double distanceM, boolean horn, double hearingM, double visibilityM) {
        if (horn && distanceM <= hearingM + 1e-9) {
            return Perception.HORN;
        }
        if (distanceM <= visibilityM + 1e-9) {
            return Perception.SIGHT;
        }
        return Perception.NONE;
    }

    // ===== Alarmierung und Disposition ==================================================

    void alarm(TrafficEvent event, long tick) {
        if (event.tasks() == null || missions.containsKey(event.id())) {
            return;
        }
        Mission m = new Mission(event, tick);
        missions.put(event.id(), m);
        dispatchPending = true;
        sim.log(LogEntry.Category.EVENT, "Alarmierung " + event.id() + ": " + event.title() + " – benötigt "
                + String.join(", ", event.tasks().requiredRoles().stream().map(ServiceRole::label).toList()));
    }

    void beginTick(long t) {
        if (dispatchPending || freed || events.revision() != lastRevision
                || t - lastDispatchTick >= DispatchPolicy.RECHECK_INTERVAL_S) {
            dispatch(t);
        }
        departAssigned(t);
        returnFromScenes(t);
        departReturning(t);
        checkRoutes(t);
        updatePriorityRequests(t);
        planYielding(t);
    }

    private void dispatch(long t) {
        List<Mission> waiting = new ArrayList<>();
        for (Mission m : missions.values()) {
            if (!m.released() && !m.unassignedRoles().isEmpty()) {
                waiting.add(m);
            }
        }
        waiting.sort(DispatchPolicy.QUEUE_ORDER);
        Set<Integer> taken = new HashSet<>();
        for (Mission m : waiting) {
            Target target = target(m);
            if (target == null) {
                continue;
            }
            for (ServiceRole role : m.unassignedRoles()) {
                VehicleType type = typeFor(role);
                List<Vehicle> free = new ArrayList<>();
                boolean anyOfType = false;
                for (Vehicle v : sim.vehicles()) {
                    if (v.type() != type) {
                        continue;
                    }
                    anyOfType = true;
                    if (v.emergencyStatus() == EmergencyStatus.FREE && v.state() == VehicleState.PARKED && !taken.contains(v.id())) {
                        free.add(v);
                    }
                }
                if (free.isEmpty()) {
                    open(m, role, anyOfType ? noFreeText(role) : "kein " + type.label() + " im Bestand", t);
                    continue;
                }
                // Anfahrt in Fahrtrichtung der Stelle; ist sie nicht erreichbar, über die Gegenrichtung.
                Target chosen = target;
                Map<Integer, Route> routes = new HashMap<>();
                List<DispatchPolicy.Candidate> candidates = candidates(free, target, routes);
                Target opposite = opposite(target);
                if (candidates.isEmpty() && opposite != null) {
                    candidates = candidates(free, opposite, routes);
                    chosen = opposite;
                }
                Optional<DispatchPolicy.Candidate> best = DispatchPolicy.choose(candidates);
                if (best.isEmpty()) {
                    open(m, role, "Zufahrt blockiert: kein legaler Weg von der Wache zu " + target.road().id()
                            + (opposite == null ? "" : " oder " + opposite.road().id()), t);
                    continue;
                }
                Vehicle v = sim.vehicle(best.get().vehicleId());
                taken.add(v.id());
                v.assignMission(m.eventId());
                plannedRoutes.put(v.id(), routes.get(v.id()));
                vehicleTargets.put(v.id(), chosen);
                m.assign(role, v.id(), t, best.get().etaS());
                sim.log(LogEntry.Category.EVENT, m.eventId() + ": Zuteilung " + role.label() + " " + v.label()
                        + Units.format(" (geschätzte Anfahrt %.0f s, %d Kandidat%s)", best.get().etaS(), candidates.size(),
                        candidates.size() == 1 ? "" : "en")
                        + (chosen == target ? "" : " – Anfahrt über die Gegenrichtung " + chosen.road().id()));
            }
            m.event().setStatus(m.describe(t));
        }
        dispatchPending = false;
        freed = false;
        lastRevision = events.revision();
        lastDispatchTick = t;
    }

    private List<DispatchPolicy.Candidate> candidates(List<Vehicle> free, Target target, Map<Integer, Route> routes) {
        List<DispatchPolicy.Candidate> candidates = new ArrayList<>();
        for (Vehicle v : free) {
            RouteResult r = sim.planner().planToRoad(network, v.locationIntersectionId(), target.road().id(),
                    sim.travelerProfile(v.type()));
            if (r instanceof RouteResult.Found f) {
                candidates.add(new DispatchPolicy.Candidate(v.id(), f.route().estimatedSeconds()));
                routes.put(v.id(), f.route());
            }
        }
        return candidates;
    }

    /** Gegenüberliegende Stelle auf der Gegenrichtung (linke Spur, nächste zur Stelle) oder {@code null}. */
    Target opposite(Target target) {
        Optional<String> id = target.road().oppositeRoadId();
        if (id.isEmpty() || !network.hasRoad(id.get())) {
            return null;
        }
        Road road = network.road(id.get());
        Lane lane = road.lanes().get(road.lanes().size() - 1);
        double share = target.positionM() / target.lane().lengthM();
        return new Target(road, lane, Math.max(0.0, lane.lengthM() * (1.0 - share) - ARRIVAL_DISTANCE_M / 2.0));
    }

    /** Anfahrtspunkt eines zugeteilten Fahrzeugs (bei Zuteilung festgelegt). */
    private Target targetOf(Vehicle v, Mission m) {
        Target t = vehicleTargets.get(v.id());
        return t != null ? t : m == null ? null : target(m);
    }

    private void open(Mission m, ServiceRole role, String reason, long t) {
        if (!reason.equals(m.openReasons().get(role))) {
            sim.log(LogEntry.Category.EVENT, m.eventId() + ": " + role.label() + " offen – " + reason);
        }
        m.setOpenReason(role, reason, t);
    }

    /** Anfahrtspunkt: Anfang der Sperrfläche, sonst Heck des beteiligten Fahrzeugs, sonst Straßenmitte. */
    Target target(Mission m) {
        TrafficEvent e = m.event();
        LaneRestriction best = null;
        for (LaneRestriction r : e.restrictions()) {
            if (r.blocked() && network.hasLane(r.laneId()) && (best == null || r.fromM() < best.fromM())) {
                best = r;
            }
        }
        if (best != null) {
            Lane lane = network.lane(best.laneId());
            return new Target(lane.road(), lane, best.fromM());
        }
        for (int id : e.vehicleIds()) {
            Vehicle v = sim.vehicleOrNull(id);
            if (v == null || !v.state().isOnRoad()) {
                continue;
            }
            PathSegment seg = network.segment(v.segmentId());
            if (seg instanceof Lane lane) {
                return new Target(lane.road(), lane, Math.max(0.0, v.frontPositionM() - v.type().lengthM()));
            }
            if (seg instanceof Movement mv) {
                return new Target(mv.fromLane().road(), mv.fromLane(), mv.fromLane().lengthM());
            }
        }
        if (e.roadId() != null && network.hasRoad(e.roadId())) {
            Lane lane = network.road(e.roadId()).lanes().get(0);
            return new Target(lane.road(), lane, lane.lengthM() / 2.0);
        }
        return null;
    }

    /** Ausrücken: aus der Wache auf die erste Straße, sobald die Einfahrt frei ist. */
    private void departAssigned(long t) {
        for (Vehicle v : sim.vehicles()) {
            if (v.emergencyStatus() != EmergencyStatus.ASSIGNED) {
                continue;
            }
            Mission m = missions.get(v.missionEventId());
            Target target = targetOf(v, m);
            if (target == null) {
                continue;
            }
            Route route = plannedRoutes.get(v.id());
            RouteResult fresh = sim.planner().planToRoad(network, v.locationIntersectionId(), target.road().id(),
                    sim.travelerProfile(v.type()));
            if (fresh instanceof RouteResult.Found f) {
                route = f.route();
            }
            if (route == null) {
                continue;
            }
            Place station = network.place(v.currentPlaceId() != null ? v.currentPlaceId() : v.homePlaceId());
            Trip trip = new Trip("einsatz-" + m.eventId() + "-V" + v.id(), "Einsatz " + m.eventId(), v.locationIntersectionId(),
                    new Destination(m.eventId(), "Einsatzstelle " + m.eventId(), target.road().toId()), t, List.of(), false);
            if (sim.departDirect(v, trip, route, t)) {
                plannedRoutes.remove(v.id());
                v.setEmergencyStatus(EmergencyStatus.EN_ROUTE);
                m.log(t, v.label() + " rückt aus " + station.name() + " aus (Route " + String.join(" → ", route.roadIds()) + ")");
                sim.log(LogEntry.Category.EVENT, v.label() + " (" + v.type().label() + ") rückt zu " + m.eventId()
                        + " aus: " + String.join(" → ", route.roadIds()) + " – Blaulicht" + (v.hornActive() ? " und Martinshorn" : " (Horn aus)"));
            }
        }
    }

    /** Anfahrt prüfen: Sperrungen unterwegs (außer der Zielstraße) führen zu einer neuen Anfahrtsroute. */
    private void checkRoutes(long t) {
        if ((t % DispatchPolicy.RECHECK_INTERVAL_S) != 0 && events.revision() == lastRevision) {
            return;
        }
        for (Vehicle v : sim.vehicles()) {
            if (v.emergencyStatus() != EmergencyStatus.EN_ROUTE || v.state() != VehicleState.DRIVING) {
                continue;
            }
            List<String> roads = v.route().roadIds();
            int index = v.routeIndex();
            boolean blocked = false;
            for (int k = index + 1; k < roads.size() - 1 && !blocked; k++) {
                blocked = !events.roadUsable(network.road(roads.get(k)), v.type().accessClass());
            }
            if (!blocked || !(network.segment(v.segmentId()) instanceof Lane lane) || sim.holdsNextReservation(v)) {
                continue;
            }
            Mission m = missions.get(v.missionEventId());
            Target target = targetOf(v, m);
            if (target == null) {
                continue;
            }
            RouteResult r = sim.planner().planToRoad(network, lane.road().toId(), target.road().id(), sim.travelerProfile(v.type()));
            if (r instanceof RouteResult.Found f && sim.reachableFrom(lane, f.route().roadId(0), v)) {
                List<String> chosen = new ArrayList<>();
                chosen.add(lane.road().id());
                chosen.addAll(f.route().roadIds());
                v.replaceRoute(v.trip(), new Route(chosen, f.route().estimatedSeconds(), false));
                sim.log(LogEntry.Category.ROUTING, v.label() + ": neue Anfahrt wegen Sperrung: " + String.join(" → ", chosen));
            }
        }
    }

    // ===== Ankunft ==========================================================================

    /** Im Subschritt: Ankunft am Anfahrtspunkt (regulär oder behindert). */
    void afterSubStep(long tick, double dt) {
        for (Vehicle v : new ArrayList<>(sim.vehicles())) {
            if (v.emergencyStatus() != EmergencyStatus.EN_ROUTE || v.state() != VehicleState.DRIVING) {
                continue;
            }
            Mission m = missions.get(v.missionEventId());
            Target target = targetOf(v, m);
            if (target == null) {
                continue;
            }
            double d = distanceToTarget(v, target);
            if (v.speedMps() < Simulation.WAITING_SPEED_MPS && v.waitReason() != WaitReason.RED_LIGHT) {
                standstill.merge(v.id(), dt, Double::sum);
            } else {
                standstill.remove(v.id());
            }
            double stood = standstill.getOrDefault(v.id(), 0.0);
            boolean reached = d <= ARRIVAL_DISTANCE_M;
            boolean hindered = !reached && ((d <= HINDERED_ZONE_M && stood >= HINDERED_STANDSTILL_S - 1e-9)
                    || (d <= BLOCKED_ZONE_M && stood >= BLOCKED_STANDSTILL_S - 1e-9));
            if (reached || hindered) {
                arrive(v, m, target, tick + 1, hindered);
            }
        }
    }

    /** Entfernung entlang des Fahrwegs von der Front bis zum Anfahrtspunkt (∞, wenn nicht in Sicht). */
    double distanceToTarget(Vehicle v, Target target) {
        for (PathNavigator.Upcoming up : sim.navigator().upcoming(v, 800)) {
            if (up.segment() instanceof Lane l && l.road() == target.road()) {
                double pos = OccupancyIndex.mapPosition(target.positionM(), target.lane().lengthM(), l.lengthM());
                return up.startDistanceM() + pos;
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    private void arrive(Vehicle v, Mission m, Target target, long tick, boolean hindered) {
        ServiceRole role = roleOf(m, v.id());
        sim.forgetEntryState(v);
        sim.reservations().releaseAll(v.id());
        double used = sceneSlots.getOrDefault(m.eventId(), 0.0);
        m.arrive(role, tick, hindered);
        m.event().tasks().markPresent(role, tick);
        if (hindered && network.segment(v.segmentId()) instanceof Lane here) {
            // Behinderte Anfahrt: Das Fahrzeug bleibt am Halteort (rechter Rand), die Besatzung geht zu Fuß.
            scenePoses.put(v.id(), sidePose(here.road().lanes().get(0), here, v.frontPositionM(), v));
        } else {
            scenePoses.put(v.id(), scenePose(target, v, used));
            sceneSlots.put(m.eventId(), used + v.type().lengthM() + SCENE_SPACING_M);
        }
        v.parkAtScene(tick);
        standstill.remove(v.id());
        arrivals++;
        responseSum += tick - m.alarmTick();
        arrivalRecords.add(new de.verkehrssimulation.statistics.ServiceRecords.EmergencyArrival(m.eventId(), role.name(), v.id(),
                m.alarmTick(), tick, hindered));
        if (hindered) {
            hinderedArrivals++;
        }
        m.event().setStatus(m.describe(tick));
        sim.log(LogEntry.Category.EVENT, m.eventId() + ": " + role.label() + " " + v.label() + " am Anfahrtspunkt nach "
                + (tick - m.alarmTick()) + " s" + (hindered ? " – Anfahrt behindert, letzte Meter zu Fuß" : ""));
    }

    private static ServiceRole roleOf(Mission m, int vehicleId) {
        for (Mission.Assignment a : m.assignments().values()) {
            if (a.vehicleId() == vehicleId) {
                return a.role();
            }
        }
        throw new IllegalStateException("V" + vehicleId + " gehört nicht zu " + m.eventId());
    }

    /** Abstelllage an der Einsatzstelle: rechter Seitenraum der rechten Spur, hintereinander. */
    private de.verkehrssimulation.simulation.VehicleSnapshot.BodyPose scenePose(Target target, Vehicle v, double offsetM) {
        Lane right = target.road().lanes().get(0);
        double start = OccupancyIndex.mapPosition(target.positionM(), target.lane().lengthM(), right.lengthM());
        double rear = Math.min(Math.max(0.0, right.lengthM() - v.type().lengthM()), start + offsetM);
        double front = Math.min(right.lengthM(), rear + v.type().lengthM());
        double side = right.widthM() / 2.0 + EmergencyGeometry.shoulderM(target.road().roadClass()) / 2.0 + 0.4;
        Vec2 f = offset(right, front, side);
        Vec2 r = offset(right, rear, side);
        return new de.verkehrssimulation.simulation.VehicleSnapshot.BodyPose(f, r);
    }

    private static de.verkehrssimulation.simulation.VehicleSnapshot.BodyPose sidePose(Lane right, Lane own, double frontM, Vehicle v) {
        double front = OccupancyIndex.mapPosition(frontM, own.lengthM(), right.lengthM());
        double rear = Math.max(0.0, front - v.type().lengthM());
        double side = right.widthM() / 2.0 + EmergencyGeometry.shoulderM(right.road().roadClass()) / 2.0 + 0.4;
        return new de.verkehrssimulation.simulation.VehicleSnapshot.BodyPose(offset(right, front, side), offset(right, rear, side));
    }

    private static Vec2 offset(Lane lane, double s, double lateral) {
        de.verkehrssimulation.map.Pose p = lane.poseAt(Math.max(0.0, Math.min(lane.lengthM(), s)));
        return p.position().plus(p.direction().rightNormal().times(lateral));
    }

    // ===== Freigabe, Rückfahrt, Abschleppen =========================================

    /** Alle Aufgaben erledigt: Einsatz freigeben, Fahrzeuge zurückschicken, Abschleppgut aufladen. */
    void release(TrafficEvent e, List<Vehicle> towedVehicles, long tick) {
        Mission m = missions.remove(e.id());
        sceneSlots.remove(e.id());
        if (m == null) {
            return;
        }
        m.release(tick);
        history.add(m);
        while (history.size() > HISTORY) {
            history.remove(0);
        }
        Mission.Assignment tow = m.assignment(ServiceRole.TOW);
        if (tow != null && !towedVehicles.isEmpty()) {
            List<Integer> load = towLoads.computeIfAbsent(tow.vehicleId(), k -> new ArrayList<>());
            for (Vehicle v : towedVehicles) {
                load.add(v.id());
            }
            towEvents.put(tow.vehicleId(), e.id());
        }
        for (Mission.Assignment a : m.assignments().values()) {
            Vehicle v = sim.vehicleOrNull(a.vehicleId());
            if (v == null) {
                continue;
            }
            switch (v.emergencyStatus()) {
                case ASSIGNED -> {
                    v.setEmergencyStatus(EmergencyStatus.FREE);
                    vehicleTargets.remove(v.id());
                    plannedRoutes.remove(v.id());
                    freed = true;
                }
                case EN_ROUTE -> sendHome(v, tick);
                default -> {
                    // ON_SCENE: Rückfahrt beginnt mit dem nächsten Tick an der Einsatzstelle
                }
            }
        }
        m.log(tick, "Gebundene Fahrzeuge fahren zurück zur Wache");
    }

    /** Fahrzeuge an freigegebenen Stellen fahren los, sobald ihre Spur dort Platz hat. */
    private void returnFromScenes(long t) {
        OccupancyIndex occupancy = null;
        for (Vehicle v : sim.vehicles()) {
            if (v.state() != VehicleState.ON_SCENE || missions.containsKey(v.missionEventId())) {
                continue;
            }
            if (occupancy == null) {
                occupancy = sim.currentOccupancy();
            }
            Lane lane = network.lane(v.sceneLaneId());
            double front = Math.max(Math.min(v.type().lengthM(), lane.lengthM()), Math.min(lane.lengthM(), v.sceneFrontM()));
            double rear = front - v.type().lengthM();
            double s0 = sim.config().standstillGapM();
            boolean free = occupancy.barrierWithin(lane.id(), rear - s0, front + s0) == null;
            for (OccupancyIndex.Occupant o : occupancy.on(lane.id())) {
                if (o.rearM() < front + s0 && o.frontM() > rear - s0) {
                    free = false;
                    break;
                }
            }
            if (!free) {
                continue;
            }
            Place station = network.place(v.homePlaceId());
            scenePoses.remove(v.id());
            HomeRoute home = homeRoute(v, lane.road().id(), t);
            if (home != null) {
                v.leaveScene(home.trip(), home.route(), lane.id(), front, t);
                occupancy = null; // nächstes Fahrzeug sieht dieses bereits auf der Spur
                sim.log(LogEntry.Category.EVENT, v.label() + " verlässt die Einsatzstelle und fährt zurück nach " + station.name()
                        + (home.viaEdge() ? " (über " + home.trip().destination().name() + ")" : "")
                        + (towLoads.containsKey(v.id()) ? " – mit " + towLoads.get(v.id()).size() + " Fahrzeug(en) im Schlepp" : ""));
            } else {
                v.returnDirectly(station.id(), station.accessIntersectionId(), t);
                sim.log(LogEntry.Category.WARNING, v.label() + ": weder Rückweg zur Wache noch ein Wendepunkt erreichbar – direkt dorthin gesetzt");
                arrivedHome(v, station, t);
            }
        }
    }

    /**
     * Rückweg: zur Wache oder, wenn es von hier keinen legalen Weg gibt (Wenden auf der Strecke ist nicht
     * erlaubt), zum nächstgelegenen Stichstraßenende bzw. Kartenrand; dort wendet das Fahrzeug und fährt weiter.
     */
    private record HomeRoute(Trip trip, Route route, boolean viaEdge) {
    }

    private HomeRoute homeRoute(Vehicle v, String roadId, long t) {
        Place station = network.place(v.homePlaceId());
        String from = network.road(roadId).fromId();
        RouteResult r = sim.planner().planFromRoad(network, roadId, station.accessIntersectionId(), sim.travelerProfile(v.type()));
        if (r instanceof RouteResult.Found f) {
            return new HomeRoute(new Trip("rueckfahrt-V" + v.id() + "-" + t, "Rückfahrt zur Wache", from, Destination.of(station), t,
                    List.of(), false), f.route(), false);
        }
        HomeRoute best = null;
        for (String edge : edgeNodes()) {
            RouteResult e = sim.planner().planFromRoad(network, roadId, edge, sim.travelerProfile(v.type()));
            if (e instanceof RouteResult.Found f && (best == null || f.route().estimatedSeconds() < best.route().estimatedSeconds())) {
                best = new HomeRoute(new Trip("rueckfahrt-V" + v.id() + "-" + t, "Rückfahrt über den Kartenrand", from,
                        new Destination("rand-" + edge, "Wendepunkt " + edge, edge), t, List.of(), false), f.route(), true);
            }
        }
        return best;
    }

    /** Knoten mit nur einem Fahrbahn-Nachbarn (Kartenrand), sortiert nach ID; Rad- und Gehwege zählen nicht. */
    private List<String> edgeNodes() {
        List<String> list = new ArrayList<>();
        for (String id : new TreeMap<>(network.intersections()).keySet()) {
            Set<String> neighbours = new HashSet<>();
            network.outgoingRoads(id).stream().filter(r -> r.kind() == de.verkehrssimulation.map.EdgeKind.ROAD)
                    .forEach(r -> neighbours.add(r.toId()));
            network.incomingRoads(id).stream().filter(r -> r.kind() == de.verkehrssimulation.map.EdgeKind.ROAD)
                    .forEach(r -> neighbours.add(r.fromId()));
            if (neighbours.size() == 1) {
                list.add(id);
            }
        }
        return list;
    }

    private void sendHome(Vehicle v, long tick) {
        if (network.segment(v.segmentId()) instanceof Lane lane) {
            HomeRoute home = homeRoute(v, lane.road().id(), tick);
            if (home != null) {
                v.replaceRoute(home.trip(), home.route());
            }
        }
        v.setEmergencyStatus(EmergencyStatus.RETURNING);
    }

    /** Aus {@code Simulation.checkArrival}: Rückfahrt am Ende der Route angekommen? */
    boolean checkReturned(Vehicle v, long tick) {
        PathSegment segment = network.segment(v.segmentId());
        if (!(segment instanceof Lane lane) || !v.route().isLastIndex(v.routeIndex())
                || lane.lengthM() - v.frontPositionM() > Simulation.ARRIVAL_DISTANCE_M || v.speedMps() > Simulation.ARRIVAL_SPEED_MPS) {
            return false;
        }
        Place station = network.place(v.homePlaceId());
        sim.reservations().releaseAll(v.id());
        sim.forgetEntryState(v);
        String turn = v.trip().destination().id().startsWith("rand-") ? v.trip().destination().accessIntersectionId() : null;
        if (turn != null && !turn.equals(station.accessIntersectionId())) {
            RouteResult r = sim.planner().plan(network, turn, station.accessIntersectionId(), sim.travelerProfile(v.type()));
            if (r instanceof RouteResult.Found f) {
                // Wendet am Stichstraßenende bzw. Kartenrand und fährt von dort zur Wache.
                v.park(null, turn, tick + 1, tick + 1);
                plannedRoutes.put(v.id(), f.route());
                sim.log(LogEntry.Category.EVENT, v.label() + " wendet an " + turn + " und fährt zurück nach " + station.name());
                return true;
            }
        }
        v.park(station.id(), station.accessIntersectionId(), tick + 1, tick + 1);
        arrivedHome(v, station, tick + 1);
        return true;
    }

    /** Fahrzeuge auf der Rückfahrt, die gewendet haben, fahren weiter, sobald die Einfahrt frei ist. */
    private void departReturning(long t) {
        for (Vehicle v : sim.vehicles()) {
            if (v.emergencyStatus() != EmergencyStatus.RETURNING || v.state() != VehicleState.PARKED
                    || !plannedRoutes.containsKey(v.id())) {
                continue;
            }
            Place station = network.place(v.homePlaceId());
            Route route = plannedRoutes.get(v.id());
            Trip trip = new Trip("rueckfahrt-V" + v.id() + "-" + t, "Rückfahrt zur Wache", v.locationIntersectionId(),
                    Destination.of(station), t, List.of(), false);
            if (sim.departDirect(v, trip, route, t)) {
                plannedRoutes.remove(v.id());
            }
        }
    }

    private void arrivedHome(Vehicle v, Place station, long tick) {
        v.setEmergencyStatus(EmergencyStatus.FREE);
        vehicleTargets.remove(v.id());
        freed = true;
        sim.log(LogEntry.Category.EVENT, v.label() + " (" + v.type().label() + ") wieder einsatzbereit an " + station.name());
        List<Integer> load = towLoads.remove(v.id());
        String eventId = towEvents.remove(v.id());
        if (load != null) {
            for (int id : load) {
                Vehicle towed = sim.vehicleOrNull(id);
                if (towed != null && towed.state() == VehicleState.TOWED) {
                    sim.completeTransfer(towed, station, tick);
                    transfers++;
                    sim.log(LogEntry.Category.EVENT, "Überführung " + towed.label() + " nach " + station.name()
                            + " abgeschlossen – Räumauftrag " + eventId + " erledigt");
                }
            }
        }
    }

    // ===== Ampelpriorität ======================================================================

    private void updatePriorityRequests(long t) {
        Map<String, List<SignalPlant.PriorityInput>> inputs = new TreeMap<>();
        for (Vehicle v : sim.vehicles()) {
            if (v.emergencyStatus() != EmergencyStatus.EN_ROUTE || !v.signalActive() || v.state() != VehicleState.DRIVING
                    || !(network.segment(v.segmentId()) instanceof Lane lane)) {
                continue;
            }
            String node = lane.road().toId();
            if (!sim.plants().containsKey(node) || !(sim.navigator().next(v) instanceof Movement m)) {
                continue;
            }
            double toLine = lane.lengthM() - v.frontPositionM();
            if (!detectedBySensors(node, lane.id(), toLine)) {
                continue;
            }
            Mission mission = missions.get(v.missionEventId());
            int rank = mission == null ? 0 : mission.severityRank();
            inputs.computeIfAbsent(node, k -> new ArrayList<>()).add(new SignalPlant.PriorityInput(v.id(), m.id(), rank,
                    v.label() + " (" + v.type().label() + (mission == null ? "" : ", " + mission.eventId()) + ")"));
        }
        for (SignalPlant plant : sim.plants().values()) {
            plant.setPriorityRequests(inputs.getOrDefault(plant.intersectionId(), List.of()), t);
        }
    }

    /** Erfassung an der Zufahrt durch einen funktionsfähigen Sensor dieser Spur (Radar/Kamera bzw. Schleife). */
    private boolean detectedBySensors(String node, String laneId, double toLine) {
        SensorNetwork sensors = sim.sensors();
        for (Sensor s : sensors.sensorsAt(node)) {
            if (!s.laneId().equals(laneId) || sensors.isFailed(s.id())) {
                continue;
            }
            if (s.type() == SensorType.LOOP ? toLine <= SensorNetwork.LOOP_FAR_EDGE_M : toLine <= s.type().rangeM(sim.sensorFogActive())) {
                return true;
            }
        }
        return false;
    }

    // ===== Platzmachen ==========================================================================

    /** Zu Tickbeginn: Wer erkennt welches Einsatzfahrzeug auf seinem Fahrweg und macht Platz? */
    private void planYielding(long t) {
        List<Vehicle> active = activeEmergencies();
        Map<Integer, YieldOrder> wanted = new HashMap<>();
        if (!active.isEmpty()) {
            OccupancyIndex occupancy = sim.currentOccupancy();
            double hearing = sim.config().hearingRangeM();
            double visibility = sim.currentWeather().visibilityM();
            for (Vehicle e : active) {
                Set<String> roadsSeen = new HashSet<>();
                for (PathNavigator.Upcoming up : sim.navigator().upcoming(e, Math.max(hearing, visibility) + 10.0)) {
                    if (!(up.segment() instanceof Lane path) || !roadsSeen.add(path.road().id())) {
                        continue;
                    }
                    for (Lane l : path.road().lanes()) {
                        for (OccupancyIndex.Occupant o : occupancy.on(l.id())) {
                            Vehicle v = o.vehicle();
                            if (v == e || !o.frontOnThisSegment() || o.laneChangeGhost() || v.state() != VehicleState.DRIVING
                                    || v.signalActive() || v.type() == VehicleType.TRAM || v.laneChange() != null
                                    || v.frontPositionM() < v.type().lengthM() + CLEAR_OF_JUNCTION_M
                                    || (!v.isYielding() && committedToJunction(v, l))) {
                                continue;
                            }
                            double rear = OccupancyIndex.mapPosition(o.rearM(), l.lengthM(), path.lengthM());
                            double d = up.startDistanceM() + rear;
                            if (d <= 0.0) {
                                continue;
                            }
                            Perception p = perceive(d, e.hornActive(), hearing, visibility);
                            if (p == Perception.NONE) {
                                continue;
                            }
                            YieldOrder old = wanted.get(v.id());
                            if (old == null || d < old.distance()) {
                                wanted.put(v.id(), order(e, v, l, p, d));
                            }
                        }
                    }
                }
            }
        }
        Map<Integer, List<String>> started = new TreeMap<>();
        Map<Integer, String> how = new HashMap<>();
        for (Vehicle v : sim.vehicles()) {
            if (v.state() != VehicleState.DRIVING || v.signalActive()) {
                continue;
            }
            YieldOrder order = wanted.get(v.id());
            if (order != null) {
                if (!v.isYielding()) {
                    yieldStarts++;
                    sim.measurements().addYieldStart(new de.verkehrssimulation.statistics.MeasurementLog.YieldStart(t, v.id(),
                            order.emergency().id(), order.note()));
                    sim.releasePendingEntry(v);
                    started.computeIfAbsent(order.emergency().id(), k -> new ArrayList<>()).add(v.label());
                    how.putIfAbsent(order.emergency().id(), order.note().substring(order.note().indexOf('(') + 1,
                            order.note().length() - 1));
                }
                v.yieldTo(order.emergency().id(), order.room() ? order.target() : 0.0, order.note());
            } else if (v.isYielding() && !emergencyAlongside(v)) {
                v.endYield();
            }
        }
        started.forEach((id, labels) -> sim.log(LogEntry.Category.TRAFFIC, String.join(", ", labels)
                + (labels.size() == 1 ? " macht" : " machen") + " Platz für V" + id + " (" + how.get(id) + ")"));
    }

    /** Mit Freigabe so nah an der Haltelinie, dass ein komfortabler Halt davor nicht mehr möglich ist. */
    private boolean committedToJunction(Vehicle v, Lane lane) {
        if (!sim.holdsNextReservation(v)) {
            return false;
        }
        double stop = v.speedMps() * v.speedMps() / (2.0 * sim.effectiveServiceBrake(v)) + 2.0;
        return lane.lengthM() - v.frontPositionM() < stop;
    }

    private YieldOrder order(Vehicle e, Vehicle v, Lane lane, Perception p, double d) {
        double target = EmergencyGeometry.yieldTarget(lane, v);
        boolean room = lane.road().lanes().size() >= 2
                || EmergencyGeometry.singleLaneRoom(lane, v, target, e.type().widthM());
        String how = lane.road().lanes().size() >= 2 ? (lane.index() == lane.road().lanes().size() - 1
                ? "Rettungsgasse, rückt nach links" : "Rettungsgasse, rückt nach rechts") : "am rechten Rand";
        String note = room ? "macht Platz für " + e.label() + " (" + how + "; erkannt über " + p.label()
                + Units.format(", %.0f m)", d)
                : "kein Platz zum Ausweichen für " + e.label() + " – fährt zur nächsten Ausweichstelle (erkannt über "
                + p.label() + Units.format(", %.0f m)", d);
        return new YieldOrder(e, target, room, note, d);
    }

    private List<Vehicle> activeEmergencies() {
        List<Vehicle> list = new ArrayList<>();
        for (Vehicle v : sim.vehicles()) {
            if (v.state() == VehicleState.DRIVING && v.signalActive()) {
                list.add(v);
            }
        }
        list.sort(Comparator.comparingInt(Vehicle::id));
        return list;
    }

    /** Ein Einsatzfahrzeug fährt gerade neben dem Fahrzeug (Rückkehr in die Spurmitte noch nicht frei). */
    private boolean emergencyAlongside(Vehicle v) {
        if (!(network.segment(v.segmentId()) instanceof Lane lane)) {
            return false;
        }
        for (Vehicle e : activeEmergencies()) {
            if (!(network.segment(e.segmentId()) instanceof Lane el) || el.road() != lane.road()) {
                continue;
            }
            double ef = OccupancyIndex.mapPosition(e.frontPositionM(), el.lengthM(), lane.lengthM());
            double er = ef - e.type().lengthM();
            if (er < v.frontPositionM() + 5.0 && ef > v.frontPositionM() - v.type().lengthM() - 5.0) {
                return true;
            }
        }
        return false;
    }

    /** Im Subschritt: Querlagen fortschreiben (Ausweichen, Gasse, Rückkehr in die Spurmitte). */
    void stepLateral(List<Vehicle> moving, OccupancyIndex occupancy, double dt) {
        for (Vehicle v : moving) {
            PathSegment seg = network.segment(v.segmentId());
            if (v.signalActive()) {
                if (seg instanceof Lane lane && v.laneChange() == null) {
                    v.setLateralTarget(EmergencyPassing.laneTarget(v, lane, occupancy));
                    double from = v.lateralOffsetM();
                    double delta = v.lateralTargetM() - from;
                    double to = Math.abs(delta) <= PASS_RATE_MPS * dt ? v.lateralTargetM() : from + Math.signum(delta) * PASS_RATE_MPS * dt;
                    if (EmergencyPassing.shiftAllowed(v, lane, from, to, occupancy)) {
                        v.stepLateral(dt, PASS_RATE_MPS);
                    }
                } else {
                    v.setLateralTarget(0.0);
                    v.stepLateral(dt, PASS_RATE_MPS);
                }
                continue;
            }
            if (!v.isYielding() && v.lateralTargetM() != 0.0) {
                v.setLateralTarget(0.0);
            }
            if (v.lateralOffsetM() != v.lateralTargetM()) {
                v.stepLateral(dt, YIELD_RATE_MPS);
            }
        }
    }

    // ===== Vorrang an Knoten =================================================================

    /**
     * Ein Fahrzeug darf nicht in eine Fahrbeziehung einfahren, die die Fahrbeziehung eines erkannten
     * herannahenden Einsatzfahrzeugs kreuzt oder in dieselbe Zielspur führt.
     */
    Optional<TrafficRules.EntryDecision> junctionBlock(Vehicle v, Movement movement) {
        if (v.signalActive()) {
            return Optional.empty();
        }
        double hearing = sim.config().hearingRangeM();
        double visibility = sim.currentWeather().visibilityM();
        for (Vehicle e : activeEmergencies()) {
            for (PathNavigator.Upcoming up : sim.navigator().upcoming(e, JUNCTION_YIELD_DISTANCE_M)) {
                if (!(up.segment() instanceof Movement em) || !em.intersectionId().equals(movement.intersectionId())) {
                    continue;
                }
                boolean conflict = em.id().equals(movement.id()) ? false
                        : network.conflictsOf(movement.id()).contains(em.id()) || em.toLane() == movement.toLane();
                double d = Math.max(0.0, up.startDistanceM());
                Perception p = perceive(d, e.hornActive(), hearing, visibility);
                if (conflict && p != Perception.NONE) {
                    return Optional.of(TrafficRules.EntryDecision.yieldTo(e.id(), "Einsatzfahrzeug " + e.label() + " nähert sich "
                            + movement.intersectionId() + Units.format(" (%s, %.0f m) – wartet", p.label(), d)));
                }
                break;
            }
        }
        return Optional.empty();
    }

    // ===== Lesezugriffe ==========================================================================

    de.verkehrssimulation.simulation.VehicleSnapshot.BodyPose scenePose(int vehicleId) {
        return scenePoses.get(vehicleId);
    }

    /** Nach einer Kartenänderung (S13). */
    void rebind(RoadNetwork newNetwork) {
        this.network = newNetwork;
        dispatchPending = true;
    }

    /** Zum aktuellen Zeitpunkt offene Einsatzarten: „Ereignis: Einsatzart – Grund“ (S15). */
    List<String> openRoles() {
        List<String> out = new ArrayList<>();
        for (Mission m : missions.values()) {
            for (ServiceRole role : m.unassignedRoles()) {
                String reason = m.openReasons().get(role);
                out.add(m.eventId() + ": " + role.label() + (reason == null ? " – wartet auf Zuteilung" : " – " + reason));
            }
        }
        return out;
    }

    List<Mission> missionsOnLanes(java.util.Set<String> laneIds) {
        List<Mission> list = new ArrayList<>();
        for (Mission m : missions.values()) {
            if (!m.released() && m.event().restrictions().stream().anyMatch(r -> laneIds.contains(r.laneId()))) {
                list.add(m);
            }
        }
        return list;
    }

    /** Fahrzeuge im Schlepp eines Abschleppers. */
    List<Integer> towLoadOf(int vehicleId) {
        return List.copyOf(towLoads.getOrDefault(vehicleId, List.of()));
    }

    /** Folgen für Einsätze, wenn ein Fahrzeug mit der Geometrie entfernt wird (Vorschau-Text). */
    List<String> removalEffects(Vehicle v) {
        List<String> out = new ArrayList<>();
        for (Mission m : missions.values()) {
            for (Mission.Assignment a : m.assignments().values()) {
                if (a.vehicleId() == v.id() && !a.arrived() && !m.released()) {
                    out.add("Einsatz " + m.eventId() + ": " + a.role().label() + " " + v.label()
                            + " entfällt – Aufgaben warten, neue Zuteilung wird versucht");
                }
            }
        }
        if (towLoads.containsKey(v.id())) {
            out.add(v.label() + " schleppt " + towLoads.get(v.id()).stream().map(i -> "V" + i).toList() + " – werden mit entfernt");
        }
        return out;
    }

    /**
     * Ein gebundenes Fahrzeug wird mit gelöschter Geometrie entfernt (S13, Abschnitt 8.2.1): Der Einsatz bleibt
     * erhalten, die Einsatzart wird wieder offen und neu zugeteilt. Liefert abgeschleppte Fahrzeuge, die mit
     * entfernt werden müssen.
     */
    List<Integer> vehicleRemoved(Vehicle v, long tick) {
        for (Mission m : missions.values()) {
            for (Mission.Assignment a : new ArrayList<>(m.assignments().values())) {
                if (a.vehicleId() == v.id() && !a.arrived() && !m.released()) {
                    m.unassign(a.role(), tick, v.label() + " mit der Straße entfernt (Kartenänderung)");
                    dispatchPending = true;
                    sim.log(LogEntry.Category.EVENT, "Einsatz " + m.eventId() + ": " + a.role().label() + " " + v.label()
                            + " entfernt – Einsatzart wieder offen");
                }
            }
        }
        plannedRoutes.remove(v.id());
        vehicleTargets.remove(v.id());
        standstill.remove(v.id());
        scenePoses.remove(v.id());
        towEvents.remove(v.id());
        List<Integer> load = towLoads.remove(v.id());
        return load == null ? List.of() : load;
    }

    List<Mission> activeMissions() {
        return List.copyOf(missions.values());
    }

    List<Mission> recentMissions() {
        return List.copyOf(history);
    }

    Mission mission(String eventId) {
        Mission m = missions.get(eventId);
        if (m != null) {
            return m;
        }
        for (Mission h : history) {
            if (h.eventId().equals(eventId)) {
                return h;
            }
        }
        return null;
    }

    /** Zeilen für Ereignisliste und Detailansicht: Stand je Einsatzart und die letzten Chronikeinträge. */
    List<String> missionLines(String eventId, long now) {
        Mission m = mission(eventId);
        if (m == null) {
            return List.of();
        }
        List<String> lines = new ArrayList<>(m.statusLines(now));
        List<Mission.Entry> timeline = m.timeline();
        // Alarmierung immer, danach die letzten Einträge der Chronik.
        int from = Math.max(1, timeline.size() - 9);
        if (!timeline.isEmpty()) {
            lines.add("t = " + timeline.get(0).tick() + " s: " + timeline.get(0).text());
        }
        if (from > 1) {
            lines.add("t = …: " + (from - 1) + " weitere Einträge");
        }
        for (Mission.Entry entry : timeline.subList(Math.min(from, timeline.size()), timeline.size())) {
            lines.add("t = " + entry.tick() + " s: " + entry.text());
        }
        return List.copyOf(lines);
    }

    int openRequests() {
        int open = 0;
        for (Mission m : missions.values()) {
            open += m.unassignedRoles().size();
        }
        return open;
    }

    /** Einzelwerte aller Ankünfte am Anfahrtspunkt (S15). */
    List<de.verkehrssimulation.statistics.ServiceRecords.EmergencyArrival> arrivalRecords() {
        return java.util.Collections.unmodifiableList(arrivalRecords);
    }

    long arrivals() {
        return arrivals;
    }

    double averageResponseS() {
        return arrivals == 0 ? Double.NaN : responseSum / arrivals;
    }

    long hinderedArrivals() {
        return hinderedArrivals;
    }

    long yieldStarts() {
        return yieldStarts;
    }

    long transfers() {
        return transfers;
    }

    /** Text zu einem Einsatzfahrzeug für die Detailansicht oder {@code null}. */
    String emergencyText(Vehicle v, long now) {
        if (v.emergencyStatus() == null) {
            return v.isYielding() ? v.yieldNote() : null;
        }
        String text = v.emergencyStatus().label();
        if (v.missionEventId() != null) {
            text += " – Einsatz " + v.missionEventId();
            Mission m = mission(v.missionEventId());
            if (m != null && v.emergencyStatus() == EmergencyStatus.EN_ROUTE) {
                Target t = targetOf(v, m);
                if (t != null && v.state() == VehicleState.DRIVING) {
                    double d = distanceToTarget(v, t);
                    if (Double.isFinite(d)) {
                        text += Units.format(", noch %.0f m bis zum Anfahrtspunkt", Math.max(0.0, d));
                    }
                }
            }
        }
        if (v.signalActive()) {
            text += v.hornActive() ? " · Blaulicht und Martinshorn" : " · Blaulicht (Horn aus)";
        }
        if (towLoads.containsKey(v.id())) {
            text += " · schleppt " + towLoads.get(v.id()).stream().map(i -> "V" + i).toList();
        }
        return text;
    }
}
