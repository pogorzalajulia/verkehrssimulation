package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.traffic.IntersectionReservations;
import de.verkehrssimulation.traffic.LaneChangeArbiter;
import de.verkehrssimulation.vehicle.CarFollowingModel;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Spurwechsel nach Abschnitt 4.4 und Interviewpunkt A5 (Überholen).
 *
 * <p><b>Anlässe.</b> Ein <i>notwendiger</i> Wechsel entsteht, wenn die aktuelle Spur keine
 * Fahrbeziehung zur nächsten Straße der Route hat (Abbiegezwang, z. B. nach einer Umleitung). Ein
 * <i>freiwilliger</i> Wechsel folgt einer MOBIL-ähnlichen Abwägung: Nach links nur bei einem
 * Beschleunigungsvorteil von mehr als 0,4 m/s² (Überholen), nach rechts schon, wenn es dort höchstens
 * 0,3 m/s² schlechter ist (Rechtsfahrgebot). Der Nachteil des neuen Hintermanns geht mit dem
 * Höflichkeitsfaktor 0,3 ein. Freiwillige Wechsel nur ab 3 m/s, mindestens 60 m vor der Haltelinie,
 * ohne Kreuzungsfreigabe und 6 s nach dem letzten Wechsel; die Zielspur muss ebenfalls zur nächsten
 * Straße führen.</p>
 *
 * <p><b>Sicherheit.</b> Geprüft werden Richtung (Nachbarspur derselben gerichteten Straße),
 * Typzulassung, ein vollständiger Verlauf vor der Haltelinie sowie die aktuellen und nach 2 s
 * vorhergesagten Lücken zu Vorder- und Hintermann der Zielspur. Weder das Fahrzeug selbst noch der
 * neue Hintermann dürfen stärker als 2 m/s² (notwendig: Betriebsbremsung des Hintermanns) bremsen
 * müssen. Gleichzeitige Absichten entscheidet der {@link LaneChangeArbiter}.</p>
 *
 * <p><b>Sperrflächen (S10).</b> Liegt auf der eigenen Spur vor dem Fahrzeug eine Sperrfläche und ist
 * eine Nachbarspur dort offen, wird der Wechsel notwendig (Vorbeifahren an Baustelle, Panne oder
 * Unfall). Eine Zielspur darf neben dem Fahrzeug nicht gesperrt sein und muss bis zum Abschluss des
 * Wechsels frei bleiben; freiwillig wird nie auf eine Spur gewechselt, die vor der Haltelinie gesperrt ist.</p>
 */
final class LaneChangeController {

    static final double DURATION_S = 2.0;
    static final double COOLDOWN_S = 6.0;
    static final double MIN_DISCRETIONARY_DISTANCE_M = 60.0;
    static final double MIN_DISCRETIONARY_SPEED_MPS = 3.0;
    static final double GAIN_THRESHOLD_MPS2 = 0.4;
    static final double KEEP_RIGHT_BIAS_MPS2 = 0.3;
    static final double POLITENESS = 0.3;
    static final double SAFE_DECELERATION_MPS2 = 2.0;
    /** Ab dieser Entfernung zu einer Sperrfläche wird der Wechsel daran vorbei notwendig (m). */
    static final double BARRIER_LOOKAHEAD_M = 150.0;

    /** Kein Spurwechsel neben einem Einsatzfahrzeug bzw. einer Rettungsgasse in diesem Abstand (m). */
    static final double EMERGENCY_CLEARANCE_M = 30.0;

    record Proposal(Vehicle vehicle, Lane source, Lane target, double frontM, boolean mandatory, String purpose) {
    }

    /** Ergebnis eines Subschritts: begonnene Wechsel, Wartegründe und Schiedsrichter-Konflikte. */
    record Outcome(List<Proposal> started, Map<Integer, String> notes, List<LaneChangeArbiter.Decision> conflicts) {
    }

