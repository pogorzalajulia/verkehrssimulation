package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.Vehicle;

import java.util.ArrayList;
import java.util.List;

/**
 * Übersetzt eine Route (Straßenfolge) in die konkrete Folge befahrbarer Stücke:
 * Spur → Fahrbeziehung → Spur → … Die Auswahl ist deterministisch (kleinste ID).
 */
final class PathNavigator {

    /** Ein vorausliegendes Stück mit dem Abstand seines Anfangs zur aktuellen Front. */
    record Upcoming(PathSegment segment, double startDistanceM, int routeIndex) {
    }

    private final RoadNetwork network;

    PathNavigator(RoadNetwork network) {
        this.network = network;
    }

    RoadNetwork network() {
        return network;
    }

    /** Spur der ersten Straße, die zur zweiten (und möglichst dritten) Straße führt, sonst rechteste zugelassene. */
    Lane chooseStartLane(Road road, String nextRoadId, String afterNextRoadId, AccessClass access) {
        return startLaneCandidates(road, nextRoadId, afterNextRoadId, access).get(0);
    }

    /**
     * Gleich gut geeignete Startspuren, von rechts nach links: zuerst Spuren, von denen aus auch die
     * dritte Straße erreichbar ist, sonst Spuren mit Fahrbeziehung zur zweiten Straße, sonst alle
     * zugelassenen. Bei der Abfahrt wählt der Kern daraus die Spur mit dem meisten freien Platz.
     */
    List<Lane> startLaneCandidates(Road road, String nextRoadId, String afterNextRoadId, AccessClass access) {
        List<Lane> allowed = new ArrayList<>();
        List<Lane> leading = new ArrayList<>();
        List<Lane> best = new ArrayList<>();
        for (Lane lane : road.lanes()) {
            if (!lane.allows(access)) {
                continue;
            }
            allowed.add(lane);
            if (nextRoadId == null) {
                continue;
            }
            Movement m = chooseMovement(lane, nextRoadId, afterNextRoadId, access);
            if (m != null) {
                leading.add(lane);
                if (afterNextRoadId == null || chooseMovement(m.toLane(), afterNextRoadId, null, access) != null) {
                    best.add(lane);
                }
            }
        }
        if (allowed.isEmpty()) {
            throw new IllegalStateException("Straße " + road.id() + " hat keine Spur für " + access);
        }
        if (nextRoadId == null) {
            return allowed;
        }
        return !best.isEmpty() ? best : !leading.isEmpty() ? leading : allowed;
    }

    /** Fahrbeziehung von dieser Spur auf die Straße {@code nextRoadId}, oder {@code null}. */
    Movement chooseMovement(Lane lane, String nextRoadId, AccessClass access) {
        return chooseMovement(lane, nextRoadId, null, access);
    }

    /**
     * Fahrbeziehung auf {@code nextRoadId} mit Vorausschau: bevorzugt wird eine Zielspur, von der aus
     * {@code afterNextRoadId} erreichbar ist (Spurwahl bei der Einfahrt, solange es keinen Spurwechsel
     * gibt). Gleichstand nach kleinster ID.
     */
    Movement chooseMovement(Lane lane, String nextRoadId, String afterNextRoadId, AccessClass access) {
        Movement fallback = null;
        for (Movement m : network.movementsFromLane(lane.id())) {
            if (!m.toLane().road().id().equals(nextRoadId) || !m.allows(access)) {
                continue;
            }
            if (afterNextRoadId == null || chooseMovement(m.toLane(), afterNextRoadId, null, access) != null) {
                return m;
            }
            if (fallback == null) {
                fallback = m;
            }
        }
        return fallback;
    }

    /** Das Stück nach dem aktuellen, oder {@code null} am Routenende bzw. ohne zulässigen Übergang. */
    PathSegment next(Vehicle v) {
        return next(network.segment(v.segmentId()), v.routeIndex(), v);
    }

    private PathSegment next(PathSegment current, int routeIndex, Vehicle v) {
        if (current instanceof Movement m) {
            return m.toLane();
        }
        Lane lane = (Lane) current;
        if (v.route().isLastIndex(routeIndex)) {
            return null;
        }
        String afterNext = routeIndex + 2 < v.route().size() ? v.route().roadId(routeIndex + 2) : null;
        return chooseMovement(lane, v.route().roadId(routeIndex + 1), afterNext, v.type().accessClass());
    }

    /**
     * Vorausliegende Stücke bis zur Entfernung {@code horizonM} ab der Front, beginnend mit dem
     * aktuellen Stück (Startabstand negativ = bereits befahrener Teil).
     */
    List<Upcoming> upcoming(Vehicle v, double horizonM) {
        List<Upcoming> result = new ArrayList<>();
        PathSegment current = network.segment(v.segmentId());
        int routeIndex = v.routeIndex();
        double start = -v.frontPositionM();
        int guard = 0;
        while (current != null && start < horizonM && guard++ < 64) {
            result.add(new Upcoming(current, start, routeIndex));
            PathSegment following = next(current, routeIndex, v);
            if (current instanceof Movement) {
                routeIndex++;
            }
            start += current.lengthM();
            current = following;
        }
        return result;
    }
}
