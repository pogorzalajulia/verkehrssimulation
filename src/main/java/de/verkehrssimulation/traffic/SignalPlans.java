package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Erzeugt aus der Karte die Phasen der Ampelknoten. Standardaufbau: Phase 1 „Hauptrichtung“ mit
 * allen Fahrbeziehungen der Hauptachse (40 s), Phase 2 „Nebenrichtung“ mit allen übrigen Zufahrten
 * (20 s). Fahrbeziehungen innerhalb einer Phase, die sich schneiden (Linksabbieger gegen
 * Gegenverkehr), regeln die Vorfahrtsregeln. Alle Anlagen beginnen bei t = 0 mit Hauptgrün.
 */
public final class SignalPlans {

    private SignalPlans() {
    }

    /**
     * Ampelanlagen aller Ampelknoten. Der Modus je Knoten ist die Überschreibung, sonst die
     * Stadtvorgabe; unbekannte oder nicht signalisierte Knoten in den Überschreibungen sind ein Fehler.
     */
    public static Map<String, SignalPlant> plants(RoadNetwork network, SignalTiming timing, SignalMode cityMode,
                                                  Map<String, SignalMode> overrides) {
        Map<String, SignalPlant> map = new TreeMap<>();
        for (Intersection node : network.intersections().values()) {
            if (node.control() == IntersectionControl.TRAFFIC_LIGHT) {
                map.put(node.id(), new SignalPlant(node.id(), phases(network, node, timing), timing,
                        overrides.getOrDefault(node.id(), cityMode)));
            }
        }
        for (String id : overrides.keySet()) {
            if (!map.containsKey(id)) {
                throw new IllegalArgumentException("Modusvorgabe für " + id + ": Knoten hat keine Ampel.");
            }
        }
        return map;
    }

    public static Map<String, SignalController> fixedControllers(RoadNetwork network, SignalTiming timing) {
        Map<String, SignalController> map = new TreeMap<>();
        for (Intersection node : network.intersections().values()) {
            if (node.control() == IntersectionControl.TRAFFIC_LIGHT) {
                map.put(node.id(), new FixedSignalController(node.id(), phases(network, node, timing), timing, 0));
            }
        }
        return map;
    }

    /** Hauptachse/Nebenrichtung für einen Ampelknoten. */
    public static List<SignalPhase> phases(RoadNetwork network, Intersection node, SignalTiming timing) {
        List<Road> incoming = new ArrayList<>();
        for (Road r : network.incomingRoads(node.id())) {
            if (r.kind() == EdgeKind.ROAD) {
                incoming.add(r);
            }
        }
        Set<String> main = new TreeSet<>(IntersectionLayout.mainAxis(incoming));
        Set<String> mainMovements = new TreeSet<>();
        Set<String> sideMovements = new TreeSet<>();
        for (Road r : incoming) {
            for (Lane lane : r.lanes()) {
                for (Movement m : network.movementsFromLane(lane.id())) {
                    (main.contains(r.id()) ? mainMovements : sideMovements).add(m.id());
                }
            }
        }
        List<SignalPhase> phases = new ArrayList<>();
        phases.add(SignalPhase.of("P1", "Hauptrichtung", mainMovements, timing.mainGreenS()));
        if (!sideMovements.isEmpty()) {
            phases.add(SignalPhase.of("P2", "Nebenrichtung", sideMovements, timing.sideGreenS()));
        }
        return phases;
    }
}
