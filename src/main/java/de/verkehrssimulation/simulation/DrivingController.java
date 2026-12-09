package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.traffic.IntersectionReservations;
import de.verkehrssimulation.traffic.TrafficRules;
import de.verkehrssimulation.vehicle.CarFollowingModel;
import de.verkehrssimulation.vehicle.MotionModel;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.WaitReason;
import de.verkehrssimulation.common.Units;

import java.util.List;
import java.util.Map;

/**
 * Bestimmt aus dem gemeinsamen Vorzustand die Bewegungsabsicht eines Fahrzeugs (Abschnitt 4.4):
 * <ol>
 *   <li>freies Zieltempo aus Typ, Straßenlimit (falls aktiv), Kurven, Wetter und Profil, danach das
 *       kleinste Limit eines Ereignisses und das Fahren auf Sicht;</li>
 *   <li>Hindernisse entlang des tatsächlichen Fahrwegs: Heck des Vordermanns, Sperrfläche, Haltelinie
 *       ohne Freigabe, Ankunftspunkt; Fahrzeuge und Sperrflächen nur innerhalb der Sichtweite;</li>
 *   <li>Folgemodell (IDM) liefert die gewünschte Beschleunigung;</li>
 *   <li>harte Sicherheitsgrenze: Mit Notbremsung muss vor dem Hindernis angehalten werden können,
 *       auch wenn der Vordermann selbst voll bremst. Nur dann wird Notbremsung gewählt.</li>
 * </ol>
 * Das Ergebnis ist eine Absicht; die Streckenprüfung des Subschritts entscheidet über die Belegung.
 *
 * <p><b>Wetter (S10, Abschnitt 6.6.1).</b> Das freie Zieltempo min(Typ, Straßenlimit) wird mit dem
 * Geschwindigkeitsfaktor multipliziert (Pkw bei 50 km/h und Regen: 42,5 km/h), Betriebs- und
 * Notbremsung mit dem Bremsfaktor (Regen: 3,0 → 2,25 m/s²). Ein niedrigeres Ereignislimit (z. B.
 * 20 km/h an einer Baustelle) gilt ohne weiteren Wetterabschlag. Die optische Reichweite begrenzt, ab
 * wann Fahrzeuge und Sperrflächen gesehen werden; zusätzlich wird nur so schnell gefahren, dass mit
 * Betriebsbremsung samt Reaktionsweg innerhalb der Sichtweite angehalten werden kann. Haltelinien und
 * Signale gehören zur bekannten Infrastruktur.</p>
 */
final class DrivingController {

    /** Mindesthorizont, ab dem eine Haltelinie beachtet und eine Freigabe angefragt wird (m). */
    static final double MIN_REQUEST_HORIZON_M = 50.0;
    /** Zuschlag auf den Anhalteweg für den Anfragehorizont (m). */
    static final double REQUEST_HORIZON_MARGIN_M = 20.0;
    /** Anteil der Betriebsbremsung für vorausschauendes Verzögern vor Limits und Kurven. */
    static final double ANTICIPATION_BRAKE_SHARE = 0.7;
    /** Restabstand, den die harte Sicherheitsgrenze zum Hindernis freihält (m). */
    static final double SAFETY_BUFFER_M = 0.2;

    /** Ergebnis der Entscheidung. */
    record Intent(double accelerationMps2, boolean emergency, WaitReason reason, String detail) {
    }

    private PathNavigator navigator;
    private final CarFollowingModel model;
    private final SimulationConfig config;
    private Weather weather = Weather.CLEAR;
    private StopPoints stopPoints = StopPoints.NONE;

    DrivingController(PathNavigator navigator, CarFollowingModel model, SimulationConfig config) {
        this.navigator = navigator;
        this.model = model;
        this.config = config;
    }

    /** Wetter für die nächsten Entscheidungen (zu Tickbeginn gesetzt). */
    void setWeather(Weather value) {
        weather = value;
    }

    Weather weather() {
        return weather;
    }

    /** Betriebsbremsung des Typs × Bremsfaktor des Wetters. */
    double serviceBrake(Vehicle v) {
        return v.type().serviceBrakeMps2() * weather.brakeFactor();
    }

