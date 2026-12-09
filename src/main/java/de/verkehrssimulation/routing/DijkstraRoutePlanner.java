package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeSet;

/**
 * Dijkstra über gerichtete Straßen als Suchzustände (kantenbasiert).
 *
 * <p>Ein Suchzustand ist „Ende der Straße r erreicht“. Ein Übergang r → r' existiert nur, wenn am
 * gemeinsamen Knoten eine Fahrbeziehung von einer Spur von r auf eine Spur von r' besteht, die das
 * Verkehrsmittel benutzen darf. Dadurch sind Abbiegeverbote, die von der Eingangskante abhängen,
 * automatisch berücksichtigt, und parallele Straßen bleiben unterscheidbar, weil Kanten statt Knoten
 * rekonstruiert werden.</p>
 *
 * <p>Die Warteschlange speichert Kosten und ID; veraltete Einträge werden beim Herausnehmen
 * übersprungen. Gleichstände werden über die Straßen-ID stabil aufgelöst, sodass das Ergebnis ohne
 * Grafik wiederholbar ist. Laufzeit O((V + E) log(V + E)) mit V = Straßen, E = Übergänge.</p>
 */
public final class DijkstraRoutePlanner implements RoutePlanner {

    /** Zuschlag auf Fahrbahnkanten im gemischten Radnetz (Stufe 2). */
    public static final double BIKE_ROAD_SURCHARGE = 1.15;

    private final TravelTimeEstimator estimator;
    private final RoadAvailability availability;

    public DijkstraRoutePlanner(TravelTimeEstimator estimator) {
        this(estimator, RoadAvailability.ALL_OPEN);
    }

    /**
     * @param availability Sperrlage: gesperrte Straßen und Übergänge werden aus der Suche ausgeschlossen
     *                     (Abschnitt 5.4 Nr. 2 und 4). Die Startstraße einer Restplanung bleibt Startzustand,
     *                     denn das Fahrzeug befindet sich bereits darauf.
     */
    public DijkstraRoutePlanner(TravelTimeEstimator estimator, RoadAvailability availability) {
        this.estimator = estimator;
        this.availability = availability;
    }

    public TravelTimeEstimator estimator() {
        return estimator;
    }

    public RoadAvailability availability() {
        return availability;
    }

    private record QueueEntry(double cost, String roadId) implements Comparable<QueueEntry> {
        @Override
        public int compareTo(QueueEntry o) {
            int c = Double.compare(cost, o.cost);
            return c != 0 ? c : roadId.compareTo(o.roadId);
        }
    }

    @Override
    public RouteResult plan(RoadNetwork network, String start, String destination, TravelerProfile profile) {
        if (!network.hasIntersection(start)) {
            return new RouteResult.InvalidStart("Startknoten '" + start + "' existiert in Karte " + network.id() + " nicht.");
        }
        if (!network.hasIntersection(destination)) {
            return new RouteResult.Unreachable("Zielknoten '" + destination + "' existiert in Karte " + network.id() + " nicht.");
        }
        if (start.equals(destination)) {
            return new RouteResult.AlreadyAtDestination(start);
        }
        if (profile.access() == AccessClass.BICYCLE) {
            return planBike(network, network.outgoingRoads(start), true, road -> road.toId().equals(destination),
                    "Ziel '" + destination + "'", profile, start);
        }
        Map<String, Double> seeds = new HashMap<>();
        for (Road road : network.outgoingRoads(start)) {
            if (road.allows(profile.access()) && availability.roadUsable(road, profile.access())) {
                seeds.merge(road.id(), estimator.roadSeconds(road, profile), Math::min);
            }
        }
        if (seeds.isEmpty()) {
            return new RouteResult.InvalidStart("Knoten '" + start + "' hat keine " + (network.outgoingRoads(start).isEmpty()
                    ? "Ausfahrt" : "befahrbare Ausfahrt") + " für " + profile.access() + ".");
        }
        return search(network, seeds, road -> road.toId().equals(destination), "Ziel '" + destination + "'", profile, start,
                false);
    }

