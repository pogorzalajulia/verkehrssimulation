package de.verkehrssimulation.walking;

import de.verkehrssimulation.map.EdgeKind;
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
 * Kürzeste Wege im Gehwegnetz (Dijkstra nach Länge). Fahrbahnen werden nie betreten; Straßen können nur
 * über markierte Übergänge (eigene Gehwegabschnitte) gequert werden. Ziele außerhalb des erreichbaren
 * Teilnetzes werden nicht gewählt.
 */
public final class FootRouter {

    private final RoadNetwork network;

    public FootRouter(RoadNetwork network) {
        this.network = network;
    }

    /** Gehwegabschnitte von {@code from} nach {@code to} oder leer, wenn unerreichbar bzw. gleich. */
    public List<String> route(String from, String to) {
        if (from.equals(to)) {
            return List.of();
        }
        Map<String, Double> best = new HashMap<>();
        Map<String, String> via = new HashMap<>();
        PriorityQueue<Object[]> queue = new PriorityQueue<>((a, b) -> {
            int c = Double.compare((double) a[0], (double) b[0]);
            return c != 0 ? c : ((String) a[1]).compareTo((String) b[1]);
        });
        best.put(from, 0.0);
        queue.add(new Object[] {0.0, from});
        while (!queue.isEmpty()) {
            Object[] e = queue.poll();
            double cost = (double) e[0];
            String node = (String) e[1];
            if (cost > best.getOrDefault(node, Double.POSITIVE_INFINITY)) {
                continue;
            }
            if (node.equals(to)) {
                break;
            }
            for (Road r : footRoads(node)) {
                double c = cost + r.lengthM();
                if (c < best.getOrDefault(r.toId(), Double.POSITIVE_INFINITY)) {
                    best.put(r.toId(), c);
                    via.put(r.toId(), r.id());
                    queue.add(new Object[] {c, r.toId()});
                }
            }
        }
        if (!via.containsKey(to)) {
            return List.of();
        }
        List<String> path = new ArrayList<>();
        String node = to;
        while (!node.equals(from)) {
            String roadId = via.get(node);
            path.add(roadId);
            node = network.road(roadId).fromId();
        }
        Collections.reverse(path);
        return path;
    }

    /** Erreichbare Ziele (Gehweg-Endpunkte) von {@code from} aus, sortiert nach ID, ohne {@code from}. */
    public List<String> reachableTargets(String from, List<String> targets) {
        List<String> result = new ArrayList<>();
        for (String t : targets) {
            if (!t.equals(from) && !route(from, t).isEmpty()) {
                result.add(t);
            }
        }
        return result;
    }

    /** Gehweg-Endpunkte: Knoten, an denen genau ein Gehweg-Nachbar liegt und keine Fahrbahn beginnt. */
    public static List<String> endpoints(RoadNetwork network) {
        List<String> result = new ArrayList<>();
        for (String id : new TreeSet<>(network.intersections().keySet())) {
            TreeSet<String> neighbours = new TreeSet<>();
            boolean onlyFoot = true;
            for (Road r : network.outgoingRoads(id)) {
                onlyFoot &= r.kind() == EdgeKind.FOOT_PATH;
                neighbours.add(r.toId());
            }
            for (Road r : network.incomingRoads(id)) {
                onlyFoot &= r.kind() == EdgeKind.FOOT_PATH;
                neighbours.add(r.fromId());
            }
            if (onlyFoot && neighbours.size() == 1) {
                result.add(id);
            }
        }
        return result;
    }

    private List<Road> footRoads(String node) {
        List<Road> list = new ArrayList<>();
        for (Road r : network.outgoingRoads(node)) {
            if (r.kind() == EdgeKind.FOOT_PATH) {
                list.add(r);
            }
        }
        list.sort(java.util.Comparator.comparing(Road::id));
        return list;
    }
}
