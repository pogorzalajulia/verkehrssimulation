package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Units;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Prüfungen der S12-Kartenteile beim Bau: Haltestellen, Linien, markierte Übergänge. Jeder Befund nennt
 * Pfad und Grund wie die übrigen Kartenfehler (Abschnitt 8.4).
 */
final class TransitValidation {

    private TransitValidation() {
    }

    static void validate(List<Stop> stops, List<TransitLine> lines, Map<String, Road> roads, Map<String, Movement> movements,
                         Map<String, Place> places, List<MapValidationException.Problem> problems) {
        Map<String, Stop> stopById = new HashMap<>();
        for (int i = 0; i < stops.size(); i++) {
            Stop st = stops.get(i);
            String path = "$.stops[" + i + "]";
            if (stopById.put(st.id(), st) != null) {
                problems.add(new MapValidationException.Problem(path + ".id", "doppelte Haltestellen-ID '" + st.id() + "'"));
                continue;
            }
            Road road = roads.get(st.roadId());
            if (road == null) {
                problems.add(new MapValidationException.Problem(path + ".road", "Wert '" + st.roadId() + "': Straße existiert nicht"));
                continue;
            }
            boolean kindOk = st.mode() == AccessClass.TRAM ? road.kind() == EdgeKind.TRACK
                    : road.kind() == EdgeKind.ROAD && road.lane(0).allows(AccessClass.BUS);
            if (!kindOk) {
                problems.add(new MapValidationException.Problem(path + ".road", "Haltestelle '" + st.id() + "' liegt auf '"
                        + st.roadId() + "', das für " + (st.mode() == AccessClass.TRAM ? "Straßenbahnen kein Gleis" : "Busse nicht zugelassen") + " ist"));
            } else if (st.positionM() > road.lane(0).lengthM() - 1.0) {
                problems.add(new MapValidationException.Problem(path + ".positionM", Units.format("Haltepunkt %.1f m liegt hinter dem Spurende (%.1f m)",
                        st.positionM(), road.lane(0).lengthM())));
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            TransitLine line = lines.get(i);
            String path = "$.lines[" + i + "]";
            Place terminus = places.get(line.terminusPlaceId());
            if (terminus == null) {
                problems.add(new MapValidationException.Problem(path + ".terminus", "Wert '" + line.terminusPlaceId() + "': Ort existiert nicht"));
                continue;
            }
            if (terminus.kind() != PlaceKind.TERMINUS && terminus.kind() != PlaceKind.DEPOT) {
                problems.add(new MapValidationException.Problem(path + ".terminus", "Endpunkt '" + terminus.id()
                        + "' muss eine Endhaltestelle oder ein Depot sein"));
            }
            List<Road> chain = new ArrayList<>();
            for (String id : line.roadIds()) {
                Road r = roads.get(id);
                if (r == null) {
                    problems.add(new MapValidationException.Problem(path + ".roads", "Wert '" + id + "': Straße existiert nicht"));
                } else {
                    chain.add(r);
                }
            }
            if (chain.size() != line.roadIds().size()) {
                continue;
            }
            if (!chain.get(0).fromId().equals(terminus.accessIntersectionId())
                    || !chain.get(chain.size() - 1).toId().equals(terminus.accessIntersectionId())) {
                problems.add(new MapValidationException.Problem(path + ".roads", "Linie " + line.id()
                        + " muss am Endpunkt-Knoten '" + terminus.accessIntersectionId() + "' beginnen und enden"));
            }
            for (int k = 0; k + 1 < chain.size(); k++) {
                if (!connected(chain.get(k), chain.get(k + 1), movements, line.mode())) {
                    problems.add(new MapValidationException.Problem(path + ".roads[" + (k + 1) + "]", "kein zulässiger Übergang für "
                            + line.modeLabel() + " von '" + chain.get(k).id() + "' nach '" + chain.get(k + 1).id() + "'"));
                }
            }
            int index = 0;
            double lastPos = -1;
            for (int k = 0; k < line.stops().size(); k++) {
                Stop st = stopById.get(line.stops().get(k).stopId());
                if (st == null) {
                    problems.add(new MapValidationException.Problem(path + ".stops[" + k + "]", "Wert '"
                            + line.stops().get(k).stopId() + "': Haltestelle existiert nicht"));
                    continue;
                }
                if (st.mode() != line.mode()) {
                    problems.add(new MapValidationException.Problem(path + ".stops[" + k + "]", "Haltestelle '" + st.id()
                            + "' gehört nicht zum Verkehrsmittel " + line.modeLabel()));
                }
                int found = -1;
                for (int r = index; r < line.roadIds().size(); r++) {
                    if (line.roadIds().get(r).equals(st.roadId()) && (r > index || st.positionM() > lastPos)) {
                        found = r;
                        break;
                    }
                }
                if (found < 0) {
                    problems.add(new MapValidationException.Problem(path + ".stops[" + k + "]", "Haltestelle '" + st.id()
                            + "' liegt nicht in Fahrtreihenfolge auf der Linie"));
                } else {
                    index = found;
                    lastPos = st.positionM();
                }
            }
        }
    }

    private static boolean connected(Road a, Road b, Map<String, Movement> movements, AccessClass mode) {
        for (Movement m : movements.values()) {
            if (m.fromLane().road() == a && m.toLane().road() == b && m.allows(mode)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Baut die markierten Übergänge und prüft, dass kein Gehweg eine Fahrbahn oder ein Gleis ohne
     * markierten Übergang kreuzt (Interviewpunkt 67).
     */
    static Map<String, Crossing> crossings(List<String[]> specs, Map<String, Road> roads, List<MapValidationException.Problem> problems) {
        Map<String, Crossing> result = new HashMap<>();
        java.util.Set<String> marked = new java.util.HashSet<>();
        for (int i = 0; i < specs.size(); i++) {
            String[] spec = specs.get(i);
            String path = "$.crossings[" + i + "]";
            Road foot = roads.get(spec[3]);
            if (foot == null || foot.kind() != EdgeKind.FOOT_PATH) {
                problems.add(new MapValidationException.Problem(path + ".footPath", "Wert '" + spec[3] + "': kein Gehweg"));
                continue;
            }
            if (result.containsKey(spec[0])) {
                problems.add(new MapValidationException.Problem(path + ".id", "doppelte Übergangs-ID '" + spec[0] + "'"));
                continue;
            }
            List<String> footIds = new ArrayList<>();
            footIds.add(foot.id());
            foot.oppositeRoadId().ifPresent(footIds::add);
            marked.addAll(footIds);
            List<Crossing.CrossedLane> lanes = new ArrayList<>();
            for (Road r : roads.values()) {
                if (r.kind() != EdgeKind.ROAD && r.kind() != EdgeKind.TRACK) {
                    continue;
                }
                for (Lane lane : r.lanes()) {
                    double[] hit = lane.geometry().firstCrossing(foot.centerline());
                    if (hit != null) {
                        lanes.add(new Crossing.CrossedLane(lane.id(), hit[0]));
                    }
                }
            }
            lanes.sort(java.util.Comparator.comparing(Crossing.CrossedLane::laneId));
            if (lanes.isEmpty()) {
                problems.add(new MapValidationException.Problem(path, "Übergang '" + spec[0] + "' kreuzt keine Fahrbahn"));
                continue;
            }
            double half = foot.lane(0).widthM() / 2.0 + (foot.oppositeRoadId().isPresent() ? foot.lane(0).widthM() / 2.0 : 0.0);
            result.put(spec[0], new Crossing(spec[0], spec[1], CrossingType.valueOf(spec[2]), footIds, lanes,
                    foot.lane(0).lengthM(), half, foot.centerline().pointAt(foot.lengthM() / 2.0)));
        }
        for (Road foot : roads.values()) {
            if (foot.kind() != EdgeKind.FOOT_PATH || marked.contains(foot.id())) {
                continue;
            }
            for (Road r : roads.values()) {
                if ((r.kind() == EdgeKind.ROAD || r.kind() == EdgeKind.TRACK) && r.centerline().firstCrossing(foot.centerline()) != null) {
                    problems.add(new MapValidationException.Problem("$.edges", "Gehweg '" + foot.id() + "' kreuzt '" + r.id()
                            + "' ohne markierten Übergang"));
                    break;
                }
            }
        }
        return result;
    }
}