    /**
     * Radverkehr (S12, Abschnitt 5.4.1): Stufe 1 sucht einen durchgehenden Weg nur über Radwege (Anschlüsse an
     * Start und Ziel müssen ausdrücklich vorhanden sein). Gibt es keinen, sucht Stufe 2 im gemischten Netz;
     * Fahrbahnkanten erhalten dabei einen Zuschlag von 15 % auf ihre Fahrzeit. Die Route nennt die physische
     * Fahrzeit ohne Zuschlag.
     */
    private RouteResult planBike(RoadNetwork network, List<Road> firstRoads, boolean checkFirst,
                                 java.util.function.Predicate<Road> goal, String goalLabel, TravelerProfile profile,
                                 String startLabel) {
        RouteResult bikeOnly = weightedSearch(network, firstRoads, checkFirst, goal, goalLabel, profile, startLabel,
                road -> road.kind() == EdgeKind.BIKE_PATH, road -> 1.0);
        if (bikeOnly instanceof RouteResult.Found found) {
            Route r = found.route();
            return new RouteResult.Found(new Route(r.roadIds(), r.estimatedSeconds(), false, "durchgehend auf Radwegen"));
        }
        RouteResult mixed = weightedSearch(network, firstRoads, checkFirst, goal, goalLabel, profile, startLabel, road -> true,
                road -> road.kind() == EdgeKind.ROAD ? BIKE_ROAD_SURCHARGE : 1.0);
        if (!(mixed instanceof RouteResult.Found found)) {
            return mixed;
        }
        Route r = found.route();
        double onRoad = 0.0;
        double onPath = 0.0;
        for (String id : r.roadIds()) {
            Road road = network.road(id);
            if (road.kind() == EdgeKind.ROAD) {
                onRoad += road.lengthM();
            } else {
                onPath += road.lengthM();
            }
        }
        String note = onPath == 0.0
                ? Units.format("kein Radweg auf dem Weg: %.0f m Fahrbahn (physische Fahrzeit %.0f s)", onRoad, r.estimatedSeconds())
                : Units.format("Radweglücke: %.0f m Fahrbahn, %.0f m Radweg (Fahrbahn +15 %% gewichtet; physische Fahrzeit %.0f s)",
                onRoad, onPath, r.estimatedSeconds());
        return new RouteResult.Found(new Route(r.roadIds(), r.estimatedSeconds(), false, note));
    }

    /** Dijkstra mit Zulassungsfilter und Gewicht je Straße; liefert die ungewichtete (physische) Fahrzeit. */
    private RouteResult weightedSearch(RoadNetwork network, List<Road> firstRoads, boolean checkFirst,
                                       java.util.function.Predicate<Road> goal,
                                       String goalLabel, TravelerProfile profile, String startLabel,
                                       java.util.function.Predicate<Road> admit,
                                       java.util.function.ToDoubleFunction<Road> weight) {
        Map<String, Double> best = new HashMap<>();
        Map<String, Double> physical = new HashMap<>();
        Map<String, String> previous = new HashMap<>();
        PriorityQueue<QueueEntry> queue = new PriorityQueue<>();
        for (Road road : firstRoads) {
            if (road.allows(profile.access()) && admit.test(road) && (!checkFirst || availability.roadUsable(road, profile.access()))) {
                double sec = estimator.roadSeconds(road, profile);
                double cost = sec * weight.applyAsDouble(road);
                if (cost < best.getOrDefault(road.id(), Double.POSITIVE_INFINITY)) {
                    best.put(road.id(), cost);
                    physical.put(road.id(), sec);
                    queue.add(new QueueEntry(cost, road.id()));
                }
            }
        }
        if (queue.isEmpty()) {
            return new RouteResult.InvalidStart("Knoten '" + startLabel + "' hat keine befahrbare Ausfahrt für " + profile.access() + ".");
        }
        while (!queue.isEmpty()) {
            QueueEntry entry = queue.poll();
            if (entry.cost() > best.getOrDefault(entry.roadId(), Double.POSITIVE_INFINITY)) {
                continue;
            }
            Road road = network.road(entry.roadId());
            if (goal.test(road)) {
                return new RouteResult.Found(new Route(reconstruct(previous, road.id()), physical.get(road.id()), false));
            }
            for (Road next : successors(network, road, profile, availability)) {
                if (!admit.test(next)) {
                    continue;
                }
                double sec = estimator.transitionSeconds(road, next, profile) + estimator.roadSeconds(next, profile);
                double cost = entry.cost() + sec * weight.applyAsDouble(next);
                if (cost < best.getOrDefault(next.id(), Double.POSITIVE_INFINITY)) {
                    best.put(next.id(), cost);
                    physical.put(next.id(), physical.get(road.id()) + sec);
                    previous.put(next.id(), road.id());
                    queue.add(new QueueEntry(cost, next.id()));
                }
            }
        }
        return new RouteResult.Unreachable(goalLabel + " ist von '" + startLabel + "' aus für " + profile.access()
                + " nicht erreichbar.");
    }

    /**
     * Route vom Knoten {@code start} bis einschließlich der Straße {@code targetRoadId} (Einsatzanfahrt
     * zu einer Stelle auf dieser Straße). Die Zielstraße ist selbst Suchziel, auch wenn sie gesperrt ist.
     */
    public RouteResult planToRoad(RoadNetwork network, String start, String targetRoadId, TravelerProfile profile) {
        if (!network.hasIntersection(start)) {
            return new RouteResult.InvalidStart("Startknoten '" + start + "' existiert in Karte " + network.id() + " nicht.");
        }
        if (!network.hasRoad(targetRoadId)) {
            return new RouteResult.Unreachable("Zielstraße '" + targetRoadId + "' existiert nicht.");
        }
        Map<String, Double> seeds = new HashMap<>();
        for (Road road : network.outgoingRoads(start)) {
            if (road.allows(profile.access()) && (road.id().equals(targetRoadId) || availability.roadUsable(road, profile.access()))) {
                seeds.merge(road.id(), estimator.roadSeconds(road, profile), Math::min);
            }
        }
        if (seeds.isEmpty()) {
            return new RouteResult.InvalidStart("Knoten '" + start + "' hat keine befahrbare Ausfahrt für " + profile.access() + ".");
        }
        return search(network, seeds, road -> road.id().equals(targetRoadId), "Straße '" + targetRoadId + "'", profile, start,
                true);
    }

