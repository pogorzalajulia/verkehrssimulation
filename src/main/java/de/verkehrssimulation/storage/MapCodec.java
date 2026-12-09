package de.verkehrssimulation.storage;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Stop;
import de.verkehrssimulation.map.TransitLine;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.storage.json.JsonValue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kartendatei {@code kind: "map"} (S14, Abschnitte 8.3 und 8.5). Pflicht sind {@code id}, {@code junctions},
 * {@code edges}, {@code lanes}, {@code movements} und {@code destinations}; Haltestellen, Linien, Übergänge und
 * Radanschlüsse sind optionale Listen. Gelesen wird zuerst in die Bauangaben ({@link RoadNetwork.Source}); erst dann
 * prüft {@link RoadNetwork.Builder#build()} die Karte über denselben Weg wie Editor und Generator. Jeder Befund nennt
 * den Pfad in der Datei, z. B. {@code $.edges[1].to}.
 *
 * <p>Standardwerte für fehlende optionale Felder (Version 1): Name = ID, Revision 1, Regelung {@code NONE},
 * Kreuzungsradius automatisch, Straßentyp nach Kantenart ({@code ROAD} → {@code RESIDENTIAL}), gerader Verlauf,
 * Tempolimit des Straßentyps, Ortsart {@code DESTINATION}, Ortsposition am Zugangsknoten, Kapazität 0 (unbegrenzt),
 * keine automatischen Fahrbeziehungen ({@code autoMovements: false}).</p>
 */
public final class MapCodec {

    private static final RecordMapper MAPPER = new RecordMapper();
    private static final Pattern LANE_PROBLEM = Pattern.compile("^\\$\\.edges\\[(\\d+)\\]\\.lanes\\[(\\d+)\\](.*)$");

    private MapCodec() {
    }

    // ===== Schreiben ====================================================================

    /** Vollständige Kartendatei einschließlich Dateikopf. */
    public static JsonValue.Obj toJson(RoadNetwork network) {
        RoadNetwork.Source s = network.source();
        JsonValue.Builder root = JsonValue.object()
                .put("kind", FileKind.MAP.key())
                .put("schemaVersion", FileKind.SCHEMA_VERSION)
                .put("id", network.id())
                .put("name", network.name())
                .put("revision", network.revision())
                .put("autoMovements", s.autoMovements());
        List<JsonValue> junctions = new ArrayList<>();
        for (RoadNetwork.NodeSpec n : s.nodes()) {
            junctions.add(JsonValue.object().put("id", n.id())
                    .putIf(n.label() != null, "name", n.label() == null ? null : JsonValue.of(n.label()))
                    .put("xM", n.xM()).put("yM", n.yM())
                    .put("control", n.control().name())
                    .putIf(Double.isFinite(n.radiusM()), "radiusM", Double.isFinite(n.radiusM()) ? JsonValue.of(n.radiusM()) : null)
                    .build());
        }
        List<JsonValue> edges = new ArrayList<>();
        List<JsonValue> lanes = new ArrayList<>();
        for (RoadNetwork.RoadSpec r : s.roads()) {
            JsonValue.Builder e = JsonValue.object().put("id", r.id())
                    .put("kind", r.roadClass().edgeKind().name())
                    .put("roadClass", r.roadClass().name());
            if (r.name() != null) {
                e.put("name", r.name());
            }
            e.put("from", r.from()).put("to", r.to());
            if (r.polyline() != null) {
                List<JsonValue> pts = new ArrayList<>();
                for (Vec2 p : r.polyline()) {
                    pts.add(JsonValue.array(List.of(JsonValue.of(p.x()), JsonValue.of(p.y()))));
                }
                e.put("polylineM", JsonValue.array(pts));
            }
            if (Double.isFinite(r.speedLimitKmh())) {
                e.put("speedLimitKmh", r.speedLimitKmh());
            }
            edges.add(e.build());
            for (int i = 0; i < r.lanes().size(); i++) {
                RoadNetwork.LaneSpec l = r.lanes().get(i);
                List<JsonValue> allowed = new ArrayList<>();
                for (AccessClass a : EnumSet.copyOf(l.allowed())) {
                    allowed.add(JsonValue.of(a.name()));
                }
                lanes.add(JsonValue.object().put("id", r.id() + "-" + i).put("edgeId", r.id()).put("index", i)
                        .put("widthM", l.widthM()).put("allowedTypes", JsonValue.array(allowed)).build());
            }
        }
        List<JsonValue> movements = new ArrayList<>();
        for (RoadNetwork.MovementSpec m : s.movements()) {
            movements.add(JsonValue.object().put("id", m.id()).put("fromLane", m.fromLane()).put("toLane", m.toLane()).build());
        }
        List<JsonValue> destinations = new ArrayList<>();
        for (Place p : s.places()) {
            destinations.add(JsonValue.object().put("id", p.id()).put("name", p.name()).put("kind", p.kind().name())
                    .put("accessJunction", p.accessIntersectionId()).put("xM", p.position().x()).put("yM", p.position().y())
                    .put("capacity", p.capacity()).build());
        }
        root.put("junctions", JsonValue.array(junctions))
                .put("edges", JsonValue.array(edges))
                .put("lanes", JsonValue.array(lanes))
                .put("movements", JsonValue.array(movements))
                .put("destinations", JsonValue.array(destinations));
        if (!s.stops().isEmpty()) {
            root.put("stops", MAPPER.write(s.stops(), listOf(Stop.class)));
        }
        if (!s.lines().isEmpty()) {
            root.put("lines", MAPPER.write(s.lines(), listOf(TransitLine.class)));
        }
        if (!s.crossings().isEmpty()) {
            root.put("crossings", MAPPER.write(s.crossings(), listOf(RoadNetwork.CrossingSpec.class)));
        }
        if (!s.bikeConnections().isEmpty()) {
            List<JsonValue> b = new ArrayList<>();
            for (String n : s.bikeConnections()) {
                b.add(JsonValue.of(n));
            }
            root.put("bikeConnections", JsonValue.array(b));
        }
        return root.build();
    }

    // ===== Lesen ========================================================================

    /** Liest und prüft eine Kartendatei (Dateikopf, Format, Verweise, Kartenregeln). */
    public static RoadNetwork fromJson(JsonValue root) throws StorageException {
        return read(root, "$");
    }

    /**
     * Liest eine (ggf. in eine andere Datei eingebettete) Karte; {@code base} ist ihr Pfad im Dokument, z. B.
     * {@code $.scenario.map}.
     */
    public static RoadNetwork read(JsonValue value, String base) throws StorageException {
        Fields f = Fields.of(value, base);
        try {
            FileKind.check(value, FileKind.MAP);
        } catch (StorageException ex) {
            throw rebase(ex, base);
        }
        f.raw("kind");
        f.raw("schemaVersion");
        String id = f.id("id");
        String name = f.optString("name");
        int revision = (int) f.optInteger("revision", 1);
        if (revision < 1) {
            throw Fields.schema(f.path("revision"), "Revision muss mindestens 1 sein");
        }
        boolean auto = f.optBool("autoMovements", false);

        List<RoadNetwork.NodeSpec> nodes = new ArrayList<>();
        Map<String, Vec2> nodePositions = new HashMap<>();
        for (Fields j : f.objects("junctions", true)) {
            String jid = j.string("id");
            double x = j.number("xM");
            double y = j.number("yM");
            nodes.add(new RoadNetwork.NodeSpec(jid, j.optString("name"), x, y,
                    j.optEnum("control", IntersectionControl.class, IntersectionControl.NONE), j.optNumber("radiusM")));
            nodePositions.putIfAbsent(jid, new Vec2(x, y));
            j.done();
        }

        List<Fields> edgeFields = f.objects("edges", true);
        Map<String, Integer> edgeIndex = new LinkedHashMap<>();
        for (int i = 0; i < edgeFields.size(); i++) {
            Fields e = edgeFields.get(i);
            String eid = e.string("id");
            if (edgeIndex.putIfAbsent(eid, i) != null) {
                throw Fields.content(e.path("id"), "doppelte Kanten-ID '" + eid + "'");
            }
        }
        // Spuren den Kanten zuordnen (Pfad in Fehlermeldungen: $.lanes[k])
        List<Fields> laneFields = f.objects("lanes", true);
        Map<Integer, Map<Integer, RoadNetwork.LaneSpec>> lanesByEdge = new HashMap<>();
        Map<String, Integer> laneFileIndex = new HashMap<>();
        for (int k = 0; k < laneFields.size(); k++) {
            Fields l = laneFields.get(k);
            String lid = l.string("id");
            String edgeId = l.string("edgeId");
            Integer ei = edgeIndex.get(edgeId);
            if (ei == null) {
                throw Fields.content(l.path("edgeId"), "Wert '" + edgeId + "': Kante existiert nicht (fehlende Referenz)");
            }
            int index = (int) l.integer("index", 0, 15);
            if (!lid.equals(edgeId + "-" + index)) {
                throw Fields.content(l.path("id"), "Spur-ID '" + lid + "' muss '" + edgeId + "-" + index + "' lauten (Kante-Index)");
            }
            double width = l.number("widthM", 0.5, 10.0, "m");
            List<String> types = l.strings("allowedTypes", true);
            if (types.isEmpty()) {
                throw Fields.schema(l.path("allowedTypes"), "mindestens eine Zulassung erforderlich");
            }
            Set<AccessClass> allowed = EnumSet.noneOf(AccessClass.class);
            for (int t = 0; t < types.size(); t++) {
                AccessClass a = Fields.toEnum(JsonValue.of(types.get(t)), l.path("allowedTypes") + "[" + t + "]", AccessClass.class);
                if (!allowed.add(a)) {
                    throw Fields.schema(l.path("allowedTypes") + "[" + t + "]", "Zulassung " + a + " doppelt");
                }
            }
            l.done();
            Map<Integer, RoadNetwork.LaneSpec> byIndex = lanesByEdge.computeIfAbsent(ei, x -> new java.util.TreeMap<>());
            if (byIndex.put(index, new RoadNetwork.LaneSpec(width, allowed)) != null) {
                throw Fields.content(l.path("index"), "Spur " + index + " der Kante '" + edgeId + "' doppelt");
            }
            laneFileIndex.put(ei + ":" + index, k);
        }

        List<RoadNetwork.RoadSpec> roads = new ArrayList<>();
        for (int i = 0; i < edgeFields.size(); i++) {
            Fields e = edgeFields.get(i);
            String eid = e.string("id");
            EdgeKind kind = e.enumValue("kind", EdgeKind.class);
            RoadClass cls = e.optEnum("roadClass", RoadClass.class, defaultClass(kind));
            if (cls.edgeKind() != kind) {
                throw Fields.content(e.path("roadClass"), "Straßentyp " + cls + " passt nicht zur Kantenart " + kind);
            }
            String from = e.string("from");
            String to = e.string("to");
            List<Vec2> polyline = null;
            if (e.has("polylineM")) {
                polyline = new ArrayList<>();
                List<JsonValue> pts = e.array("polylineM");
                for (int p = 0; p < pts.size(); p++) {
                    String pp = e.path("polylineM") + "[" + p + "]";
                    if (!(pts.get(p) instanceof JsonValue.Arr pair) || pair.items().size() != 2) {
                        throw Fields.schema(pp, "Stützpunkt als [x, y] in Metern erwartet");
                    }
                    polyline.add(new Vec2(Fields.toDouble(pair.items().get(0), pp + "[0]"), Fields.toDouble(pair.items().get(1), pp + "[1]")));
                }
            }
            double limit = e.optNumber("speedLimitKmh");
            String edgeName = e.optString("name");
            e.done();
            Map<Integer, RoadNetwork.LaneSpec> byIndex = lanesByEdge.getOrDefault(i, Map.of());
            if (byIndex.isEmpty()) {
                throw Fields.content(e.path(), "Kante '" + eid + "' hat keine Spur in $.lanes");
            }
            List<RoadNetwork.LaneSpec> laneSpecs = new ArrayList<>();
            for (int l = 0; l < byIndex.size(); l++) {
                if (!byIndex.containsKey(l)) {
                    throw Fields.content(e.path(), "Spuren der Kante '" + eid + "' müssen lückenlos bei 0 beginnen (vorhanden: "
                            + byIndex.keySet() + ")");
                }
                laneSpecs.add(byIndex.get(l));
            }
            roads.add(new RoadNetwork.RoadSpec(eid, edgeName, from, to, cls, polyline, limit, laneSpecs));
        }

        List<RoadNetwork.MovementSpec> movements = new ArrayList<>();
        for (Fields m : f.objects("movements", true)) {
            movements.add(new RoadNetwork.MovementSpec(m.string("id"), m.string("fromLane"), m.string("toLane")));
            m.done();
        }
        List<Place> places = new ArrayList<>();
        for (Fields d : f.objects("destinations", true)) {
            String did = d.string("id");
            String access = d.string("accessJunction");
            Vec2 at = nodePositions.get(access);
            double x = d.has("xM") ? d.number("xM") : at == null ? 0.0 : at.x();
            double y = d.has("yM") ? d.number("yM") : at == null ? 0.0 : at.y();
            if (d.has("xM") != d.has("yM")) {
                throw Fields.schema(d.path(), "xM und yM nur gemeinsam angeben");
            }
            int capacity = (int) d.optInteger("capacity", 0);
            if (capacity < 0 || capacity > 10_000) {
                throw Fields.schema(d.path("capacity"), "Kapazität " + capacity + " liegt außerhalb von 0–10000 (0 = unbegrenzt)");
            }
            try {
                places.add(new Place(did, d.optString("name"), d.optEnum("kind", PlaceKind.class, PlaceKind.DESTINATION), access,
                        new Vec2(x, y), capacity));
            } catch (IllegalArgumentException ex) {
                throw Fields.content(d.path(), ex.getMessage());
            }
            d.done();
        }
        List<Stop> stops = readList(f, "stops", Stop.class);
        List<TransitLine> lines = readList(f, "lines", TransitLine.class);
        List<RoadNetwork.CrossingSpec> crossings = readList(f, "crossings", RoadNetwork.CrossingSpec.class);
        Set<String> bike = new TreeSet<>(f.strings("bikeConnections", false));
        f.done();

        RoadNetwork.Source source = new RoadNetwork.Source(nodes, roads, movements, places, stops, lines, crossings, bike, auto);
        try {
            return RoadNetwork.Builder.from(id, name, revision, source).build();
        } catch (MapValidationException ex) {
            List<MapValidationException.Problem> problems = ex.problems();
            List<String> lines2 = new ArrayList<>();
            String firstPath = null;
            for (MapValidationException.Problem p : problems) {
                String path = rebasePath(filePath(p.path(), laneFileIndex), base);
                if (firstPath == null) {
                    firstPath = path;
                }
                if (lines2.size() < 8) {
                    lines2.add((lines2.isEmpty() ? "" : path + ": ") + p.message());
                }
            }
            String detail = String.join("; ", lines2) + (problems.size() > 8 ? "; … (" + problems.size() + " Befunde)" : "");
            throw new StorageException(StorageException.Kind.CONTENT, null, firstPath, detail);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> readList(Fields f, String name, Class<T> type) throws StorageException {
        if (!f.has(name)) {
            f.optRaw(name);
            return List.of();
        }
        return (List<T>) MAPPER.read(f.raw(name), listOf(type), f.path(name));
    }

    private static RoadClass defaultClass(EdgeKind kind) {
        return switch (kind) {
            case ROAD -> RoadClass.RESIDENTIAL;
            case BIKE_PATH -> RoadClass.BIKE_PATH;
            case FOOT_PATH -> RoadClass.FOOT_PATH;
            case TRACK -> RoadClass.TRACK;
        };
    }

    /** Befund des Kartenbaus auf den Pfad in der Datei umschreiben (Spuren stehen in der Datei in {@code $.lanes}). */
    private static String filePath(String builderPath, Map<String, Integer> laneFileIndex) {
        if (builderPath == null) {
            return "$";
        }
        Matcher m = LANE_PROBLEM.matcher(builderPath);
        if (m.matches()) {
            Integer k = laneFileIndex.get(m.group(1) + ":" + m.group(2));
            if (k != null) {
                return "$.lanes[" + k + "]" + m.group(3);
            }
        }
        if (builderPath.matches("^\\$\\.edges\\[\\d+\\]\\.lanes$")) {
            return builderPath.substring(0, builderPath.length() - ".lanes".length());
        }
        return builderPath;
    }

    private static String rebasePath(String path, String base) {
        return "$".equals(base) || path == null ? path : base + path.substring(1);
    }

    private static StorageException rebase(StorageException ex, String base) {
        return new StorageException(ex.kind(), ex.file(), rebasePath(ex.path(), base), ex.detail());
    }

    static java.lang.reflect.Type listOf(Class<?> element) {
        return new java.lang.reflect.ParameterizedType() {
            @Override
            public java.lang.reflect.Type[] getActualTypeArguments() {
                return new java.lang.reflect.Type[] {element};
            }

            @Override
            public java.lang.reflect.Type getRawType() {
                return List.class;
            }

            @Override
            public java.lang.reflect.Type getOwnerType() {
                return null;
            }
        };
    }
}