    /** Ergebnis der Lückenprüfung. */
    record Check(boolean ok, String reason, double frontM, double rearM, double ownAcceleration,
                 double followerBefore, double followerAfter) {
        static Check fail(String reason) {
            return new Check(false, reason, 0, 0, 0, 0, 0);
        }
    }

    private RoadNetwork network;
    private PathNavigator navigator;
    private final DrivingController driver;
    private final CarFollowingModel model;
    private final SimulationConfig config;
    private final LaneChangeArbiter arbiter;

    LaneChangeController(RoadNetwork network, PathNavigator navigator, DrivingController driver, CarFollowingModel model,
                         SimulationConfig config) {
        this.network = network;
        this.navigator = navigator;
        this.driver = driver;
        this.model = model;
        this.config = config;
        this.arbiter = new LaneChangeArbiter(config.standstillGapM(), DURATION_S);
    }

    static boolean canChangeLanes(VehicleType type) {
        return type != VehicleType.TRAM && type != VehicleType.BICYCLE;
    }

    Outcome decide(List<Vehicle> moving, OccupancyIndex before, IntersectionReservations reservations, long subStep) {
        List<LaneChangeArbiter.Request> requests = new ArrayList<>();
        Map<Integer, Proposal> proposals = new HashMap<>();
        Map<Integer, String> notes = new TreeMap<>();
        for (Vehicle v : moving) {
            if (v.laneChange() != null || !canChangeLanes(v.type())
                    || !(network.segment(v.segmentId()) instanceof Lane lane) || lane.road().lanes().size() < 2
                    || !v.trail().isEmpty() || v.frontPositionM() < v.type().lengthM()) {
                continue;
            }
            if (v.isYielding() || v.lateralTargetM() != 0.0 || Math.abs(v.lateralOffsetM()) > EmergencyPassing.SETTLED_M) {
                continue; // macht Platz bzw. ist seitlich versetzt: kein Spurwechsel
            }
            boolean last = v.route().isLastIndex(v.routeIndex());
            String nextRoad = last ? null : v.route().roadId(v.routeIndex() + 1);
            boolean leadsOn = last || navigator.chooseMovement(lane, nextRoad, v.type().accessClass()) != null;
            if (v.signalActive() && leadsOn) {
                continue; // Einsatzfahrt: nur notwendige Spurwechsel, an der Einsatzstelle keine Umfahrung
            }
            de.verkehrssimulation.events.LaneRestriction barrier = v.signalActive() ? null
                    : before.firstBarrierAhead(lane.id(), v.frontPositionM());
            boolean barrierAhead = barrier != null && barrier.fromM() - v.frontPositionM() <= BARRIER_LOOKAHEAD_M;
            Proposal proposal;
            if (barrierAhead) {
                proposal = aroundBarrier(v, lane, nextRoad, barrier, before, subStep, notes);
            } else if (!leadsOn) {
                proposal = mandatory(v, lane, nextRoad, before, subStep, notes);
            } else {
                v.setLaneChangeRequestOrder(-1);
                proposal = discretionary(v, lane, nextRoad, before, reservations);
            }
            if (proposal != null) {
                proposals.put(v.id(), proposal);
                long order = proposal.mandatory() ? v.laneChangeRequestOrder() : subStep;
                requests.add(new LaneChangeArbiter.Request(v.id(), lane.id(), proposal.target().id(),
                        proposal.frontM() - v.type().lengthM(), proposal.frontM(), v.speedMps(), proposal.mandatory(), order));
            }
        }
        List<Proposal> started = new ArrayList<>();
        List<LaneChangeArbiter.Decision> conflicts = new ArrayList<>();
        for (LaneChangeArbiter.Decision d : arbiter.arbitrate(requests)) {
            if (d.granted()) {
                started.add(proposals.get(d.request().vehicleId()));
            } else {
                notes.put(d.request().vehicleId(), d.detail());
                conflicts.add(d);
            }
        }
        started.sort((a, b) -> Integer.compare(a.vehicle().id(), b.vehicle().id()));
        return new Outcome(started, notes, conflicts);
    }