    @Override
    public RouteResult planFromRoad(RoadNetwork network, String currentRoadId, String destination, TravelerProfile profile) {
        if (!network.hasRoad(currentRoadId)) {
            return new RouteResult.InvalidStart("Straße '" + currentRoadId + "' existiert in Karte " + network.id() + " nicht.");
        }
        if (!network.hasIntersection(destination)) {
            return new RouteResult.Unreachable("Zielknoten '" + destination + "' existiert in Karte " + network.id() + " nicht.");
        }
        Road current = network.road(currentRoadId);
        if (profile.access() == AccessClass.BICYCLE) {
            return planBike(network, List.of(current), false, road -> road.toId().equals(destination),
                    "Ziel '" + destination + "'", profile, current.fromId());
        }
        return search(network, Map.of(currentRoadId, estimator.roadSeconds(current, profile)),
                road -> road.toId().equals(destination), "Ziel '" + destination + "'", profile, current.fromId(), false);
    }

    private RouteResult search(RoadNetwork network, Map<String, Double> seeds, java.util.function.Predicate<Road> goal,
                               String goalLabel, TravelerProfile profile, String startLabel, boolean goalAlwaysUsable) {
        RoadAvailability rules = goalAlwaysUsable ? goalAware(goal) : availability;
        Map<String, Double> best = new HashMap<>(seeds);
        Map<String, String> previous = new HashMap<>();
        PriorityQueue<QueueEntry> queue = new PriorityQueue<>();
        seeds.forEach((id, cost) -> queue.add(new QueueEntry(cost, id)));
        while (!queue.isEmpty()) {
            QueueEntry entry = queue.poll();
            if (entry.cost() > best.getOrDefault(entry.roadId(), Double.POSITIVE_INFINITY)) {
                continue; // veralteter Eintrag
            }
            Road road = network.road(entry.roadId());
            if (goal.test(road)) {
                return new RouteResult.Found(new Route(reconstruct(previous, road.id()), entry.cost(), false));
            }
            for (Road next : successors(network, road, profile, rules)) {
                double cost = entry.cost() + estimator.transitionSeconds(road, next, profile)
                        + estimator.roadSeconds(next, profile);
                if (cost < best.getOrDefault(next.id(), Double.POSITIVE_INFINITY)) {
                    best.put(next.id(), cost);
                    previous.put(next.id(), road.id());
                    queue.add(new QueueEntry(cost, next.id()));
                }
            }
        }
        return new RouteResult.Unreachable(goalLabel + " ist von '" + startLabel + "' aus für "
                + profile.access() + " nicht erreichbar.");
    }

    /** Sperrlage, in der ein Suchziel selbst immer erreichbar bleibt (Anfahrt an eine gesperrte Stelle). */
    private RoadAvailability goalAware(java.util.function.Predicate<Road> goal) {
        return new RoadAvailability() {
            @Override
            public boolean roadUsable(Road road, de.verkehrssimulation.map.AccessClass access) {
                return goal.test(road) || availability.roadUsable(road, access);
            }

            @Override
            public boolean movementUsable(Movement movement, de.verkehrssimulation.map.AccessClass access) {
                return goal.test(movement.toLane().road()) || availability.movementUsable(movement, access);
            }
        };
    }

    /** Straßen, auf die von {@code road} aus eine zulässige Fahrbeziehung führt, sortiert nach ID. */
    static List<Road> successors(RoadNetwork network, Road road, TravelerProfile profile) {
        return successors(network, road, profile, RoadAvailability.ALL_OPEN);
    }

    /** Wie oben, ohne gesperrte Übergänge und ohne gesperrte Zielstraßen. */
    static List<Road> successors(RoadNetwork network, Road road, TravelerProfile profile, RoadAvailability availability) {
        TreeSet<String> ids = new TreeSet<>();
        for (Lane lane : road.lanes()) {
            if (!lane.allows(profile.access())) {
                continue;
            }
            for (Movement m : network.movementsFromLane(lane.id())) {
                if (m.allows(profile.access()) && availability.movementUsable(m, profile.access())
                        && availability.roadUsable(m.toLane().road(), profile.access())) {
                    ids.add(m.toLane().road().id());
                }
            }
        }
        List<Road> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            result.add(network.road(id));
        }
        return result;
    }

    private static List<String> reconstruct(Map<String, String> previous, String lastRoadId) {
        List<String> path = new ArrayList<>();
        String current = lastRoadId;
        while (current != null) {
            path.add(current);
            current = previous.get(current);
        }
        Collections.reverse(path);
        return path;
    }
}
