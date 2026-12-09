package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Require;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Unveränderliches, geprüftes Straßennetz: Knoten, gerichtete Straßen mit Spuren, Fahrbeziehungen
 * und Orte – jeweils über stabile String-IDs auffindbar. Eine Karte wird ausschließlich über den
 * {@link Builder} erzeugt; {@link Builder#build()} prüft vollständig und liefert entweder ein gültiges
 * Netz oder eine {@link MapValidationException} mit allen Befunden.
 *
 * <p>Weil das Netz unveränderlich ist, dürfen Simulation, Routing und Ansicht dieselbe Instanz ohne
 * Synchronisierung lesen. Eine Kartenänderung erzeugt ein neues Netz mit höherer {@link #revision()}.</p>
 */
public final class RoadNetwork {

    /** Spezifikation einer Spur beim Bau. */
    public record LaneSpec(double widthM, Set<AccessClass> allowed) {
        public LaneSpec {
            allowed = allowed == null || allowed.isEmpty() ? AccessClass.roadDefault() : EnumSet.copyOf(allowed);
        }
    }

    /** Spezifikation einer gerichteten Straße beim Bau. {@code polyline == null} bedeutet gerade. */
    public record RoadSpec(String id, String name, String from, String to, RoadClass roadClass,
                           List<Vec2> polyline, double speedLimitKmh, List<LaneSpec> lanes) {
    }

    /** Spezifikation eines Knotens beim Bau. {@code radiusM = NaN} bedeutet automatisch bestimmen. */
    public record NodeSpec(String id, String label, double xM, double yM, IntersectionControl control, double radiusM) {
    }

    /** Spezifikation einer ausdrücklich angegebenen Fahrbeziehung. */
    public record MovementSpec(String id, String fromLane, String toLane) {
    }

    /** Spezifikation eines markierten Übergangs (S12) auf einem Gehweg. */
    public record CrossingSpec(String id, String name, CrossingType type, String footRoadId) {
    }

    /**
     * Die Bauangaben, aus denen dieses Netz entstanden ist (S13). Editor, Generator und später das Laden aus
     * JSON (S14) erzeugen daraus mit {@link Builder#from} über denselben Prüfpfad ein neues Netz.
     */
    public record Source(List<NodeSpec> nodes, List<RoadSpec> roads, List<MovementSpec> movements, List<Place> places,
                         List<Stop> stops, List<TransitLine> lines, List<CrossingSpec> crossings, Set<String> bikeConnections,
                         boolean autoMovements) {
        public Source {
            nodes = List.copyOf(nodes);
            roads = List.copyOf(roads);
            movements = List.copyOf(movements);
            places = List.copyOf(places);
            stops = List.copyOf(stops);
            lines = List.copyOf(lines);
            crossings = List.copyOf(crossings);
            bikeConnections = Collections.unmodifiableSet(new TreeSet<>(bikeConnections));
        }
    }

    private final String id;
    private final String name;
    private final int revision;
    private final Map<String, Intersection> intersections;
    private final Map<String, Road> roads;
    private final Map<String, Lane> lanes;
    private final Map<String, Movement> movements;
    private final Map<String, Place> places;
    private final Map<String, Set<String>> conflicts;
    private final Map<String, List<Movement>> movementsFromLane;
    private final Map<String, List<Road>> outgoing;
    private final Map<String, List<Road>> incoming;
    private final Map<String, Stop> stops;
    private final Map<String, TransitLine> lines;
    private final Map<String, Crossing> crossings;
    private final Map<String, List<Crossing>> crossingsOnLane;
    private final Set<String> bikeConnections;
    private final Source source;

    private RoadNetwork(Builder b, Map<String, Intersection> intersections, Map<String, Road> roads,
                        Map<String, Movement> movements, Map<String, Set<String>> conflicts, Map<String, Crossing> crossingMap) {
        this.id = b.id;
        this.name = b.name;
        this.revision = b.revision;
        this.intersections = Collections.unmodifiableMap(intersections);
        this.roads = Collections.unmodifiableMap(roads);
        Map<String, Lane> laneMap = new TreeMap<>();
        for (Road r : roads.values()) {
            for (Lane l : r.lanes()) {
                laneMap.put(l.id(), l);
            }
        }
        this.lanes = Collections.unmodifiableMap(laneMap);
        this.movements = Collections.unmodifiableMap(movements);
        Map<String, Place> placeMap = new TreeMap<>();
        for (Place p : b.places) {
            placeMap.put(p.id(), p);
        }
        this.places = Collections.unmodifiableMap(placeMap);
        this.conflicts = conflicts;
        Map<String, List<Movement>> fromLane = new HashMap<>();
        for (Movement m : movements.values()) {
            fromLane.computeIfAbsent(m.fromLane().id(), k -> new ArrayList<>()).add(m);
        }
        fromLane.replaceAll((k, v) -> List.copyOf(v));
        this.movementsFromLane = fromLane;
        Map<String, List<Road>> out = new HashMap<>();
        Map<String, List<Road>> in = new HashMap<>();
        for (Road r : roads.values()) {
            out.computeIfAbsent(r.fromId(), k -> new ArrayList<>()).add(r);
            in.computeIfAbsent(r.toId(), k -> new ArrayList<>()).add(r);
        }
        out.replaceAll((k, v) -> List.copyOf(v));
        in.replaceAll((k, v) -> List.copyOf(v));
        this.outgoing = out;
        this.incoming = in;
        Map<String, Stop> stopMap = new TreeMap<>();
        for (Stop st : b.stops) {
            stopMap.put(st.id(), st);
        }
        this.stops = Collections.unmodifiableMap(stopMap);
        Map<String, TransitLine> lineMap = new TreeMap<>();
        for (TransitLine l : b.lines) {
            lineMap.put(l.id(), l);
        }
        this.lines = Collections.unmodifiableMap(lineMap);
        this.crossings = Collections.unmodifiableMap(new TreeMap<>(crossingMap));
        Map<String, List<Crossing>> byLane = new HashMap<>();
        for (Crossing c : this.crossings.values()) {
            for (Crossing.CrossedLane cl : c.lanes()) {
                byLane.computeIfAbsent(cl.laneId(), k -> new ArrayList<>()).add(c);
            }
        }
        byLane.replaceAll((k, v) -> List.copyOf(v));
        this.crossingsOnLane = byLane;
        this.bikeConnections = Collections.unmodifiableSet(new TreeSet<>(b.bikeConnections));
        List<CrossingSpec> crossingList = new ArrayList<>();
        for (String[] c : b.crossingSpecs) {
            crossingList.add(new CrossingSpec(c[0], c[1], CrossingType.valueOf(c[2]), c[3]));
        }
        this.source = new Source(b.intersectionSpecs, b.roadSpecs, b.movementSpecs, b.places, b.stops, b.lines, crossingList,
                b.bikeConnections, b.autoMovements);
    }

    /** Bauangaben dieses Netzes (für Editor, Generator und Speicherung). */
    public Source source() {
        return source;
    }

    /** Haltestellen von Bus und Straßenbahn (S12), sortiert nach ID. */
    public Map<String, Stop> stops() {
        return stops;
    }

    public Stop stop(String stopId) {
        return lookup(stops, stopId, "Haltestelle");
    }

    /** Linien (S12), sortiert nach ID. */
    public Map<String, TransitLine> lines() {
        return lines;
    }

    /** Markierte Übergänge für Fußgänger (S12), sortiert nach ID. */
    public Map<String, Crossing> crossings() {
        return crossings;
    }

    /** Übergänge, die eine Fahrbahnspur kreuzen. */
    public List<Crossing> crossingsOnLane(String laneId) {
        return crossingsOnLane.getOrDefault(laneId, List.of());
    }

    /** Knoten, an dem Radwege ausdrücklich an die Fahrbahn angeschlossen sind (S12). */
    public boolean isBikeConnection(String intersectionId) {
        return bikeConnections.contains(intersectionId);
    }

    public Set<String> bikeConnections() {
        return bikeConnections;
    }

    public static Builder builder(String id, String name) {
        return new Builder(id, name);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public int revision() {
        return revision;
    }

    /** Alle Knoten, sortiert nach ID. */
    public Map<String, Intersection> intersections() {
        return intersections;
    }

    public Map<String, Road> roads() {
        return roads;
    }

    public Map<String, Lane> lanes() {
        return lanes;
    }

    public Map<String, Movement> movements() {
        return movements;
    }

    public Map<String, Place> places() {
        return places;
    }

    public Intersection intersection(String intersectionId) {
        return lookup(intersections, intersectionId, "Knoten");
    }

    public Road road(String roadId) {
        return lookup(roads, roadId, "Straße");
    }

    public Lane lane(String laneId) {
        return lookup(lanes, laneId, "Spur");
    }

    public Movement movement(String movementId) {
        return lookup(movements, movementId, "Fahrbeziehung");
    }

    public Place place(String placeId) {
        return lookup(places, placeId, "Ort");
    }

    public boolean hasIntersection(String intersectionId) {
        return intersections.containsKey(intersectionId);
    }

    public boolean hasRoad(String roadId) {
        return roads.containsKey(roadId);
    }

    public boolean hasLane(String laneId) {
        return lanes.containsKey(laneId);
    }

    /** Spur oder Fahrbeziehung mit dieser ID. */
    public PathSegment segment(String segmentId) {
        Lane lane = lanes.get(segmentId);
        if (lane != null) {
            return lane;
        }
        return movement(segmentId);
    }

    /** Ausgehende Straßen eines Knotens, sortiert nach ID. */
    public List<Road> outgoingRoads(String intersectionId) {
        return outgoing.getOrDefault(intersectionId, List.of());
    }

    public List<Road> incomingRoads(String intersectionId) {
        return incoming.getOrDefault(intersectionId, List.of());
    }

    /** Fahrbeziehungen, die an einer Spur beginnen, sortiert nach ID. */
    public List<Movement> movementsFromLane(String laneId) {
        return movementsFromLane.getOrDefault(laneId, List.of());
    }

    /** Alle Fahrbeziehungen von einer Straße auf eine andere, sortiert nach ID. */
    public List<Movement> movementsBetween(String fromRoadId, String toRoadId) {
        List<Movement> result = new ArrayList<>();
        for (Lane lane : road(fromRoadId).lanes()) {
            for (Movement m : movementsFromLane(lane.id())) {
                if (m.toLane().road().id().equals(toRoadId)) {
                    result.add(m);
                }
            }
        }
        return result;
    }

    /** IDs der Fahrbeziehungen, die sich mit der gegebenen räumlich schneiden oder zusammenführen. */
    public Set<String> conflictsOf(String movementId) {
        return conflicts.getOrDefault(movementId, Set.of());
    }

    /** Begrenzungsrechteck {minX, minY, maxX, maxY} in Metern. */
    public double[] bounds() {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Intersection i : intersections.values()) {
            minX = Math.min(minX, i.position().x());
            minY = Math.min(minY, i.position().y());
            maxX = Math.max(maxX, i.position().x());
            maxY = Math.max(maxY, i.position().y());
        }
        for (Road r : roads.values()) {
            for (Vec2 p : r.centerline().points()) {
                minX = Math.min(minX, p.x());
                minY = Math.min(minY, p.y());
                maxX = Math.max(maxX, p.x());
                maxY = Math.max(maxY, p.y());
            }
        }
        return new double[] {minX, minY, maxX, maxY};
    }

    private static <T> T lookup(Map<String, T> map, String key, String what) {
        T value = map.get(key);
        if (value == null) {
            throw new IllegalArgumentException(what + " '" + key + "' existiert in dieser Karte nicht.");
        }
        return value;
    }

    /**
     * Baut ein Netz Schritt für Schritt auf. Die Reihenfolge der Aufrufe entspricht den Listen der
     * JSON-Datei; daraus entstehen die Fehlerpfade {@code $.junctions[i]}, {@code $.edges[i]} usw.
     */
    public static final class Builder {

        /** Zuschlag auf die halbe Querschnittsbreite beim automatisch bestimmten Knotenradius. */
        public static final double INTERSECTION_MARGIN_M = 1.5;

        private final String id;
        private final String name;
        private int revision = 1;
        private final List<NodeSpec> intersectionSpecs = new ArrayList<>();
        private final List<RoadSpec> roadSpecs = new ArrayList<>();
        private final List<MovementSpec> movementSpecs = new ArrayList<>();
        private final List<Place> places = new ArrayList<>();
        private final List<Stop> stops = new ArrayList<>();
        private final List<TransitLine> lines = new ArrayList<>();
        private final List<String[]> crossingSpecs = new ArrayList<>();
        private final Set<String> bikeConnections = new TreeSet<>();
        private boolean autoMovements = true;

        private Builder(String id, String name) {
            this.id = id;
            this.name = name == null ? id : name;
        }

        public Builder revision(int value) {
            this.revision = value;
            return this;
        }

        /** Neuer Bauauftrag aus vorhandenen Bauangaben (Editor, Generator, Laden). */
        public static Builder from(String id, String name, int revision, Source source) {
            Builder b = new Builder(id, name).revision(revision);
            b.intersectionSpecs.addAll(source.nodes());
            b.roadSpecs.addAll(source.roads());
            b.movementSpecs.addAll(source.movements());
            b.places.addAll(source.places());
            b.stops.addAll(source.stops());
            b.lines.addAll(source.lines());
            for (CrossingSpec c : source.crossings()) {
                b.crossing(c.id(), c.name(), c.type(), c.footRoadId());
            }
            b.bikeConnections.addAll(source.bikeConnections());
            b.autoMovements = source.autoMovements();
            return b;
        }

        public Builder intersection(String intersectionId, String label, double xM, double yM, IntersectionControl control) {
            intersectionSpecs.add(new NodeSpec(intersectionId, label, xM, yM, control, Double.NaN));
            return this;
        }

        /** Knoten mit ausdrücklich vorgegebenem Radius der Kreuzungsfläche. */
        public Builder intersection(String intersectionId, String label, double xM, double yM,
                                    IntersectionControl control, double radiusM) {
            intersectionSpecs.add(new NodeSpec(intersectionId, label, xM, yM, control, radiusM));
            return this;
        }

        public Builder road(RoadSpec spec) {
            roadSpecs.add(spec);
            return this;
        }

        /** Gerade Straße mit Gegenverkehr; erzeugt die IDs {@code a-b} und {@code b-a}. */
        public Builder twoWayRoad(String a, String b, RoadClass roadClass, int lanesPerDirection) {
            oneWayRoad(a + "-" + b, a, b, roadClass, lanesPerDirection);
            oneWayRoad(b + "-" + a, b, a, roadClass, lanesPerDirection);
            return this;
        }

        public Builder oneWayRoad(String roadId, String from, String to, RoadClass roadClass, int laneCount) {
            List<LaneSpec> laneList = new ArrayList<>();
            for (int i = 0; i < laneCount; i++) {
                laneList.add(new LaneSpec(roadClass.defaultLaneWidthM(), defaultAccess(roadClass)));
            }
            roadSpecs.add(new RoadSpec(roadId, null, from, to, roadClass, null, Double.NaN, laneList));
            return this;
        }

        public Builder movement(String movementId, String fromLane, String toLane) {
            movementSpecs.add(new MovementSpec(movementId, fromLane, toLane));
            return this;
        }

        /** Schaltet die automatische Erzeugung von Fahrbeziehungen aus (z. B. beim Laden einer Datei). */
        public Builder autoMovements(boolean enabled) {
            this.autoMovements = enabled;
            return this;
        }

        public Builder place(Place place) {
            places.add(place);
            return this;
        }

        public Builder stop(Stop stop) {
            stops.add(stop);
            return this;
        }

        public Builder line(TransitLine line) {
            lines.add(line);
            return this;
        }

        /**
         * Markierter Übergang auf dem Gehweg {@code footRoadId} (eine Richtung genügt, die Gegenrichtung
         * gehört dazu). Die gekreuzten Spuren werden beim Bau bestimmt.
         */
        public Builder crossing(String crossingId, String crossingName, CrossingType type, String footRoadId) {
            crossingSpecs.add(new String[] {crossingId, crossingName, type.name(), footRoadId});
            return this;
        }

        /** Radwege und Fahrbahn sind an diesem Knoten für Fahrräder verbunden (ausdrücklicher Anschluss). */
        public Builder bikeConnection(String intersectionId) {
            bikeConnections.add(intersectionId);
            return this;
        }

        private static Set<AccessClass> defaultAccess(RoadClass roadClass) {
            return switch (roadClass) {
                case BIKE_PATH -> EnumSet.of(AccessClass.BICYCLE);
                case FOOT_PATH -> EnumSet.of(AccessClass.PEDESTRIAN);
                case TRACK -> EnumSet.of(AccessClass.TRAM);
                default -> AccessClass.roadDefault();
            };
        }

        /** Prüft den Entwurf vollständig und liefert das unveränderliche Netz. */
        public RoadNetwork build() throws MapValidationException {
            List<MapValidationException.Problem> problems = new ArrayList<>();
            if (!Require.isValidId(id)) {
                problems.add(new MapValidationException.Problem("$.id", "ungültige Karten-ID '" + id + "'"));
            }
            Map<String, NodeSpec> nodeSpecs = new LinkedHashMap<>();
            for (int i = 0; i < intersectionSpecs.size(); i++) {
                NodeSpec s = intersectionSpecs.get(i);
                String nid = s.id();
                String path = "$.junctions[" + i + "]";
                if (!Require.isValidId(nid)) {
                    problems.add(new MapValidationException.Problem(path + ".id", "ungültige ID '" + nid + "'"));
                } else if (nodeSpecs.containsKey(nid)) {
                    problems.add(new MapValidationException.Problem(path + ".id", "doppelte Knoten-ID '" + nid + "'"));
                } else if (!Double.isFinite(s.xM()) || !Double.isFinite(s.yM())) {
                    problems.add(new MapValidationException.Problem(path, "Koordinaten müssen endlich sein"));
                } else {
                    nodeSpecs.put(nid, s);
                }
            }
            Set<String> roadIds = new HashSet<>();
            List<RoadSpec> validRoads = new ArrayList<>();
            List<Polyline> validLines = new ArrayList<>();
            for (int i = 0; i < roadSpecs.size(); i++) {
                RoadSpec r = roadSpecs.get(i);
                String path = "$.edges[" + i + "]";
                boolean ok = true;
                if (!Require.isValidId(r.id())) {
                    problems.add(new MapValidationException.Problem(path + ".id", "ungültige ID '" + r.id() + "'"));
                    ok = false;
                } else if (!roadIds.add(r.id())) {
                    problems.add(new MapValidationException.Problem(path + ".id", "doppelte Kanten-ID '" + r.id() + "'"));
                    ok = false;
                }
                if (!nodeSpecs.containsKey(r.from())) {
                    problems.add(new MapValidationException.Problem(path + ".from", "Wert '" + r.from() + "': Knoten existiert nicht (fehlende Referenz)"));
                    ok = false;
                }
                if (!nodeSpecs.containsKey(r.to())) {
                    problems.add(new MapValidationException.Problem(path + ".to", "Wert '" + r.to() + "': Knoten existiert nicht (fehlende Referenz)"));
                    ok = false;
                }
                if (r.from() != null && r.from().equals(r.to())) {
                    problems.add(new MapValidationException.Problem(path, "Start- und Endknoten sind identisch ('" + r.from() + "')"));
                    ok = false;
                }
                if (r.roadClass() == null) {
                    problems.add(new MapValidationException.Problem(path + ".roadClass", "Straßentyp fehlt"));
                    ok = false;
                }
                if (r.lanes() == null || r.lanes().isEmpty()) {
                    problems.add(new MapValidationException.Problem(path + ".lanes", "mindestens eine Spur erforderlich"));
                    ok = false;
                } else {
                    for (int l = 0; l < r.lanes().size(); l++) {
                        double w = r.lanes().get(l).widthM();
                        if (!Double.isFinite(w) || w <= 0.0) {
                            problems.add(new MapValidationException.Problem(path + ".lanes[" + l + "].widthM", "Spurbreite muss positiv sein"));
                            ok = false;
                        }
                    }
                }
                double limit = r.speedLimitKmh();
                if (!Double.isNaN(limit) && (!Double.isFinite(limit) || limit <= 0 || limit > 200)) {
                    problems.add(new MapValidationException.Problem(path + ".speedLimitKmh", "Tempolimit muss zwischen 0 und 200 km/h liegen"));
                    ok = false;
                }
                if (!ok) {
                    continue;
                }
                Vec2 a = position(nodeSpecs.get(r.from()));
                Vec2 b = position(nodeSpecs.get(r.to()));
                List<Vec2> pts = r.polyline() == null ? List.of(a, b) : r.polyline();
                if (pts.size() < 2) {
                    problems.add(new MapValidationException.Problem(path + ".polylineM", "mindestens zwei Stützpunkte erforderlich"));
                    continue;
                }
                if (pts.get(0).distanceTo(a) > 0.5 || pts.get(pts.size() - 1).distanceTo(b) > 0.5) {
                    problems.add(new MapValidationException.Problem(path + ".polylineM", "Stützpunkte müssen an den Knoten '" + r.from() + "' und '" + r.to() + "' beginnen bzw. enden (Reihenfolge = Fahrtrichtung)"));
                    continue;
                }
                Polyline line;
                try {
                    line = new Polyline(pts);
                } catch (IllegalArgumentException ex) {
                    problems.add(new MapValidationException.Problem(path + ".polylineM", "Länge null"));
                    continue;
                }
                validRoads.add(r);
                validLines.add(line);
            }
            if (!problems.isEmpty()) {
                throw new MapValidationException(problems);
            }

            // Gegenrichtungen erkennen: vertauschte Knoten und umgekehrt gleiche Geometrie.
            Map<String, String> opposite = new HashMap<>();
            for (int i = 0; i < validRoads.size(); i++) {
                for (int j = i + 1; j < validRoads.size(); j++) {
                    RoadSpec ri = validRoads.get(i);
                    RoadSpec rj = validRoads.get(j);
                    if (ri.from().equals(rj.to()) && ri.to().equals(rj.from()) && ri.roadClass().edgeKind() == rj.roadClass().edgeKind()
                            && sameGeometryReversed(validLines.get(i), validLines.get(j))
                            && !opposite.containsKey(ri.id()) && !opposite.containsKey(rj.id())) {
                        opposite.put(ri.id(), rj.id());
                        opposite.put(rj.id(), ri.id());
                    }
                }
            }

            // Knotenradien aus den angeschlossenen Querschnitten bestimmen.
            Map<String, Intersection> nodes = new TreeMap<>();
            for (Map.Entry<String, NodeSpec> e : nodeSpecs.entrySet()) {
                NodeSpec s = e.getValue();
                double radius = s.radiusM();
                if (Double.isNaN(radius)) {
                    radius = autoRadius(e.getKey(), validRoads, opposite);
                }
                nodes.put(e.getKey(), new Intersection(e.getKey(), s.label(), position(s), s.control(), radius));
            }

            Map<String, Road> roads = new TreeMap<>();
            for (int i = 0; i < validRoads.size(); i++) {
                RoadSpec r = validRoads.get(i);
                Polyline line = validLines.get(i);
                double startSetback = nodes.get(r.from()).radiusM();
                double endSetback = nodes.get(r.to()).radiusM();
                if (line.length() - startSetback - endSetback < 1.0) {
                    problems.add(new MapValidationException.Problem("$.edges[" + roadSpecs.indexOf(r) + "]",
                            "Straße '" + r.id() + "' ist nach Abzug der Kreuzungsflächen kürzer als 1 m"));
                    continue;
                }
                double limit = Double.isNaN(r.speedLimitKmh()) ? r.roadClass().defaultLimitKmh() : r.speedLimitKmh();
                roads.put(r.id(), new Road(r.id(), r.name(), r.roadClass(), r.from(), r.to(), line,
                        limit / 3.6, opposite.get(r.id()), r.lanes(), startSetback, endSetback));
            }
            if (!problems.isEmpty()) {
                throw new MapValidationException(problems);
            }
            Map<String, Lane> laneIndex = new HashMap<>();
            for (Road road : roads.values()) {
                for (Lane lane : road.lanes()) {
                    laneIndex.put(lane.id(), lane);
                }
            }

            Map<String, Movement> movements = new TreeMap<>();
            for (int i = 0; i < movementSpecs.size(); i++) {
                MovementSpec m = movementSpecs.get(i);
                String path = "$.movements[" + i + "]";
                Lane from = laneIndex.get(m.fromLane());
                Lane to = laneIndex.get(m.toLane());
                if (!Require.isValidId(m.id())) {
                    problems.add(new MapValidationException.Problem(path + ".id", "ungültige ID '" + m.id() + "'"));
                } else if (movements.containsKey(m.id())) {
                    problems.add(new MapValidationException.Problem(path + ".id", "doppelte Bewegungs-ID '" + m.id() + "'"));
                } else if (from == null) {
                    problems.add(new MapValidationException.Problem(path + ".fromLane", "Wert '" + m.fromLane() + "': Spur existiert nicht"));
                } else if (to == null) {
                    problems.add(new MapValidationException.Problem(path + ".toLane", "Wert '" + m.toLane() + "': Spur existiert nicht"));
                } else if (!from.road().toId().equals(to.road().fromId())) {
                    problems.add(new MapValidationException.Problem(path, "Spur '" + m.fromLane() + "' endet an Knoten '" + from.road().toId()
                            + "', Spur '" + m.toLane() + "' beginnt aber an '" + to.road().fromId() + "'"));
                } else if (from.road().kind() != to.road().kind()) {
                    problems.add(new MapValidationException.Problem(path, "verbindet unterschiedliche Wegarten (" + from.road().kind() + " → " + to.road().kind() + ")"));
                } else {
                    movements.put(m.id(), new Movement(m.id(), from.road().toId(), from, to));
                }
            }
            if (autoMovements) {
                generateMovements(nodes, roads, movements, bikeConnections);
            }
            for (int i = 0; i < places.size(); i++) {
                Place p = places.get(i);
                if (!nodes.containsKey(p.accessIntersectionId())) {
                    problems.add(new MapValidationException.Problem("$.destinations[" + i + "].accessJunction",
                            "Wert '" + p.accessIntersectionId() + "': Zugangsknoten existiert nicht (verwaistes Ziel)"));
                }
            }
            Set<String> placeIds = new HashSet<>();
            for (int i = 0; i < places.size(); i++) {
                if (!placeIds.add(places.get(i).id())) {
                    problems.add(new MapValidationException.Problem("$.destinations[" + i + "].id", "doppelte Orts-ID '" + places.get(i).id() + "'"));
                }
            }
            for (String node : bikeConnections) {
                if (!nodes.containsKey(node)) {
                    problems.add(new MapValidationException.Problem("$.bikeConnections", "Wert '" + node + "': Knoten existiert nicht"));
                }
            }
            Map<String, Place> placeById = new HashMap<>();
            for (Place p : places) {
                placeById.put(p.id(), p);
            }
            TransitValidation.validate(stops, lines, roads, movements, placeById, problems);
            Map<String, Crossing> crossingMap = TransitValidation.crossings(crossingSpecs, roads, problems);
            if (!problems.isEmpty()) {
                throw new MapValidationException(problems);
            }
            return new RoadNetwork(this, nodes, roads, movements, computeConflicts(movements), crossingMap);
        }

        private static Vec2 position(NodeSpec spec) {
            return new Vec2(spec.xM(), spec.yM());
        }

        private static boolean sameGeometryReversed(Polyline a, Polyline b) {
            List<Vec2> pa = a.points();
            List<Vec2> pb = b.points();
            if (pa.size() != pb.size()) {
                return false;
            }
            for (int i = 0; i < pa.size(); i++) {
                if (pa.get(i).distanceTo(pb.get(pb.size() - 1 - i)) > 0.01) {
                    return false;
                }
            }
            return true;
        }

        private static double autoRadius(String nodeId, List<RoadSpec> roads, Map<String, String> opposite) {
            Set<String> neighbours = new TreeSet<>();
            double maxHalfWidth = 0.0;
            for (RoadSpec r : roads) {
                if (r.from().equals(nodeId) || r.to().equals(nodeId)) {
                    neighbours.add(r.from().equals(nodeId) ? r.to() : r.from());
                    double width = 0;
                    for (LaneSpec l : r.lanes()) {
                        width += l.widthM();
                    }
                    // Mit Gegenrichtung liegt die eigene Fahrtrichtung auf einer Seite der Mittellinie.
                    double half = opposite.containsKey(r.id()) ? width : width / 2.0;
                    maxHalfWidth = Math.max(maxHalfWidth, half);
                }
            }
            if (neighbours.size() <= 1) {
                return 0.0;
            }
            if (neighbours.size() == 2) {
                return 1.0;
            }
            return maxHalfWidth + INTERSECTION_MARGIN_M;
        }

        /**
         * Erzeugt Standard-Fahrbeziehungen an jedem Knoten mit mindestens zwei Nachbarn: rechts von
         * Spur 0 und links von der linken Spur jeweils in jede Zielspur (freie Fahrstreifenwahl
         * innerorts als Modellannahme), geradeaus spurtreu mit Zusammenführung bzw. Aufweitung.
         * So hat jede Spur eine Fortsetzung; die passende Spur wählt das Fahrzeug bei der Einfahrt mit
         * Vorausschau auf die übernächste Straße. Wenden nur ausdrücklich.
         */
        private static void generateMovements(Map<String, Intersection> nodes, Map<String, Road> roads, Map<String, Movement> movements,
                                              Set<String> bikeConnections) {
            Set<String> explicitFromLanes = new HashSet<>();
            for (Movement m : movements.values()) {
                explicitFromLanes.add(m.fromLane().id());
            }
            for (Intersection node : nodes.values()) {
                List<Road> in = new ArrayList<>();
                List<Road> out = new ArrayList<>();
                for (Road r : roads.values()) {
                    if (r.toId().equals(node.id())) {
                        in.add(r);
                    }
                    if (r.fromId().equals(node.id())) {
                        out.add(r);
                    }
                }
                Set<String> neighbourIds = new TreeSet<>();
                for (Road r : in) {
                    neighbourIds.add(r.fromId());
                }
                for (Road r : out) {
                    neighbourIds.add(r.toId());
                }
                if (neighbourIds.size() < 2) {
                    continue; // Kartenrand: Fahrten enden hier.
                }
                for (Road rin : in) {
                    if (explicitFromLanes.contains(rin.lane(0).id())) {
                        continue;
                    }
                    for (Road rout : out) {
                        boolean bikeLink = bikeConnections.contains(node.id()) && rin.kind() != rout.kind()
                                && Set.of(rin.kind(), rout.kind()).equals(Set.of(EdgeKind.ROAD, EdgeKind.BIKE_PATH));
                        if ((rin.kind() != rout.kind() && !bikeLink) || rout.id().equals(rin.oppositeRoadId().orElse(""))
                                || rout.toId().equals(rin.fromId())) {
                            continue;
                        }
                        TurnType turn = TurnType.classify(rin.centerline().endHeading(), rout.centerline().startHeading());
                        int nIn = rin.lanes().size();
                        int nOut = rout.lanes().size();
                        switch (turn) {
                            case RIGHT -> {
                                for (int j = 0; j < nOut; j++) {
                                    add(movements, node, rin.lane(0), rout.lane(j));
                                }
                            }
                            case LEFT -> {
                                for (int j = 0; j < nOut; j++) {
                                    add(movements, node, rin.lane(nIn - 1), rout.lane(j));
                                }
                            }
                            case STRAIGHT -> {
                                // spurtreu; bei Verengung führen überzählige Spuren in die linke Zielspur
                                // zusammen, bei Aufweitung öffnet die linke Eingangsspur alle neuen Spuren.
                                for (int i = 0; i < nIn; i++) {
                                    add(movements, node, rin.lane(i), rout.lane(Math.min(i, nOut - 1)));
                                    if (i == nIn - 1) {
                                        for (int j = nIn; j < nOut; j++) {
                                            add(movements, node, rin.lane(i), rout.lane(j));
                                        }
                                    }
                                }
                            }
                            case U_TURN -> { /* nur ausdrücklich */ }
                        }
                    }
                }
            }
        }

        private static void add(Map<String, Movement> movements, Intersection node, Lane from, Lane to) {
            String mid = "m:" + from.id() + ":" + to.id();
            movements.putIfAbsent(mid, new Movement(mid, node.id(), from, to));
        }

        /**
         * Zwei Fahrbeziehungen desselben Knotens stehen im Konflikt, wenn sie in dieselbe Spur münden
         * (Zusammenführung) oder sich ihre Bahnen schneiden. Bewegungen aus derselben Eingangsspur
         * folgen einander und gelten nicht als Konflikt.
         */
        private static Map<String, Set<String>> computeConflicts(Map<String, Movement> movements) {
            Map<String, Set<String>> result = new HashMap<>();
            List<Movement> list = new ArrayList<>(movements.values());
            for (int i = 0; i < list.size(); i++) {
                for (int j = i + 1; j < list.size(); j++) {
                    Movement a = list.get(i);
                    Movement b = list.get(j);
                    if (!a.intersectionId().equals(b.intersectionId()) || a.fromLane() == b.fromLane()) {
                        continue;
                    }
                    boolean merge = a.toLane() == b.toLane();
                    if (merge || a.geometry().intersects(b.geometry(), 0.3)) {
                        result.computeIfAbsent(a.id(), k -> new TreeSet<>()).add(b.id());
                        result.computeIfAbsent(b.id(), k -> new TreeSet<>()).add(a.id());
                    }
                }
            }
            Map<String, Set<String>> frozen = new HashMap<>();
            result.forEach((k, v) -> frozen.put(k, Collections.unmodifiableSet(v)));
            return frozen;
        }
    }
}
