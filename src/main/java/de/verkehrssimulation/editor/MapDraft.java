package de.verkehrssimulation.editor;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Stop;
import de.verkehrssimulation.map.TransitLine;
import de.verkehrssimulation.map.Vec2;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kartenentwurf des Editors (S13, Abschnitt 8.2 und 8.2.1).
 *
 * <p>Ein Entwurf beruht auf einer konkreten Kartenrevision. Jede Bearbeitung (Knoten setzen, gerade oder
 * gebogene Straße verbinden, Spuren ändern, Ziel setzen, löschen) wird sofort über denselben Prüfpfad wie das
 * Laden gebaut ({@link RoadNetwork.Builder#from}). Schlägt die Prüfung fehl, bleibt der letzte gültige Stand
 * erhalten und die Befunde gehen mit Pfad an den Aufrufer ({@link MapValidationException}). Das Ergebnis
 * {@link #build()} trägt die Revision {@code Basis + 1}; übernommen wird es erst durch die Simulation
 * (Vorschau → Prüfung → gemeinsame Übernahme).</p>
 *
 * <p>Löschungen nehmen abhängige Ressourcen ausdrücklich in denselben Vorgang auf und nennen sie im
 * Ergebnis ({@link Removal}): Haltestellen und Linien auf der Straße, Übergänge auf entfernten Gehwegen und
 * Ziele, deren Zugangsknoten keine Straße mehr hat.</p>
 */
public final class MapDraft {

    /** Rasterweite für das Einrasten (m). */
    public static final double GRID_M = 5.0;
    /** Höchste Spurzahl je Richtung im Editor. */
    public static final int MAX_LANES = 4;

    /**
     * Neue Straße zwischen zwei Knoten.
     *
     * @param lanesBackward 0 = Einbahnstraße
     * @param control       Kontrollpunkt einer Kurve oder {@code null} für einen geraden Abschnitt
     */
    public record Street(String from, String to, RoadClass roadClass, int lanesForward, int lanesBackward, Vec2 control,
                         String name) {
    }

    /** Was eine Löschung ausdrücklich mit entfernt (für Vorschau und Protokoll). */
    public record Removal(List<String> roads, List<String> nodes, List<String> stops, List<String> lines, List<String> crossings,
                          List<String> places) {
        public List<String> describe() {
            List<String> out = new ArrayList<>();
            if (!roads.isEmpty()) {
                out.add("Straßen: " + String.join(", ", roads));
            }
            if (!nodes.isEmpty()) {
                out.add("Knoten: " + String.join(", ", nodes));
            }
            if (!lines.isEmpty()) {
                out.add("Linien (werden mit entfernt): " + String.join(", ", lines));
            }
            if (!stops.isEmpty()) {
                out.add("Haltestellen (werden mit entfernt): " + String.join(", ", stops));
            }
            if (!crossings.isEmpty()) {
                out.add("Übergänge (werden mit entfernt): " + String.join(", ", crossings));
            }
            if (!places.isEmpty()) {
                out.add("Ziele ohne Zugang (werden mit entfernt): " + String.join(", ", places));
            }
            return out;
        }
    }

    private final String networkId;
    private final String networkName;
    private final int baseRevision;
    private RoadNetwork.Source state;
    private RoadNetwork preview;
    private final List<String> changes = new ArrayList<>();
    private final Deque<RoadNetwork.Source> undoStates = new ArrayDeque<>();
    private final Deque<Integer> undoChangeCounts = new ArrayDeque<>();
    private RoadNetwork.Source attempted;

    private MapDraft(RoadNetwork base) {
        this.networkId = base.id();
        this.networkName = base.name();
        this.baseRevision = base.revision();
        this.state = base.source();
        this.preview = base;
    }

    /** Entwurf auf Grundlage der übergebenen Revision. */
    public static MapDraft of(RoadNetwork base) {
        return new MapDraft(base);
    }

    public int baseRevision() {
        return baseRevision;
    }

    /** Zuletzt gültiger Stand des Entwurfs (vor der ersten Änderung die Ausgangskarte). */
    public RoadNetwork preview() {
        return preview;
    }

    public RoadNetwork.Source source() {
        return state;
    }

    /** Zuletzt versuchter Stand (auch wenn er abgewiesen wurde) – Grundlage für die Zuordnung von Prüfbefunden. */
    public RoadNetwork.Source attemptedSource() {
        return attempted == null ? state : attempted;
    }

    public boolean changed() {
        return !changes.isEmpty();
    }

    /** Änderungen in Klartext, in Reihenfolge. */
    public List<String> changes() {
        return List.copyOf(changes);
    }

    /** Geprüftes Netz mit Revision {@code Basis + 1}. */
    public RoadNetwork build() throws MapValidationException {
        return RoadNetwork.Builder.from(networkId, networkName, baseRevision + 1, state).build();
    }

    /** Rastet auf {@value #GRID_M} m ein, wenn das Raster eingeschaltet ist; sonst freie Platzierung. */
    public static Vec2 snap(Vec2 p, boolean grid) {
        if (!grid) {
            return new Vec2(Math.round(p.x() * 10.0) / 10.0, Math.round(p.y() * 10.0) / 10.0);
        }
        return new Vec2(Math.round(p.x() / GRID_M) * GRID_M, Math.round(p.y() / GRID_M) * GRID_M);
    }

    // ===== Bearbeitungen ===========================================================================

    /** Neuer Knoten; ID „K1“, „K2“, … (erste freie). */
    public String addNode(Vec2 position, IntersectionControl control) throws MapValidationException {
        String id = freeId("K", nodeIds());
        commit(s -> withNodes(s, append(s.nodes(), new RoadNetwork.NodeSpec(id, "Knoten " + id, position.x(), position.y(),
                control == null ? IntersectionControl.NONE : control, Double.NaN))),
                Units.format("Knoten %s bei (%.1f, %.1f) – %s", id, position.x(), position.y(),
                        (control == null ? IntersectionControl.NONE : control).label()));
        return id;
    }

    /** Regelungsart eines Knotens setzen. */
    public void setControl(String nodeId, IntersectionControl control) throws MapValidationException {
        RoadNetwork.NodeSpec old = node(nodeId);
        commit(s -> withNodes(s, replaceNode(s.nodes(), new RoadNetwork.NodeSpec(old.id(), old.label(), old.xM(), old.yM(), control,
                old.radiusM()))), "Knoten " + nodeId + ": " + control.label());
    }

    /**
     * Verbindet zwei Knoten gerade oder gebogen mit Gegenverkehr ({@code lanesBackward > 0}) oder als
     * Einbahnstraße. Liefert die IDs der neuen gerichteten Straßen.
     */
    public List<String> addStreet(Street street) throws MapValidationException {
        if (street.lanesForward() < 1 || street.lanesForward() > MAX_LANES || street.lanesBackward() < 0
                || street.lanesBackward() > MAX_LANES) {
            throw single("$.edges", "Spuren je Richtung: vorwärts 1–" + MAX_LANES + ", Gegenrichtung 0–" + MAX_LANES);
        }
        Set<String> existing = roadIds();
        String suffix = "";
        for (int n = 2; existing.contains(street.from() + "-" + street.to() + suffix)
                || existing.contains(street.to() + "-" + street.from() + suffix); n++) {
            suffix = "-" + (char) ('a' + n - 2);
        }
        String forwardId = street.from() + "-" + street.to() + suffix;
        String backwardId = street.to() + "-" + street.from() + suffix;
        List<Vec2> line = null;
        RoadNetwork.NodeSpec a = nodeOrNull(street.from());
        RoadNetwork.NodeSpec b = nodeOrNull(street.to());
        if (street.control() != null && a != null && b != null) {
            line = CurveGeometry.quadratic(new Vec2(a.xM(), a.yM()), street.control(), new Vec2(b.xM(), b.yM()));
        }
        List<RoadNetwork.RoadSpec> add = new ArrayList<>();
        add.add(new RoadNetwork.RoadSpec(forwardId, street.name(), street.from(), street.to(), street.roadClass(), line, Double.NaN,
                lanes(street.roadClass(), street.lanesForward())));
        if (street.lanesBackward() > 0) {
            add.add(new RoadNetwork.RoadSpec(backwardId, street.name(), street.to(), street.from(), street.roadClass(),
                    line == null ? null : CurveGeometry.reversed(line), Double.NaN, lanes(street.roadClass(), street.lanesBackward())));
        }
        double length = line == null ? (a == null || b == null ? 0.0 : new Vec2(a.xM(), a.yM()).distanceTo(new Vec2(b.xM(), b.yM())))
                : CurveGeometry.length(line);
        String text = Units.format("%s %s → %s: %s, %.1f m, %d Spur(en)%s", line == null ? "Gerade" : "Kurve", street.from(),
                street.to(), street.roadClass().label(), length, street.lanesForward(),
                street.lanesBackward() == 0 ? " (Einbahnstraße)" : ", Gegenrichtung " + street.lanesBackward() + " Spur(en)");
        commit(s -> upgradeControls(withRoads(s, appendAll(s.roads(), add)), List.of(street.from(), street.to())), text);
        return add.stream().map(RoadNetwork.RoadSpec::id).toList();
    }

    /** Spurzahl einer gerichteten Straße ändern; entfernt werden Spuren von links (höchster Index). */
    public void setLaneCount(String roadId, int count) throws MapValidationException {
        RoadNetwork.RoadSpec old = road(roadId);
        if (count < 1 || count > MAX_LANES) {
            throw single("$.edges", "Spurzahl von " + roadId + " muss zwischen 1 und " + MAX_LANES + " liegen");
        }
        List<RoadNetwork.LaneSpec> lanes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            lanes.add(i < old.lanes().size() ? old.lanes().get(i) : old.lanes().get(0));
        }
        Set<String> removedLanes = new HashSet<>();
        for (int i = count; i < old.lanes().size(); i++) {
            removedLanes.add(roadId + "-" + i);
        }
        RoadNetwork.RoadSpec next = new RoadNetwork.RoadSpec(old.id(), old.name(), old.from(), old.to(), old.roadClass(), old.polyline(),
                old.speedLimitKmh(), lanes);
        commit(s -> {
            List<RoadNetwork.RoadSpec> roads = new ArrayList<>();
            for (RoadNetwork.RoadSpec r : s.roads()) {
                roads.add(r.id().equals(roadId) ? next : r);
            }
            List<RoadNetwork.MovementSpec> moves = new ArrayList<>();
            for (RoadNetwork.MovementSpec m : s.movements()) {
                if (!removedLanes.contains(m.fromLane()) && !removedLanes.contains(m.toLane())) {
                    moves.add(m);
                }
            }
            return new RoadNetwork.Source(s.nodes(), roads, moves, s.places(), s.stops(), s.lines(), s.crossings(), s.bikeConnections(),
                    s.autoMovements());
        }, "Straße " + roadId + ": " + old.lanes().size() + " → " + count + " Spur(en)");
    }

    /** Löscht gerichtete Straßen samt abhängiger Ressourcen (in demselben Vorgang). */
    public Removal removeRoads(Collection<String> roadIds) throws MapValidationException {
        Set<String> remove = new TreeSet<>(roadIds);
        for (String id : remove) {
            road(id);
        }
        return removeInternal(remove, Set.of(), "Löschen " + String.join(", ", remove));
    }

    /** Löscht einen Knoten mit allen angeschlossenen Straßen. */
    public Removal removeNode(String nodeId) throws MapValidationException {
        node(nodeId);
        Set<String> remove = new TreeSet<>();
        for (RoadNetwork.RoadSpec r : state.roads()) {
            if (r.from().equals(nodeId) || r.to().equals(nodeId)) {
                remove.add(r.id());
            }
        }
        return removeInternal(remove, Set.of(nodeId), "Knoten " + nodeId + " löschen");
    }

    /** Neues Ziel am Zugangsknoten; ID „ort-1“, … */
    public String addPlace(String name, PlaceKind kind, String accessNodeId, Vec2 position, int capacity) throws MapValidationException {
        String id = freeId("ort-", placeIds());
        Place place = new Place(id, name == null || name.isBlank() ? kind.label() + " " + id : name, kind, accessNodeId, position, capacity);
        commit(s -> new RoadNetwork.Source(s.nodes(), s.roads(), s.movements(), append(s.places(), place), s.stops(), s.lines(),
                s.crossings(), s.bikeConnections(), s.autoMovements()),
                Units.format("Ziel %s (%s) an %s, Kapazität %s", id, kind.label(), accessNodeId, capacity == 0 ? "unbegrenzt" : capacity));
        return id;
    }

    public void removePlace(String placeId) throws MapValidationException {
        if (!placeIds().contains(placeId)) {
            throw single("$.destinations", "Ziel '" + placeId + "' existiert nicht");
        }
        commit(s -> new RoadNetwork.Source(s.nodes(), s.roads(), s.movements(),
                s.places().stream().filter(p -> !p.id().equals(placeId)).toList(), s.stops(), s.lines(), s.crossings(),
                s.bikeConnections(), s.autoMovements()), "Ziel " + placeId + " löschen");
    }

    /** Letzte Bearbeitung zurücknehmen. */
    public boolean undo() throws MapValidationException {
        if (undoStates.isEmpty()) {
            return false;
        }
        state = undoStates.pop();
        int count = undoChangeCounts.pop();
        while (changes.size() > count) {
            changes.remove(changes.size() - 1);
        }
        preview = RoadNetwork.Builder.from(networkId, networkName, changes.isEmpty() ? baseRevision : baseRevision + 1, state).build();
        return true;
    }

    // ===== intern ===================================================================================

    private Removal removeInternal(Set<String> roads, Set<String> nodes, String text) throws MapValidationException {
        Set<String> removedLanes = new HashSet<>();
        for (String id : roads) {
            if (preview.hasRoad(id)) {
                for (Lane lane : preview.road(id).lanes()) {
                    removedLanes.add(lane.id());
                }
            }
        }
        List<String> stops = new ArrayList<>();
        for (Stop st : state.stops()) {
            if (roads.contains(st.roadId())) {
                stops.add(st.id());
            }
        }
        Set<String> remainingRoadNodes = new HashSet<>();
        for (RoadNetwork.RoadSpec r : state.roads()) {
            if (!roads.contains(r.id())) {
                remainingRoadNodes.add(r.from());
                remainingRoadNodes.add(r.to());
            }
        }
        List<String> places = new ArrayList<>();
        for (Place p : state.places()) {
            if (nodes.contains(p.accessIntersectionId()) || !remainingRoadNodes.contains(p.accessIntersectionId())) {
                places.add(p.id());
            }
        }
        List<String> lines = new ArrayList<>();
        for (TransitLine l : state.lines()) {
            boolean usesRoad = l.roadIds().stream().anyMatch(roads::contains);
            boolean usesStop = l.stops().stream().anyMatch(ls -> stops.contains(ls.stopId()));
            if (usesRoad || usesStop || places.contains(l.terminusPlaceId())) {
                lines.add(l.id());
            }
        }
        Set<String> stillUsed = new HashSet<>();
        for (TransitLine l : state.lines()) {
            if (!lines.contains(l.id())) {
                l.stops().forEach(ls -> stillUsed.add(ls.stopId()));
            }
        }
        for (TransitLine l : state.lines()) {
            if (lines.contains(l.id())) {
                for (TransitLine.LineStop ls : l.stops()) {
                    if (!stillUsed.contains(ls.stopId()) && !stops.contains(ls.stopId())) {
                        stops.add(ls.stopId());
                    }
                }
            }
        }
        List<String> crossings = new ArrayList<>();
        for (RoadNetwork.CrossingSpec c : state.crossings()) {
            boolean footGone = roads.contains(c.footRoadId());
            if (!footGone && preview.crossings().containsKey(c.id())) {
                footGone = preview.crossings().get(c.id()).footRoadIds().stream().anyMatch(roads::contains);
            }
            boolean nothingCrossed = preview.crossings().containsKey(c.id())
                    && preview.crossings().get(c.id()).lanes().stream().allMatch(cl -> removedLanes.contains(cl.laneId()));
            if (footGone || nothingCrossed) {
                crossings.add(c.id());
            }
        }
        Removal removal = new Removal(List.copyOf(roads), List.copyOf(nodes), List.copyOf(stops), List.copyOf(lines),
                List.copyOf(crossings), List.copyOf(places));
        commit(s -> new RoadNetwork.Source(
                s.nodes().stream().filter(n -> !nodes.contains(n.id())).toList(),
                s.roads().stream().filter(r -> !roads.contains(r.id())).toList(),
                s.movements().stream().filter(m -> !removedLanes.contains(m.fromLane()) && !removedLanes.contains(m.toLane())).toList(),
                s.places().stream().filter(p -> !places.contains(p.id())).toList(),
                s.stops().stream().filter(st -> !stops.contains(st.id())).toList(),
                s.lines().stream().filter(l -> !lines.contains(l.id())).toList(),
                s.crossings().stream().filter(c -> !crossings.contains(c.id())).toList(),
                s.bikeConnections().stream().filter(n -> !nodes.contains(n)).collect(java.util.stream.Collectors.toSet()),
                s.autoMovements()), text + (removal.describe().size() > 1 ? " (" + String.join("; ", removal.describe().subList(1,
                removal.describe().size())) + ")" : ""));
        return removal;
    }

    private void commit(UnaryOperator<RoadNetwork.Source> change, String text) throws MapValidationException {
        RoadNetwork.Source next = change.apply(state);
        attempted = next;
        RoadNetwork built = RoadNetwork.Builder.from(networkId, networkName, baseRevision + 1, next).build();
        undoStates.push(state);
        undoChangeCounts.push(changes.size());
        state = next;
        preview = built;
        changes.add(text);
    }

    /** Knoten, die durch eine neue Straße drei oder mehr Nachbarn haben und noch ohne Regelung sind: rechts vor links. */
    private static RoadNetwork.Source upgradeControls(RoadNetwork.Source s, List<String> nodeIds) {
        List<RoadNetwork.NodeSpec> nodes = new ArrayList<>();
        for (RoadNetwork.NodeSpec n : s.nodes()) {
            Set<String> neighbours = new HashSet<>();
            for (RoadNetwork.RoadSpec r : s.roads()) {
                if (r.roadClass().edgeKind() != EdgeKind.ROAD) {
                    continue;
                }
                if (r.from().equals(n.id())) {
                    neighbours.add(r.to());
                } else if (r.to().equals(n.id())) {
                    neighbours.add(r.from());
                }
            }
            if (nodeIds.contains(n.id()) && n.control() == IntersectionControl.NONE && neighbours.size() >= 3) {
                nodes.add(new RoadNetwork.NodeSpec(n.id(), n.label(), n.xM(), n.yM(), IntersectionControl.RIGHT_BEFORE_LEFT, n.radiusM()));
            } else {
                nodes.add(n);
            }
        }
        return withNodes(s, nodes);
    }

    private static List<RoadNetwork.LaneSpec> lanes(RoadClass roadClass, int count) {
        Set<AccessClass> access = switch (roadClass) {
            case BIKE_PATH -> EnumSet.of(AccessClass.BICYCLE);
            case FOOT_PATH -> EnumSet.of(AccessClass.PEDESTRIAN);
            case TRACK -> EnumSet.of(AccessClass.TRAM);
            default -> AccessClass.roadDefault();
        };
        List<RoadNetwork.LaneSpec> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new RoadNetwork.LaneSpec(roadClass.defaultLaneWidthM(), access));
        }
        return list;
    }

    private static RoadNetwork.Source withNodes(RoadNetwork.Source s, List<RoadNetwork.NodeSpec> nodes) {
        return new RoadNetwork.Source(nodes, s.roads(), s.movements(), s.places(), s.stops(), s.lines(), s.crossings(),
                s.bikeConnections(), s.autoMovements());
    }

    private static RoadNetwork.Source withRoads(RoadNetwork.Source s, List<RoadNetwork.RoadSpec> roads) {
        return new RoadNetwork.Source(s.nodes(), roads, s.movements(), s.places(), s.stops(), s.lines(), s.crossings(),
                s.bikeConnections(), s.autoMovements());
    }

    private static List<RoadNetwork.NodeSpec> replaceNode(List<RoadNetwork.NodeSpec> nodes, RoadNetwork.NodeSpec next) {
        List<RoadNetwork.NodeSpec> out = new ArrayList<>();
        for (RoadNetwork.NodeSpec n : nodes) {
            out.add(n.id().equals(next.id()) ? next : n);
        }
        return out;
    }

    private static <T> List<T> append(List<T> list, T item) {
        List<T> out = new ArrayList<>(list);
        out.add(item);
        return out;
    }

    private static <T> List<T> appendAll(List<T> list, List<T> items) {
        List<T> out = new ArrayList<>(list);
        out.addAll(items);
        return out;
    }

    private Set<String> nodeIds() {
        Set<String> ids = new LinkedHashSet<>();
        state.nodes().forEach(n -> ids.add(n.id()));
        return ids;
    }

    private Set<String> roadIds() {
        Set<String> ids = new LinkedHashSet<>();
        state.roads().forEach(r -> ids.add(r.id()));
        return ids;
    }

    private Set<String> placeIds() {
        Set<String> ids = new LinkedHashSet<>();
        state.places().forEach(p -> ids.add(p.id()));
        return ids;
    }

    private static String freeId(String prefix, Set<String> taken) {
        for (int i = 1; ; i++) {
            if (!taken.contains(prefix + i)) {
                return prefix + i;
            }
        }
    }

    private RoadNetwork.NodeSpec nodeOrNull(String id) {
        for (RoadNetwork.NodeSpec n : state.nodes()) {
            if (n.id().equals(id)) {
                return n;
            }
        }
        return null;
    }

    private RoadNetwork.NodeSpec node(String id) throws MapValidationException {
        RoadNetwork.NodeSpec n = nodeOrNull(id);
        if (n == null) {
            throw single("$.junctions", "Knoten '" + id + "' existiert nicht");
        }
        return n;
    }

    private RoadNetwork.RoadSpec road(String id) throws MapValidationException {
        for (RoadNetwork.RoadSpec r : state.roads()) {
            if (r.id().equals(id)) {
                return r;
            }
        }
        throw single("$.edges", "Straße '" + id + "' existiert nicht");
    }

    private static MapValidationException single(String path, String message) {
        return new MapValidationException(List.of(new MapValidationException.Problem(path, message)));
    }

    private static final Pattern INDEXED = Pattern.compile("\\$\\.(junctions|edges|destinations|stops|lines|crossings)\\[(\\d+)]");

    /**
     * Betroffenes Objekt eines Prüfbefunds („$.edges[3].to“ → ID der vierten Straße), damit der Editor die
     * Meldung am Objekt zeigen kann; {@code null}, wenn der Pfad kein einzelnes Objekt nennt.
     */
    public static String objectAt(RoadNetwork.Source source, String path) {
        Matcher m = INDEXED.matcher(path);
        if (!m.find()) {
            return null;
        }
        int i = Integer.parseInt(m.group(2));
        return switch (m.group(1)) {
            case "junctions" -> i < source.nodes().size() ? source.nodes().get(i).id() : null;
            case "edges" -> i < source.roads().size() ? source.roads().get(i).id() : null;
            case "destinations" -> i < source.places().size() ? source.places().get(i).id() : null;
            case "stops" -> i < source.stops().size() ? source.stops().get(i).id() : null;
            case "lines" -> i < source.lines().size() ? source.lines().get(i).id() : null;
            default -> i < source.crossings().size() ? source.crossings().get(i).id() : null;
        };
    }

    /** Gerichtete Straßen, die zu einem Knotenpaar gehören (beide Richtungen, Reihenfolge nach ID). */
    public List<String> roadsBetween(String a, String b) {
        List<String> ids = new ArrayList<>();
        for (Road r : preview.roads().values()) {
            if ((r.fromId().equals(a) && r.toId().equals(b)) || (r.fromId().equals(b) && r.toId().equals(a))) {
                ids.add(r.id());
            }
        }
        return ids;
    }
}