    /** Notbremsung des Typs × Bremsfaktor des Wetters. */
    double emergencyBrake(Vehicle v) {
        return v.type().emergencyBrakeMps2() * weather.brakeFactor();
    }

    /** Höchstgeschwindigkeit „auf Sicht“: Anhalten mit Betriebsbremsung innerhalb der Sichtweite. */
    double sightSpeed(Vehicle v) {
        return MotionModel.maxSpeedToStopWithin(weather.visibilityM() - config.standstillGapM(), config.reactionTimeS(),
                serviceBrake(v));
    }

    /** Entfernung, ab der ein Fahrzeug eine Haltelinie beachtet und eine Freigabe anfragt. */
    double requestHorizon(Vehicle v) {
        double stop = MotionModel.stoppingDistance(v.speedMps(), config.reactionTimeS(), serviceBrake(v));
        return Math.max(MIN_REQUEST_HORIZON_M, stop + REQUEST_HORIZON_MARGIN_M);
    }

    /** Freies Zieltempo des Stücks: min(Typ, Straßenlimit bzw. Kurve) × Wetterfaktor × Profilfaktor. */
    double segmentSpeedCap(PathSegment segment, Vehicle v) {
        double cap = v.type().maxSpeedMps();
        if (config.respectRoadLimits()) {
            cap = Math.min(cap, segment.speedLimitMps());
        } else if (segment instanceof Movement m) {
            cap = Math.min(cap, m.curveSpeedMps());
        }
        // Ein Profilfaktor über 1 (Fehlverhalten „zu schnell“) hebt nie die Typhöchstgeschwindigkeit auf.
        return Math.min(cap * weather.speedFactor() * v.profile().freeSpeedFactor(), v.type().maxSpeedMps());
    }

    /** Zieltempo ohne Vorausschau einschließlich Ereignislimit an der Position und Fahren auf Sicht. */
    double localSpeedCap(PathSegment segment, double positionM, Vehicle v, OccupancyIndex occupancy) {
        double cap = Math.min(segmentSpeedCap(segment, v), sightSpeed(v));
        for (LaneRestriction r : occupancy.limitsOn(segment.id())) {
            if (r.fromM() <= positionM + 1e-9 && positionM <= r.toM() + 1e-9) {
                cap = Math.min(cap, r.speedLimitMps());
            }
        }
        return cap;
    }

    Intent decide(Vehicle v, OccupancyIndex occupancy, IntersectionReservations reservations,
                  Map<Integer, TrafficRules.EntryDecision> lastDenials, Map<Integer, String> laneChangeNotes, double dt) {
        Intent intent = decideRegular(v, occupancy, reservations, lastDenials, laneChangeNotes, dt);
        if (!v.isYielding() || v.stopRequested()) {
            return intent;
        }
        if (v.lateralTargetM() == 0.0) {
            // Kein Platz zum Ausweichen: weiterfahren bis zur nächsten Ausweichstelle.
            return intent.reason() == WaitReason.NONE
                    ? new Intent(intent.accelerationMps2(), intent.emergency(), WaitReason.EMERGENCY_YIELD, v.yieldNote()) : intent;
        }
        // Rettungsgasse bzw. Fahrbahnrand: mit Betriebsbremsung anhalten und seitlich Platz machen.
        double speed = v.speedMps();
        double yieldBrake = speed <= 0.0 ? 0.0 : -Math.min(serviceBrake(v), speed / dt);
        if (yieldBrake < intent.accelerationMps2()) {
            return new Intent(yieldBrake, false, WaitReason.EMERGENCY_YIELD, v.yieldNote());
        }
        return new Intent(intent.accelerationMps2(), intent.emergency(), WaitReason.EMERGENCY_YIELD, v.yieldNote());
    }

