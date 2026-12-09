package de.verkehrssimulation.simulation;

import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.Mission;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.routing.DijkstraRoutePlanner;
import de.verkehrssimulation.routing.FreeFlowTravelTimeEstimator;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.traffic.SignalPhase;
import de.verkehrssimulation.traffic.SignalPlans;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.traffic.SignalTiming;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Vorschau und Prüfung einer Kartenänderung gegen den laufenden Zustand (S13, Abschnitt 8.2 Nr. 3–4 und 8.2.1).
 *
 * <p>Die Vorschau nennt, was die Übernahme bewirken würde: Fahrzeuge auf der entfallenden Geometrie (auch ein
 * langes Fahrzeug, dessen Heck dort steht) werden entfernt und ihre Fahrt als abgebrochen gezählt; Fahrzeuge mit
 * geplanter Route über einen entfallenden Abschnitt erhalten eine neue Route; entfallende Linien, Ziele,
 * Einsatzbindungen, Ereignisse, Ampelprogramme und Personen werden genannt. Gründe, die eine Übernahme
 * verhindern, stehen in {@link Impact#blocking()} – dann bleibt alles unverändert.</p>
 */
public final class MapChange {

    private MapChange() {
    }

    /**
     * Ergebnis der Prüfung.
     *
     * @param removedVehicleIds Fahrzeuge, die bei Übernahme entfernt werden
     * @param newRoutes         neue Restrouten (ab der aktuellen Straße) für betroffene Fahrzeuge
     * @param removedPlaces     entfallende Ziele
     */
    public record Impact(int fromRevision, int toRevision, List<String> structure, List<String> removedVehicles,
                         List<String> reroutedVehicles, List<String> lines, List<String> missions, List<String> events,
                         List<String> signals, List<String> other, List<String> blocking, Set<Integer> removedVehicleIds,
                         Map<Integer, List<String>> newRoutes, Set<String> removedPlaces) {

        public boolean blocked() {
            return !blocking.isEmpty();
        }

        /** Zeilen für den Bestätigungsdialog. */
        public List<String> describe() {
            List<String> out = new ArrayList<>();
            out.add("Revision " + fromRevision + " → " + toRevision);
            section(out, "Karte", structure);
            section(out, "Fahrzeuge auf der entfallenden Geometrie (werden entfernt, Fahrt abgebrochen)", removedVehicles);
            section(out, "Fahrzeuge mit neuer Route", reroutedVehicles);
            section(out, "Linien", lines);
            section(out, "Einsätze", missions);
            section(out, "Ereignisse", events);
            section(out, "Ampeln und Messstellen", signals);
            section(out, "Weiteres", other);
            section(out, "Übernahme nicht möglich", blocking);
            return out;
        }

        private static void section(List<String> out, String title, List<String> lines) {
            if (!lines.isEmpty()) {
                out.add(title + ":");
                lines.forEach(l -> out.add("  • " + l));
            }
        }
    }

    /** Prüft die Kartenänderung, ohne etwas zu verändern. */
    static Impact analyze(Simulation sim, RoadNetwork candidate) {
        RoadNetwork old = sim.network();
        List<String> structure = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> rerouted = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        List<String> missions = new ArrayList<>();
        List<String> events = new ArrayList<>();
        List<String> signals = new ArrayList<>();
        List<String> other = new ArrayList<>();
        List<String> blocking = new ArrayList<>();
        Set<Integer> removedIds = new TreeSet<>();
        Map<Integer, List<String>> newRoutes = new TreeMap<>();

        if (!candidate.id().equals(old.id())) {
            blocking.add("Entwurf gehört zu Karte '" + candidate.id() + "', geladen ist '" + old.id() + "'");
        }
        if (candidate.revision() != old.revision() + 1) {
            blocking.add("Entwurf beruht auf Revision " + (candidate.revision() - 1) + ", die Karte hat inzwischen Revision "
                    + old.revision() + " – Entwurf neu beginnen");
        }
        Set<String> removedLanes = minus(old.lanes().keySet(), candidate.lanes().keySet());
        Set<String> removedSegments = new HashSet<>(removedLanes);
        removedSegments.addAll(minus(old.movements().keySet(), candidate.movements().keySet()));
        Set<String> removedRoads = minus(old.roads().keySet(), candidate.roads().keySet());
        Set<String> addedRoads = minus(candidate.roads().keySet(), old.roads().keySet());
        Set<String> removedPlaces = minus(old.places().keySet(), candidate.places().keySet());
        structure.add("Straßen (gerichtet): +" + addedRoads.size() + " / −" + removedRoads.size()
                + (removedRoads.isEmpty() ? "" : " (" + String.join(", ", removedRoads) + ")"));
        structure.add("Knoten: +" + minus(candidate.intersections().keySet(), old.intersections().keySet()).size() + " / −"
                + minus(old.intersections().keySet(), candidate.intersections().keySet()).size()
                + " · Spuren entfallen: " + removedLanes.size());
        if (!removedPlaces.isEmpty() || candidate.places().size() != old.places().size()) {
            structure.add("Ziele: +" + minus(candidate.places().keySet(), old.places().keySet()).size() + " / −" + removedPlaces.size()
                    + (removedPlaces.isEmpty() ? "" : " (" + String.join(", ", removedPlaces) + ")"));
        }

        DijkstraRoutePlanner planner = new DijkstraRoutePlanner(new FreeFlowTravelTimeEstimator(), sim.events());
        for (Vehicle v : sim.vehicles()) {
            if (v.segmentId() != null && onGeometry(v, old, removedSegments)) {
                if (v.state() == VehicleState.OUT_OF_SERVICE) {
                    blocking.add(v.label() + " steht als Unfall- bzw. Pannenfahrzeug auf " + where(old, v)
                            + " – erst nach Räumung löschen");
                    continue;
                }
                removedIds.add(v.id());
                removed.add(v.label() + " (" + v.type().label() + ") auf " + where(old, v)
                        + (v.trip() != null ? " – Fahrt nach " + v.trip().destination().name() + " wird abgebrochen" : ""));
                for (String effect : sim.emergency().removalEffects(v)) {
                    missions.add(effect);
                }
                if (sim.transit().isLineVehicle(v)) {
                    lines.add(v.label() + ": laufende Linienfahrt bleibt unbedient (Fahrzeug entfernt)");
                }
                continue;
            }
            if (v.state() == VehicleState.DRIVING && v.route() != null) {
                List<String> roads = v.route().roadIds();
                int index = v.routeIndex();
                boolean affected = false;
                for (int k = index; k < roads.size(); k++) {
                    affected |= !candidate.hasRoad(roads.get(k));
                }
                if (!affected) {
                    continue;
                }
                PathSegment seg = old.segment(v.segmentId());
                int branch = seg instanceof Movement ? Math.min(index + 1, roads.size() - 1) : index;
                String destination = v.trip().destination().accessIntersectionId();
                RouteResult r = candidate.hasIntersection(destination) && candidate.hasRoad(roads.get(branch))
                        ? planner.planFromRoad(candidate, roads.get(branch), destination, sim.travelerProfile(v.type()))
                        : new RouteResult.Unreachable("Ziel entfällt");
                if (r instanceof RouteResult.Found found) {
                    List<String> chosen = new ArrayList<>(roads.subList(index, branch));
                    chosen.addAll(found.route().roadIds());
                    newRoutes.put(v.id(), chosen);
                    rerouted.add(v.label() + " (nach " + v.trip().destination().name() + "): neue Route " + String.join(" → ", chosen));
                } else {
                    blocking.add(v.label() + " (" + v.type().label() + " nach " + v.trip().destination().name()
                            + "): Ziel nach der Änderung nicht mehr erreichbar");
                }
            }
        }
        // Abgeschleppte Fahrzeuge reisen mit ihrem Abschlepper.
        for (int id : new ArrayList<>(removedIds)) {
            removedIds.addAll(sim.emergency().towLoadOf(id));
        }
        for (Vehicle v : sim.vehicles()) {
            if (removedIds.contains(v.id())) {
                continue;
            }
            if (v.currentPlaceId() != null && removedPlaces.contains(v.currentPlaceId())) {
                blocking.add(v.label() + " steht an Ziel '" + v.currentPlaceId() + "', das entfallen würde");
            }
            if ((v.homePlaceId() != null && removedPlaces.contains(v.homePlaceId()))
                    || (v.workPlaceId() != null && removedPlaces.contains(v.workPlaceId()))) {
                blocking.add("Ziel '" + (removedPlaces.contains(v.homePlaceId()) ? v.homePlaceId() : v.workPlaceId())
                        + "' ist Wohn- bzw. Arbeitsort von " + v.label());
            }
            if (v.state() == VehicleState.DRIVING && v.trip() != null && removedPlaces.contains(v.trip().destination().id())) {
                blocking.add(v.label() + " fährt zum Ziel '" + v.trip().destination().id() + "', das entfallen würde");
            }
        }
        for (String place : removedPlaces) {
            for (int user : sim.parking().usersOf(place)) {
                if (!removedIds.contains(user)) {
                    blocking.add("Ziel '" + place + "': Stellplatz von V" + user + " belegt bzw. reserviert");
                }
            }
        }
        for (int id : removedIds) {
            Vehicle v = sim.vehicleOrNull(id);
            if (v != null) {
                for (String place : sim.parking().placesOf(id)) {
                    other.add("Stellplatzreservierung von " + v.label() + " an " + place + " wird frei");
                }
            }
        }
        lines.addAll(sim.transit().removedLineEffects(candidate));
        for (Mission m : sim.emergency().missionsOnLanes(removedLanes)) {
            blocking.add("Einsatzstelle " + m.eventId() + " (" + m.event().title() + ") liegt auf einer entfallenden Spur"
                    + " – erst nach Freigabe löschen");
        }
        for (TrafficEvent e : sim.events().active()) {
            boolean hit = e.restrictions().stream().anyMatch(r -> removedLanes.contains(r.laneId()));
            if (!hit) {
                continue;
            }
            if (e.type() == EventType.ACCIDENT || e.type() == EventType.BREAKDOWN) {
                if (sim.emergency().missionsOnLanes(removedLanes).stream().noneMatch(m -> m.eventId().equals(e.id()))) {
                    blocking.add(e.id() + " (" + e.title() + ") liegt auf einer entfallenden Spur – erst nach Räumung löschen");
                }
            } else {
                events.add(e.id() + " (" + e.title() + ") endet mit der entfallenden Straße");
            }
        }
        events.addAll(sim.incidents().invalidPlans(candidate, removedIds));
        signals.addAll(signalEffects(sim, old, candidate));
        other.addAll(sim.walking().removalEffects(candidate));
        int pending = sim.pendingCommands();
        if (pending > 0) {
            other.add(pending + " ausstehende(r) Befehl(e) werden vor dem Wirksamwerden gegen Revision " + candidate.revision()
                    + " geprüft");
        }
        long trips = sim.plannedTripsTo(removedPlaces);
        if (trips > 0) {
            other.add(trips + " geplante Fahrt(en) zu entfallenden Zielen werden verworfen");
        }
        return new Impact(old.revision(), candidate.revision(), structure, removed, rerouted, lines, missions, events, signals, other,
                blocking, java.util.Collections.unmodifiableSortedSet(new java.util.TreeSet<>(removedIds)),
                java.util.Collections.unmodifiableSortedMap(new java.util.TreeMap<>(newRoutes)),
                java.util.Collections.unmodifiableSortedSet(new java.util.TreeSet<>(removedPlaces)));
    }

    /** Ob Front, Heck (über die zuletzt befahrenen Stücke) oder Ausgangsspur eines Wechsels auf entfallender Geometrie liegt. */
    static boolean onGeometry(Vehicle v, RoadNetwork old, Set<String> removedSegments) {
        if (removedSegments.contains(v.segmentId())) {
            return true;
        }
        if (v.laneChange() != null && removedSegments.contains(v.laneChange().sourceLaneId())) {
            return true;
        }
        double remaining = v.type().lengthM() - v.frontPositionM();
        for (Vehicle.TrailEntry entry : v.trail()) {
            if (remaining <= 0) {
                break;
            }
            if (removedSegments.contains(entry.segmentId())) {
                return true;
            }
            remaining -= old.segment(entry.segmentId()).lengthM();
        }
        return false;
    }

    private static String where(RoadNetwork old, Vehicle v) {
        PathSegment seg = old.segment(v.segmentId());
        return seg instanceof Movement m ? "Knoten " + m.intersectionId() : v.segmentId();
    }

    /** Ampelprogramme neuer, geänderter und entfallender Ampelknoten. */
    private static List<String> signalEffects(Simulation sim, RoadNetwork old, RoadNetwork candidate) {
        List<String> out = new ArrayList<>();
        Map<String, SignalPlant> current = sim.plants();
        for (Intersection node : candidate.intersections().values()) {
            if (node.control() != IntersectionControl.TRAFFIC_LIGHT) {
                continue;
            }
            List<SignalPhase> phases = SignalPlans.phases(candidate, node, SignalTiming.DEFAULT);
            SignalPlant plant = current.get(node.id());
            if (plant == null) {
                out.add("Ampel " + node.id() + ": neues Programm mit " + phases.size() + " Phasen");
            } else if (!plant.phases().equals(phases)) {
                out.add("Ampel " + node.id() + ": Programm und Messstellen neu (Fahrbeziehungen geändert)");
            }
        }
        for (String id : current.keySet()) {
            if (!candidate.hasIntersection(id) || candidate.intersection(id).control() != IntersectionControl.TRAFFIC_LIGHT) {
                out.add("Ampel " + id + " entfällt");
            }
        }
        return out;
    }

    private static Set<String> minus(Set<String> a, Set<String> b) {
        Set<String> out = new TreeSet<>(a);
        out.removeAll(b);
        return out;
    }

    /** Ziele der Ausgangskarte, die es in der neuen nicht mehr gibt. */
    static Set<String> removedPlaces(RoadNetwork old, RoadNetwork candidate) {
        Set<String> out = new TreeSet<>();
        for (Place p : old.places().values()) {
            if (!candidate.places().containsKey(p.id())) {
                out.add(p.id());
            }
        }
        return out;
    }
}
