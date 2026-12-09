package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Zufahrten eines Knotens und ihre Beziehungen für die Vorfahrt (Abschnitt 6.1.1).
 *
 * <p><b>Vorfahrtsachse:</b> die Zufahrten der höchsten Straßenklasse; gibt es mehr als zwei, das
 * am besten gegenüberliegende Paar (Gleichstand nach ID). Sie bestimmt bei Vorfahrts- und
 * Stoppschildern die bevorrechtigten Zufahrten und bei Ampeln die Hauptrichtung.</p>
 *
 * <p><b>Richtungen:</b> Mit y nach Süden kommt eine Zufahrt „von rechts“, wenn ihre Fahrtrichtung
 * gegenüber der eigenen um 45–135° gegen den Uhrzeigersinn gedreht ist; „Gegenverkehr“ bei mehr als 135°.</p>
 */
public final class IntersectionLayout {

    private final Intersection intersection;
    private final Map<String, Double> approachHeading = new HashMap<>();
    private final Set<String> priorityApproaches = new TreeSet<>();
    private final Set<String> ringRoads = new TreeSet<>();

    private IntersectionLayout(RoadNetwork network, Intersection intersection) {
        this.intersection = intersection;
        List<Road> incoming = new ArrayList<>();
        for (Road r : network.incomingRoads(intersection.id())) {
            if (r.kind() == EdgeKind.ROAD) {
                incoming.add(r);
                approachHeading.put(r.id(), r.centerline().endHeading());
            }
            boolean ring = network.intersection(r.fromId()).control() == IntersectionControl.ROUNDABOUT
                    && intersection.control() == IntersectionControl.ROUNDABOUT;
            if (ring) {
                ringRoads.add(r.id());
            }
        }
        priorityApproaches.addAll(mainAxis(incoming));
    }

    public static Map<String, IntersectionLayout> buildAll(RoadNetwork network) {
        Map<String, IntersectionLayout> map = new HashMap<>();
        for (Intersection i : network.intersections().values()) {
            map.put(i.id(), new IntersectionLayout(network, i));
        }
        return map;
    }

    private static int rank(RoadClass c) {
        return switch (c) {
            case MAIN -> 3;
            case COLLECTOR -> 2;
            case RESIDENTIAL -> 1;
            default -> 0;
        };
    }

    /** Zufahrten der Vorfahrts- bzw. Hauptachse. */
    public static List<String> mainAxis(List<Road> incoming) {
        if (incoming.isEmpty()) {
            return List.of();
        }
        int best = incoming.stream().mapToInt(r -> rank(r.roadClass())).max().orElse(0);
        List<Road> top = new ArrayList<>(incoming.stream().filter(r -> rank(r.roadClass()) == best).toList());
        top.sort(Comparator.comparing(Road::id));
        if (top.size() <= 2) {
            return top.stream().map(Road::id).toList();
        }
        Road a = null;
        Road b = null;
        double bestDev = Double.POSITIVE_INFINITY;
        for (int i = 0; i < top.size(); i++) {
            for (int j = i + 1; j < top.size(); j++) {
                double d = Math.abs(Math.PI - Math.abs(normalize(top.get(i).centerline().endHeading() - top.get(j).centerline().endHeading())));
                if (d < bestDev - 1e-9) {
                    bestDev = d;
                    a = top.get(i);
                    b = top.get(j);
                }
            }
        }
        return List.of(a.id(), b.id());
    }

    static double normalize(double angle) {
        double a = angle;
        while (a <= -Math.PI) {
            a += 2 * Math.PI;
        }
        while (a > Math.PI) {
            a -= 2 * Math.PI;
        }
        return a;
    }

    public Intersection intersection() {
        return intersection;
    }

    public IntersectionControl control() {
        return intersection.control();
    }

    public boolean isPriorityApproach(String incomingRoadId) {
        return priorityApproaches.contains(incomingRoadId);
    }

    public Set<String> priorityApproaches() {
        return priorityApproaches;
    }

    public boolean isRingRoad(String incomingRoadId) {
        return ringRoads.contains(incomingRoadId);
    }

    private double heading(Movement m) {
        return approachHeading.getOrDefault(m.fromLane().road().id(), m.fromLane().road().centerline().endHeading());
    }

    /** {@code other} kommt aus Sicht von {@code own} von rechts. */
    public boolean fromRight(Movement own, Movement other) {
        double delta = normalize(heading(other) - heading(own));
        return delta < -Math.PI / 4 && delta > -3 * Math.PI / 4;
    }

    /** {@code other} ist Gegenverkehr von {@code own}. */
    public boolean opposite(Movement own, Movement other) {
        return Math.abs(normalize(heading(other) - heading(own))) > 3 * Math.PI / 4;
    }
}