    /**
     * Nächstes Hindernis auf einer Spur: Einsatzfahrzeuge mit Sondersignal sehen ausweichende Fahrzeuge mit
     * freier Lücke daneben nicht als Hindernis; normale Fahrzeuge beachten zusätzlich ein Einsatzfahrzeug,
     * das von der Nachbarspur hereinragt.
     */
    private OccupancyIndex.Occupant leaderOn(Vehicle v, PathNavigator.Upcoming up, int index, double from, OccupancyIndex occupancy) {
        if (!(up.segment() instanceof Lane lane)) {
            return occupancy.firstAhead(up.segment().id(), from, v);
        }
        if (v.signalActive()) {
            EmergencyPassing.Neighbor n = index == 0 ? EmergencyPassing.currentObstacle(v, lane, occupancy)
                    : EmergencyPassing.futureObstacle(v, lane, from, occupancy);
            return n == null ? null : new OccupancyIndex.Occupant(n.vehicle(), n.rearM(), n.frontM(), true, false);
        }
        OccupancyIndex.Occupant leader = occupancy.firstAhead(lane.id(), from, v);
        EmergencyPassing.Neighbor intruder = EmergencyPassing.intruder(v, lane, from, occupancy);
        if (intruder != null && (leader == null || intruder.rearM() < leader.rearM())) {
            return new OccupancyIndex.Occupant(intruder.vehicle(), intruder.rearM(), intruder.frontM(), true, false);
        }
        return leader;
    }

    /** Hinweis für ein Einsatzfahrzeug hinter einem ausweichenden Fahrzeug. */
    private static String gapNote(Vehicle e, PathSegment seg, OccupancyIndex.Occupant leader, OccupancyIndex occupancy) {
        if (!(seg instanceof Lane lane)) {
            return " – macht Platz";
        }
        List<EmergencyPassing.Neighbor> all = EmergencyPassing.neighbors(lane, occupancy, e);
        for (EmergencyPassing.Neighbor n : all) {
            if (n.vehicle() == leader.vehicle()) {
                Vehicle y = n.vehicle();
                if (Math.abs(y.lateralOffsetM() - y.lateralTargetM()) > EmergencyPassing.SETTLED_M) {
                    return " – Gasse bildet sich noch";
                }
                return EmergencyPassing.passable(n, all, lane, e.type().widthM())
                        ? " – Gasse frei, rückt seitlich ein" : " – Gasse daneben zu schmal";
            }
        }
        return " – macht Platz";
    }

    /** Neuer Wegweiser nach einer Kartenänderung (S13). */
    void setNavigator(PathNavigator newNavigator) {
        this.navigator = newNavigator;
    }

    void setStopPoints(StopPoints points) {
        this.stopPoints = points == null ? StopPoints.NONE : points;
    }