    /** Nach einer Kartenänderung (S13): neues Netz und neuer Wegweiser. */
    void rebind(RoadNetwork newNetwork, PathNavigator newNavigator) {
        this.network = newNetwork;
        this.navigator = newNavigator;
    }

    /**
     * Notwendiger Wechsel an einer Sperrfläche vorbei: Nachbarspur, die an der Sperrstelle offen ist;
     * bevorzugt eine, die weiter zur nächsten Straße führt, sonst die rechte.
     */
    private Proposal aroundBarrier(Vehicle v, Lane lane, String nextRoad,
                                   de.verkehrssimulation.events.LaneRestriction barrier, OccupancyIndex before,
                                   long subStep, Map<Integer, String> notes) {
        Lane best = null;
        boolean bestLeads = false;
        for (Lane candidate : lane.road().lanes()) {
            if (Math.abs(candidate.index() - lane.index()) != 1 || !candidate.allows(v.type().accessClass())) {
                continue;
            }
            double from = OccupancyIndex.mapPosition(barrier.fromM(), lane.lengthM(), candidate.lengthM());
            double to = OccupancyIndex.mapPosition(barrier.toM(), lane.lengthM(), candidate.lengthM());
            if (before.barrierWithin(candidate.id(), from, to) != null) {
                continue;
            }
            boolean leads = nextRoad == null || navigator.chooseMovement(candidate, nextRoad, v.type().accessClass()) != null;
            if (best == null || (leads && !bestLeads)) {
                best = candidate;
                bestLeads = leads;
            }
        }
        if (best == null) {
            notes.put(v.id(), "Spur " + lane.id() + " gesperrt, keine offene Nachbarspur – wartet vor der Sperrfläche");
            return null;
        }
        if (v.laneChangeRequestOrder() < 0) {
            v.setLaneChangeRequestOrder(subStep);
        }
        Check c = check(v, lane, best, before, true);
        if (!c.ok()) {
            notes.put(v.id(), "Sperrfläche voraus, wartet auf Lücke auf " + best.id() + ": " + c.reason());
            return null;
        }
        return new Proposal(v, lane, best, c.frontM(), true, "an Sperrfläche " + barrier.eventId() + " vorbei");
    }

    private Proposal mandatory(Vehicle v, Lane lane, String nextRoad, OccupancyIndex before, long subStep,
                               Map<Integer, String> notes) {
        Lane target = stepTowardsUsableLane(lane, nextRoad, v, before);
        if (target == null) {
            notes.put(v.id(), "keine Spur von " + lane.road().id() + " führt nach " + nextRoad);
            return null;
        }
        if (v.laneChangeRequestOrder() < 0) {
            v.setLaneChangeRequestOrder(subStep);
        }
        Check c = check(v, lane, target, before, true);
        if (!c.ok()) {
            notes.put(v.id(), "wartet auf Lücke auf " + target.id() + ": " + c.reason());
            return null;
        }
        return new Proposal(v, lane, target, c.frontM(), true, "Spur zur nächsten Straße " + nextRoad);
    }