    private Intent decideRegular(Vehicle v, OccupancyIndex occupancy, IntersectionReservations reservations,
                                 Map<Integer, TrafficRules.EntryDecision> lastDenials, Map<Integer, String> laneChangeNotes,
                                 double dt) {
        double speed = v.speedMps();
        double serviceBrake = serviceBrake(v);
        double emergencyBrake = emergencyBrake(v);
        if (v.stopRequested()) {
            // Unfall oder Panne: bis zum Stillstand bremsen; danach setzt der Kern das Fahrzeug außer Betrieb.
            double brake = v.stopWithEmergencyBrake() ? emergencyBrake : serviceBrake;
            double a = speed <= 0.0 ? 0.0 : -Math.min(brake, speed / dt);
            return new Intent(a, v.stopWithEmergencyBrake() && speed > 0.0, WaitReason.INCIDENT,
                    (v.stopWithEmergencyBrake() ? "Unfall – kommt zum Stehen (" : "Panne – rollt aus (") + v.incidentEventId() + ")");
        }
        double horizon = Math.max(requestHorizon(v), 2.0 * MotionModel.stoppingDistance(speed, config.reactionTimeS(), serviceBrake) + 30.0);
        List<PathNavigator.Upcoming> path = navigator.upcoming(v, horizon);
        boolean attentive = !v.profile().deliberateError();
        double visibility = weather.visibilityM();

        // 1. Freies Zieltempo inklusive vorausschauender Anpassung an niedrigere Limits.
        double desired = localSpeedCap(path.get(0).segment(), v.frontPositionM(), v, occupancy);
        boolean limitAhead = false;
        // Liegt das Tempo schon über der Vorausschaukurve, ist die Verzögerung bis zum Beginn des niedrigeren Limits
        // verbindlich (S16): das Folgemodell bremst oberhalb des Zieltempos nur sanft und käme sonst zu schnell an.
        double requiredLimitDecel = 0.0;
        for (int i = 0; i < path.size(); i++) {
            PathNavigator.Upcoming up = path.get(i);
            if (i > 0) {
                double cap = segmentSpeedCap(up.segment(), v);
                double allowedNow = Math.sqrt(cap * cap + 2.0 * ANTICIPATION_BRAKE_SHARE * serviceBrake * Math.max(0.0, up.startDistanceM()));
                if (allowedNow < desired) {
                    desired = allowedNow;
                    limitAhead = true;
                }
                if (speed > allowedNow && speed > cap && up.startDistanceM() > 0.0) {
                    requiredLimitDecel = Math.max(requiredLimitDecel, (speed * speed - cap * cap) / (2.0 * up.startDistanceM()));
                }
            }
            for (LaneRestriction r : occupancy.limitsOn(up.segment().id())) {
                double distance = up.startDistanceM() + r.fromM();
                if (distance <= 0.0 || distance > visibility) {
                    continue; // bereits in der Zone (oben berücksichtigt) bzw. noch nicht sichtbar
                }
                double allowedNow = Math.sqrt(r.speedLimitMps() * r.speedLimitMps()
                        + 2.0 * ANTICIPATION_BRAKE_SHARE * serviceBrake * distance);
                if (allowedNow < desired) {
                    desired = allowedNow;
                    limitAhead = true;
                }
            }
        }

        // 2. Erstes Hindernis entlang des Weges.
        double obstacleGap = Double.POSITIVE_INFINITY;
        double obstacleSpeed = 0.0;
        double obstacleBrake = emergencyBrake;
        WaitReason obstacleReason = WaitReason.NONE;
        String obstacleDetail = "";
        boolean stationary = false;
        boolean seeing = attentive; // Fahrzeuge und Sperrflächen nur bis zur Sichtweite
        for (int i = 0; i < path.size(); i++) {
            PathNavigator.Upcoming up = path.get(i);
            PathSegment seg = up.segment();
            double from = i == 0 ? v.frontPositionM() : 0.0;
            OccupancyIndex.Occupant leader = seeing ? leaderOn(v, up, i, from, occupancy) : null;
            LaneRestriction barrier = seeing ? occupancy.firstBarrierAhead(seg.id(), from) : null;
            if (leader != null && up.startDistanceM() + leader.rearM() > visibility) {
                leader = null;
                seeing = false;
            }
            if (barrier != null && i == 1 && path.get(0).segment() instanceof Movement
                    && barrier.fromM() < v.type().lengthM() + config.standstillGapM()) {
                barrier = null; // bereits auf der Kreuzung freigegeben: Fahrzeug räumt in den gesperrten Abschnitt hinein
            }
            if (barrier != null && up.startDistanceM() + barrier.fromM() > visibility) {
                barrier = null;
                seeing = false;
            }
            StopPoints.Point stop = seg instanceof Lane lane && v.route() != null
                    ? stopPoints.next(v, lane, up.routeIndex(), from, up.startDistanceM(), occupancy) : null;
            if (stop != null && (leader == null || stop.frontM() <= leader.rearM())
                    && (barrier == null || stop.frontM() <= barrier.fromM())) {
                obstacleGap = up.startDistanceM() + stop.frontM();
                stationary = true;
                obstacleReason = stop.reason();
                obstacleDetail = stop.detail();
                break;
            }
            if (barrier != null && (leader == null || barrier.fromM() < leader.rearM())) {
                obstacleGap = up.startDistanceM() + barrier.fromM();
                obstacleSpeed = 0.0; // wie ein stehendes Hindernis: Halt mit Standabstand vor der Sperrfläche
                obstacleReason = WaitReason.ROAD_CLOSED;
                obstacleDetail = Units.format("Sperrfläche %s ab %.0f m (%s)", seg.id(), barrier.fromM(),
                        String.join(", ", occupancy.events().blockingEventsAt(seg.id(), barrier.fromM())));
                break;
            }
            if (leader != null) {
                obstacleGap = up.startDistanceM() + leader.rearM();
                obstacleSpeed = leader.vehicle().speedMps();
                obstacleBrake = emergencyBrake(leader.vehicle());
                obstacleReason = WaitReason.LEADER;
                obstacleDetail = "folgt " + leader.vehicle().label() + " (" + leader.vehicle().type().label() + ")"
                        + (leader.vehicle().state() == de.verkehrssimulation.vehicle.VehicleState.OUT_OF_SERVICE
                        ? " – außer Betrieb (" + leader.vehicle().incidentEventId() + ")"
                        : v.signalActive() && leader.vehicle().isYielding() ? gapNote(v, seg, leader, occupancy)
                        : leader.vehicle().signalActive() && !v.signalActive() ? " – Einsatzfahrzeug ragt in die Spur" : "");
                break;
            }
            double distanceToEnd = up.startDistanceM() + seg.lengthM();
            PathSegment following = i + 1 < path.size() ? path.get(i + 1).segment() : navigatorNextAfter(path, i, v);
            if (seg instanceof Lane && isRouteEnd(v, up)) {
                obstacleGap = distanceToEnd - SimulationConfig.STOP_LINE_MARGIN_M;
                stationary = true;
                obstacleReason = WaitReason.DESTINATION;
                obstacleDetail = "Ankunft am Ziel " + v.trip().destination().name();
                break;
            }
            if (seg instanceof Lane && following == null) {
                // Spur ohne Fortsetzung zur nächsten Straße: am Spurende anhalten statt ins Leere zu fahren.
                obstacleGap = distanceToEnd - SimulationConfig.STOP_LINE_MARGIN_M;
                stationary = true;
                obstacleReason = WaitReason.LANE_CHANGE_NEEDED;
                String note = i == 0 ? laneChangeNotes.get(v.id()) : null;
                obstacleDetail = note != null ? note
                        : "Spur " + seg.id() + " führt nicht nach " + v.route().roadId(up.routeIndex() + 1);
                break;
            }
            if (seg instanceof Lane && following instanceof Movement m && !reservations.holds(v.id(), m.id())
                    && distanceToEnd <= requestHorizon(v)) {
                obstacleGap = distanceToEnd - SimulationConfig.STOP_LINE_MARGIN_M;
                stationary = true;
                TrafficRules.EntryDecision denial = lastDenials.get(v.id());
                LaneRestriction closedExit = occupancy.firstBarrierAhead(m.toLane().id(), 0.0);
                boolean exitClosed = closedExit != null && closedExit.fromM() < v.type().lengthM() + config.standstillGapM();
                obstacleReason = denial == null ? WaitReason.JUNCTION_CONFLICT : switch (denial.kind()) {
                    case RED -> WaitReason.RED_LIGHT;
                    case YIELD -> WaitReason.YIELD;
                    case STOP_REQUIRED -> WaitReason.STOP_SIGN;
                    case EXIT_BLOCKED -> exitClosed ? WaitReason.ROAD_CLOSED : WaitReason.EXIT_BLOCKED;
                    default -> WaitReason.JUNCTION_CONFLICT;
                };
                obstacleDetail = obstacleReason == WaitReason.ROAD_CLOSED
                        ? "Zielspur " + m.toLane().id() + " gesperrt (" + String.join(", ",
                        occupancy.events().blockingEventsAt(m.toLane().id(), closedExit.fromM())) + ") – wartet vor dem Knoten"
                        : denial != null ? denial.detail() : "nähert sich Kreuzung " + m.intersectionId();
                break;
            }
        }

        // 2b. Während eines Spurwechsels belegt das Fahrzeug auch die Ausgangsspur: Dortiger Vordermann zählt mit.
        Vehicle.LaneChange change = v.laneChange();
        if (change != null && attentive) {
            Lane source = navigator.network().lane(change.sourceLaneId());
            double onSource = OccupancyIndex.mapPosition(v.frontPositionM(), path.get(0).segment().lengthM(), source.lengthM());
            OccupancyIndex.Occupant other = occupancy.firstAhead(source.id(), onSource, v);
            if (other != null && other.rearM() - onSource < obstacleGap) {
                obstacleGap = other.rearM() - onSource;
                obstacleSpeed = other.vehicle().speedMps();
                obstacleBrake = emergencyBrake(other.vehicle());
                stationary = false;
                obstacleReason = WaitReason.LEADER;
                obstacleDetail = "folgt " + other.vehicle().label() + " auf der Ausgangsspur (Spurwechsel)";
            }
        }

        // 3. Folgemodell.
        double timeGap = config.timeGapS() * v.profile().timeGapFactor();
        double s0 = config.standstillGapM();
        double idmGap = stationary ? obstacleGap + s0 : obstacleGap;
        double acceleration = model.acceleration(new CarFollowingModel.Situation(
                speed, desired, idmGap, obstacleSpeed, v.type().accelerationMps2(), serviceBrake, s0, timeGap));
        double freeOnly = model.acceleration(new CarFollowingModel.Situation(
                speed, desired, Double.POSITIVE_INFINITY, 0.0, v.type().accelerationMps2(), serviceBrake, s0, timeGap));
        boolean obstacleBinding = Double.isFinite(obstacleGap) && acceleration < freeOnly - 0.05;
        if (requiredLimitDecel > 0.0) {
            double limitAcceleration = -Math.min(requiredLimitDecel, serviceBrake);
            acceleration = Math.min(acceleration, limitAcceleration);
            freeOnly = Math.min(freeOnly, limitAcceleration);
        }

        // 4. Harte Sicherheitsgrenze mit Notbremsung (eigener und fremder Bremsweg).
        if (Double.isFinite(obstacleGap)) {
            double leaderStop = stationary ? 0.0 : obstacleSpeed * obstacleSpeed / (2.0 * obstacleBrake);
            double budget = obstacleGap - SAFETY_BUFFER_M + leaderStop;
            double safeSpeed = budget <= 0.0 ? 0.0
                    : emergencyBrake * (-dt + Math.sqrt(dt * dt + 2.0 * budget / emergencyBrake));
            double safeAcceleration = (safeSpeed - speed) / dt;
            if (acceleration > safeAcceleration) {
                acceleration = safeAcceleration;
            }
        }
        if (!Double.isFinite(acceleration)) {
            acceleration = -emergencyBrake;
        }
        acceleration = Math.max(-emergencyBrake, Math.min(v.type().accelerationMps2(), acceleration));
        boolean emergency = acceleration < -serviceBrake - 1e-9;

        WaitReason reason = WaitReason.NONE;
        String detail = "";
        boolean constrained = speed < 0.5 || acceleration < -0.3;
        if (constrained && obstacleBinding) {
            reason = obstacleReason;
            detail = obstacleDetail;
        } else if (constrained && limitAhead && freeOnly < -0.1) {
            reason = WaitReason.SPEED_LIMIT;
            detail = "verzögert vor Kurve/Limit";
        }
        return new Intent(acceleration, emergency, reason, detail);
    }

    private PathSegment navigatorNextAfter(List<PathNavigator.Upcoming> path, int index, Vehicle v) {
        // Der Horizont endete nach diesem Stück; prüfe, ob danach überhaupt noch etwas folgt.
        PathNavigator.Upcoming up = path.get(index);
        if (up.segment() instanceof Movement m) {
            return m.toLane();
        }
        if (v.route().isLastIndex(up.routeIndex())) {
            return null;
        }
        String afterNext = up.routeIndex() + 2 < v.route().size() ? v.route().roadId(up.routeIndex() + 2) : null;
        return navigator.chooseMovement((Lane) up.segment(), v.route().roadId(up.routeIndex() + 1), afterNext,
                v.type().accessClass());
    }

    private static boolean isRouteEnd(Vehicle v, PathNavigator.Upcoming up) {
        return v.route().isLastIndex(up.routeIndex());
    }
}