    private Proposal discretionary(Vehicle v, Lane lane, String nextRoad, OccupancyIndex before,
                                   IntersectionReservations reservations) {
        if (v.laneChangeCooldownS() > 0.0 || v.speedMps() < MIN_DISCRETIONARY_SPEED_MPS
                || lane.lengthM() - v.frontPositionM() < MIN_DISCRETIONARY_DISTANCE_M) {
            return null;
        }
        PathSegment next = navigator.next(v);
        if (next instanceof Movement m && reservations.holds(v.id(), m.id())) {
            return null;
        }
        double ownCurrent = currentAcceleration(v, lane, before);
        Proposal best = null;
        double bestGain = Double.NEGATIVE_INFINITY;
        for (Lane target : lane.road().lanes()) {
            if (Math.abs(target.index() - lane.index()) != 1 || !target.allows(v.type().accessClass())) {
                continue;
            }
            if (nextRoad != null && navigator.chooseMovement(target, nextRoad, v.type().accessClass()) == null) {
                continue; // Abbiegezwang: die Zielspur muss ebenfalls weiterführen
            }
            double mapped = OccupancyIndex.mapPosition(v.frontPositionM(), lane.lengthM(), target.lengthM());
            if (before.barrierWithin(target.id(), mapped - v.type().lengthM(), target.lengthM()) != null) {
                continue; // nie freiwillig auf eine vor der Haltelinie gesperrte Spur
            }
            Check c = check(v, lane, target, before, false);
            if (!c.ok()) {
                continue;
            }
            double disadvantage = Math.max(0.0, c.followerBefore() - c.followerAfter());
            double gain = c.ownAcceleration() - ownCurrent - POLITENESS * disadvantage;
            boolean towardsRight = target.index() < lane.index();
            double threshold = towardsRight ? -KEEP_RIGHT_BIAS_MPS2 : GAIN_THRESHOLD_MPS2;
            if (gain > threshold && (gain > bestGain || (gain == bestGain && towardsRight))) {
                bestGain = gain;
                best = new Proposal(v, lane, target, c.frontM(), false, towardsRight ? "Rechtsfahrgebot" : "Überholen");
            }
        }
        return best;
    }

    /**
     * Nachbarspur in Richtung der nächstgelegenen Spur mit Fahrbeziehung zur nächsten Straße, die vom
     * Fahrzeug bis zur Haltelinie nicht gesperrt ist.
     */
    private Lane stepTowardsUsableLane(Lane lane, String nextRoad, Vehicle v, OccupancyIndex before) {
        Road road = lane.road();
        Lane nearest = null;
        for (Lane candidate : road.lanes()) {
            double mapped = OccupancyIndex.mapPosition(v.frontPositionM(), lane.lengthM(), candidate.lengthM());
            if (candidate.allows(v.type().accessClass())
                    && navigator.chooseMovement(candidate, nextRoad, v.type().accessClass()) != null
                    && before.barrierWithin(candidate.id(), mapped - v.type().lengthM(), candidate.lengthM()) == null
                    && (nearest == null || Math.abs(candidate.index() - lane.index()) < Math.abs(nearest.index() - lane.index()))) {
                nearest = candidate;
            }
        }
        if (nearest == null) {
            return null;
        }
        int step = Integer.signum(nearest.index() - lane.index());
        for (Lane candidate : road.lanes()) {
            if (candidate.index() == lane.index() + step) {
                return candidate;
            }
        }
        return null;
    }

    private double currentAcceleration(Vehicle v, Lane lane, OccupancyIndex before) {
        OccupancyIndex.Occupant leader = before.firstAhead(lane.id(), v.frontPositionM(), v);
        double gap = leader == null ? Double.POSITIVE_INFINITY : leader.rearM() - v.frontPositionM();
        double leaderSpeed = leader == null ? 0.0 : leader.vehicle().speedMps();
        return idm(v, driver.segmentSpeedCap(lane, v), gap, leaderSpeed);
    }

    /**
     * Lückenprüfung auf der Zielspur aus dem Vorzustand: Nachbarschaft frei, Wechsel vor der
     * Haltelinie abschließbar, vordere und hintere Lücke jetzt und nach 2 s ausreichend.
     */
    Check check(Vehicle v, Lane source, Lane target, OccupancyIndex before, boolean mandatory) {
        if (!target.allows(v.type().accessClass())) {
            return Check.fail("Spur für " + v.type().label() + " nicht zugelassen");
        }
        double front = OccupancyIndex.mapPosition(v.frontPositionM(), source.lengthM(), target.lengthM());
        double rear = front - v.type().lengthM();
        double speed = v.speedMps();
        if (rear < 0.0) {
            return Check.fail("Heck noch nicht auf der Straße");
        }
        if (front + speed * DURATION_S > target.lengthM()) {
            return Check.fail("Wechsel wäre vor der Haltelinie nicht abgeschlossen");
        }
        double s0 = config.standstillGapM();
        if (before.barrierWithin(target.id(), rear - s0, front + s0) != null) {
            return Check.fail("Zielspur hier gesperrt");
        }
        if (!v.signalActive()) {
            for (EmergencyPassing.Neighbor n : EmergencyPassing.neighbors(target, before, v)) {
                if ((n.vehicle().signalActive() || n.vehicle().isYielding())
                        && n.frontM() > rear - EMERGENCY_CLEARANCE_M && n.rearM() < front + EMERGENCY_CLEARANCE_M) {
                    return Check.fail(n.vehicle().signalActive() ? "Einsatzfahrzeug mit Sondersignal daneben"
                            : "Rettungsgasse daneben");
                }
            }
        }
        de.verkehrssimulation.events.LaneRestriction targetBarrier = before.firstBarrierAhead(target.id(), front);
        if (targetBarrier != null && targetBarrier.fromM() - front < Math.max(2.0 * s0, speed * DURATION_S + s0)) {
            return Check.fail("Sperrfläche auf der Zielspur direkt voraus");
        }
        OccupancyIndex.Occupant leader = null;
        OccupancyIndex.Occupant follower = null;
        for (OccupancyIndex.Occupant o : before.on(target.id())) {
            if (o.vehicle() == v) {
                continue;
            }
            if (o.rearM() < front + s0 && o.frontM() > rear - s0) {
                return Check.fail("neben " + o.vehicle().label());
            }
            if (o.rearM() >= front) {
                if (leader == null || o.rearM() < leader.rearM()) {
                    leader = o;
                }
            } else if (follower == null || o.frontM() > follower.frontM()) {
                follower = o;
            }
        }
        double desired = driver.segmentSpeedCap(target, v);
        double own;
        if (leader != null) {
            double gap = leader.rearM() - front;
            double leaderSpeed = leader.vehicle().speedMps();
            if (gap + (leaderSpeed - speed) * DURATION_S < 0.5 * s0) {
                return Check.fail("Lücke vor " + leader.vehicle().label() + " schließt sich");
            }
            own = idm(v, desired, gap, leaderSpeed);
            if (own < -SAFE_DECELERATION_MPS2) {
                return Check.fail("zu dicht hinter " + leader.vehicle().label());
            }
        } else {
            own = idm(v, desired, Double.POSITIVE_INFINITY, 0.0);
        }
        double followerBefore = 0.0;
        double followerAfter = 0.0;
        if (follower != null) {
            Vehicle f = follower.vehicle();
            double gap = rear - follower.frontM();
            if (gap + (speed - f.speedMps()) * DURATION_S < 0.5 * s0) {
                return Check.fail("Lücke vor " + f.label() + " schließt sich");
            }
            double fDesired = driver.segmentSpeedCap(target, f);
            followerAfter = idm(f, fDesired, gap, speed);
            double limit = mandatory ? driver.serviceBrake(f) : SAFE_DECELERATION_MPS2;
            if (followerAfter < -limit) {
                return Check.fail(f.label() + " müsste zu stark bremsen");
            }
            double oldGap = leader == null ? Double.POSITIVE_INFINITY : leader.rearM() - follower.frontM();
            followerBefore = idm(f, fDesired, oldGap, leader == null ? 0.0 : leader.vehicle().speedMps());
        }
        return new Check(true, "", front, rear, own, followerBefore, followerAfter);
    }

    private double idm(Vehicle v, double desired, double gap, double leaderSpeed) {
        double timeGap = config.timeGapS() * v.profile().timeGapFactor();
        return model.acceleration(new CarFollowingModel.Situation(v.speedMps(), desired, gap, leaderSpeed,
                v.type().accelerationMps2(), driver.serviceBrake(v), config.standstillGapM(), timeGap));
    }
}
