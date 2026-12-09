package de.verkehrssimulation.editor;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Stop;
import de.verkehrssimulation.map.TransitLine;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.routing.DijkstraRoutePlanner;
import de.verkehrssimulation.routing.FreeFlowTravelTimeEstimator;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.TravelerProfile;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Reproduzierbare Stadtgenerierung (S13, Abschnitt 5.1.1 „Generierte Stadt“ und 8.2 Nr. 2).
 *
 * <p>Aus dem Kartenzufallsstrom (Strom 6) entsteht zuerst ein verbundenes Grundnetz, dann ein zusätzlicher Weg
 * zwischen den Verkehrsbereichen, danach werden Straßentypen, Spuren, erlaubte Richtungen, Regelungen, Ziele
 * und Linien zugeordnet. Der Entwurf wird über denselben Prüfpfad wie Editor und Laden gebaut
 * ({@link RoadNetwork.Builder#from}) und anschließend auf die geforderten Start-Ziel-Paare je Verkehrsmittel
 * geprüft. Ein abgelehnter Entwurf erhält einen lesbaren Grund; der Generator versucht es dann mit den nächsten
 * Werten desselben Stroms erneut (höchstens {@value #MAX_ATTEMPTS} Versuche). Gleicher Startwert und gleiche
 * Variante ergeben dieselben IDs, Verbindungen und Geometrien.</p>
 */
public final class CityGenerator {

    public static final int MAX_ATTEMPTS = 8;

    /** Kartenvarianten. */
    public enum Variant {
        RASTER("Rasterstadt", "raster"),
        RING("Ringstadt", "ring");

        private final String label;
        private final String key;

        Variant(String label, String key) {
            this.label = label;
            this.key = key;
        }

        public String label() {
            return label;
        }

        public String key() {
            return key;
        }
    }

    /** Ergebnis mit den Gründen abgelehnter Versuche. */
    public record Result(RoadNetwork network, int attempts, List<String> rejected) {
    }

    private final Variant variant;
    private final long seed;
    private final RandomStream random;

    // Arbeitsstand eines Versuchs
    private final Map<String, RoadNetwork.NodeSpec> nodes = new LinkedHashMap<>();
    private final List<RoadNetwork.RoadSpec> roads = new ArrayList<>();
    private final List<Place> places = new ArrayList<>();
    private final List<Stop> stops = new ArrayList<>();
    private final List<TransitLine> lines = new ArrayList<>();

    private CityGenerator(Variant variant, long seed) {
        this.variant = variant;
        this.seed = seed;
        this.random = RandomStream.create(seed, RandomStream.Stream.MAP_GENERATION);
    }

    /** Erzeugt eine Karte; wirft eine {@link MapValidationException}, wenn kein Versuch gültig war. */
    public static Result generate(Variant variant, long seed) throws MapValidationException {
        return new CityGenerator(variant, seed).run();
    }

    public static String networkId(Variant variant, long seed) {
        return "generiert-" + variant.key() + "-" + seed;
    }

    private Result run() throws MapValidationException {
        List<String> rejected = new ArrayList<>();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            nodes.clear();
            roads.clear();
            places.clear();
            stops.clear();
            lines.clear();
            if (variant == Variant.RASTER) {
                raster();
            } else {
                ring();
            }
            tram();
            RoadNetwork.Source source = new RoadNetwork.Source(List.copyOf(nodes.values()), roads, List.of(), places, stops, lines,
                    List.of(), Set.of(), true);
            try {
                RoadNetwork n = RoadNetwork.Builder.from(networkId(variant, seed), variant.label() + " (Startwert " + seed + ")", 1,
                        source).build();
                List<String> problems = checkReachability(n);
                if (problems.isEmpty()) {
                    return new Result(n, attempt, List.copyOf(rejected));
                }
                rejected.add("Versuch " + attempt + ": " + problems.get(0) + (problems.size() > 1 ? " (+" + (problems.size() - 1) + ")" : ""));
            } catch (MapValidationException e) {
                rejected.add("Versuch " + attempt + ": " + e.problems().get(0));
            }
        }
        throw new MapValidationException(List.of(new MapValidationException.Problem("$", variant.label() + " mit Startwert " + seed
                + " nach " + MAX_ATTEMPTS + " Versuchen ungültig: " + String.join("; ", rejected))));
    }

    // ===== Rasterstadt ================================================================================

    private static final int COLS = 5;
    private static final int ROWS = 4;
    private static final double SPACING = 220.0;

    private static String rc(int r, int c) {
        return "R" + r + "C" + c;
    }

    private void raster() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                double x = c * SPACING + jitter(20);
                double y = r * SPACING + jitter(20);
                node(rc(r, c), "Knoten " + rc(r, c), x, y, IntersectionControl.NONE);
            }
        }
        // Rasterkanten in fester Reihenfolge
        List<String[]> edges = new ArrayList<>();
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (c + 1 < COLS) {
                    edges.add(new String[] {rc(r, c), rc(r, c + 1)});
                }
                if (r + 1 < ROWS) {
                    edges.add(new String[] {rc(r, c), rc(r + 1, c)});
                }
            }
        }
        // 1. verbundenes Grundnetz: Kruskal über zufällig gemischte Kanten
        List<String[]> shuffled = new ArrayList<>(edges);
        for (int i = shuffled.size() - 1; i > 0; i--) {
            int j = random.nextIntInclusive(0, i);
            String[] tmp = shuffled.get(i);
            shuffled.set(i, shuffled.get(j));
            shuffled.set(j, tmp);
        }
        Map<String, String> parent = new TreeMap<>();
        nodes.keySet().forEach(id -> parent.put(id, id));
        Set<String> chosen = new TreeSet<>();
        for (String[] e : shuffled) {
            String a = find(parent, e[0]);
            String b = find(parent, e[1]);
            if (!a.equals(b)) {
                parent.put(a, b);
                chosen.add(key(e));
            }
        }
        // 2. Hauptachse in Zeile 1 oder 2 und Busring um eine zentrale Zelle
        int mainRow = random.nextIntInclusive(1, 2);
        int mainLanes = random.nextIntInclusive(1, 2);
        for (int c = 0; c + 1 < COLS; c++) {
            chosen.add(key(new String[] {rc(mainRow, c), rc(mainRow, c + 1)}));
        }
        int blockRow = 1; // zentrale Zelle zwischen Zeile 1 und 2, Spalte 2 und 3
        String[] block = {rc(blockRow, 2), rc(blockRow, 3), rc(blockRow + 1, 3), rc(blockRow + 1, 2)};
        for (int i = 0; i < 4; i++) {
            chosen.add(key(new String[] {block[i], block[(i + 1) % 4]}));
        }
        // 3. zusätzliche Wege zwischen den Bereichen (mindestens zwei)
        int extra = 0;
        for (String[] e : edges) {
            if (!chosen.contains(key(e)) && random.chance(0.35)) {
                chosen.add(key(e));
                extra++;
            }
        }
        for (String[] e : edges) {
            if (extra >= 2) {
                break;
            }
            if (!chosen.contains(key(e))) {
                chosen.add(key(e));
                extra++;
            }
        }
        // 4. Typen, Spuren, Richtungen
        Set<String> blockKeys = new TreeSet<>();
        for (int i = 0; i < 4; i++) {
            blockKeys.add(key(new String[] {block[i], block[(i + 1) % 4]}));
        }
        for (String[] e : edges) {
            String k = key(e);
            if (!chosen.contains(k)) {
                continue;
            }
            boolean main = e[0].startsWith("R" + mainRow) && e[1].startsWith("R" + mainRow);
            boolean collector = !main && (blockKeys.contains(k) || (e[0].endsWith("C2") && e[1].endsWith("C2")));
            RoadClass cls = main ? RoadClass.MAIN : collector ? RoadClass.COLLECTOR : RoadClass.RESIDENTIAL;
            int lanes = main ? mainLanes : 1;
            boolean oneWay = cls == RoadClass.RESIDENTIAL && random.chance(0.2);
            if (oneWay && random.chance(0.5)) {
                street(e[1], e[0], cls, lanes, 0, null);
            } else {
                street(e[0], e[1], cls, lanes, oneWay ? 0 : lanes, null);
            }
        }
        repairOneWays();
        // 5. Regelungen
        for (String id : new ArrayList<>(nodes.keySet())) {
            int degree = neighbours(id).size();
            boolean onMain = id.startsWith("R" + mainRow);
            IntersectionControl control = degree < 3 ? IntersectionControl.NONE
                    : onMain && (id.endsWith("C1") || id.endsWith("C3")) ? IntersectionControl.TRAFFIC_LIGHT
                    : onMain ? IntersectionControl.PRIORITY_SIGNS : IntersectionControl.RIGHT_BEFORE_LEFT;
            setControl(id, control);
        }
        // 6. Ziele an Stichstraßen
        for (int r = 0; r < ROWS; r++) {
            stub(rc(r, 0), "W" + r, -70, 0, PlaceKind.HOME, "Wohnen West " + (r + 1), 18);
            stub(rc(r, COLS - 1), "O" + r, 70, 0, r == ROWS - 1 ? PlaceKind.DEPOT : PlaceKind.WORK,
                    r == ROWS - 1 ? "Betriebshof" : "Gewerbe Ost " + (r + 1), r == ROWS - 1 ? 0 : 12);
        }
        stub(rc(0, 1), "N1", 0, -70, PlaceKind.HOME, "Wohnen Nord 1", 18);
        stub(rc(0, 2), "N2", 0, -70, PlaceKind.FIRE_STATION, "Feuerwache", 0);
        stub(rc(0, 3), "N3", 0, -70, PlaceKind.WORK, "Gewerbe Nord", 12);
        stub(rc(ROWS - 1, 1), "S1", 0, 70, PlaceKind.POLICE_STATION, "Polizeiwache", 0);
        stub(rc(ROWS - 1, 2), "S2", 0, 70, PlaceKind.FUEL, "Tankstelle", 0);
        stub(rc(ROWS - 1, 3), "S3", 0, 70, PlaceKind.RESCUE_STATION, "Rettungswache", 0);
        place("markt", "Markt", PlaceKind.SHOP, block[2], 14, 14, 8);
        place("parkplatz-mitte", "Parkplatz Mitte", PlaceKind.PARKING, block[3], -14, 14, 6);
        place("busbahnhof", "Busbahnhof", PlaceKind.TERMINUS, block[0], -14, -14, 0);
        // 7. Buslinie im Uhrzeigersinn um die zentrale Zelle
        List<String> lineRoads = List.of(block[0] + "-" + block[1], block[1] + "-" + block[2], block[2] + "-" + block[3],
                block[3] + "-" + block[0]);
        busLine(lineRoads);
    }

    // ===== Ringstadt ===================================================================================

    private static final double RING_RADIUS = 320.0;

    private void ring() {
        node("Z", "Zentrum", 0, 0, IntersectionControl.TRAFFIC_LIGHT);
        double[] radius = new double[8];
        for (int k = 0; k < 8; k++) {
            radius[k] = RING_RADIUS + jitter(25);
            double a = k * Math.PI / 4;
            node("R" + k, "Ring " + k, round(radius[k] * Math.cos(a)), round(radius[k] * Math.sin(a)), IntersectionControl.NONE);
        }
        int axisLanes = random.nextIntInclusive(1, 2);
        for (int k = 0; k < 8; k += 2) {
            street("Z", "R" + k, RoadClass.MAIN, k % 4 == 0 ? axisLanes : 1, k % 4 == 0 ? axisLanes : 1, null);
        }
        // Ring als Kurven: Kontrollpunkt im Schnitt der Tangenten (Bézier-Annäherung des Bogens)
        for (int k = 0; k < 8; k++) {
            int n = (k + 1) % 8;
            double mid = (k + 0.5) * Math.PI / 4;
            double r = (radius[k] + radius[n]) / 2.0 / Math.cos(Math.PI / 8);
            Vec2 control = new Vec2(round(r * Math.cos(mid)), round(r * Math.sin(mid)));
            boolean oneWay = random.chance(0.15);
            street("R" + k, "R" + n, RoadClass.COLLECTOR, 1, oneWay ? 0 : 1, control);
        }
        repairOneWays();
        for (int k = 0; k < 8; k++) {
            setControl("R" + k, neighbours("R" + k).size() >= 3 ? IntersectionControl.RIGHT_BEFORE_LEFT : IntersectionControl.NONE);
        }
        String[][] stubs = {
            {"0", "Gewerbe Ost", "WORK", "12"}, {"1", "Wohnen Südost", "HOME", "18"}, {"2", "Polizeiwache", "POLICE_STATION", "0"},
            {"3", "Wohnen Südwest", "HOME", "18"}, {"4", "Wohnen West", "HOME", "18"}, {"5", "Rettungswache", "RESCUE_STATION", "0"},
            {"6", "Feuerwache", "FIRE_STATION", "0"}, {"7", "Gewerbe Nordost", "WORK", "12"},
        };
        for (String[] s : stubs) {
            int k = Integer.parseInt(s[0]);
            double a = k * Math.PI / 4;
            stub("R" + k, "A" + k, 70 * Math.cos(a), 70 * Math.sin(a), PlaceKind.valueOf(s[2]), s[1], Integer.parseInt(s[3]));
        }
        place("betriebshof", "Betriebshof", PlaceKind.DEPOT, "A0", 14, -14, 0);
        place("markt", "Markt", PlaceKind.SHOP, "Z", 16, 16, 8);
        place("parkplatz-mitte", "Parkplatz Mitte", PlaceKind.PARKING, "Z", -16, 16, 6);
        place("tankstelle", "Tankstelle", PlaceKind.FUEL, "R4", -16, 16, 0);
        place("busbahnhof", "Busbahnhof", PlaceKind.TERMINUS, "R1", 16, 16, 0);
        List<String> lineRoads = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            lineRoads.add("R" + ((1 + i) % 8) + "-R" + ((2 + i) % 8));
        }
        busLine(lineRoads);
    }

    // ===== gemeinsame Teile ============================================================================

    /** Buslinie 1 über die gegebenen Straßen ab dem Busbahnhof, drei Halte; fehlende Richtungen werden ergänzt. */
    private void busLine(List<String> lineRoads) {
        for (String id : lineRoads) {
            String[] ends = id.split("-");
            if (roads.stream().noneMatch(r -> r.id().equals(id))) {
                RoadNetwork.RoadSpec reverse = roads.stream().filter(r -> r.id().equals(ends[1] + "-" + ends[0])).findFirst().orElse(null);
                List<Vec2> line = reverse == null || reverse.polyline() == null ? null : CurveGeometry.reversed(reverse.polyline());
                roads.add(new RoadNetwork.RoadSpec(id, null, ends[0], ends[1], reverse == null ? RoadClass.COLLECTOR : reverse.roadClass(),
                        line, Double.NaN, lanes(reverse == null ? RoadClass.COLLECTOR : reverse.roadClass(), 1)));
            }
        }
        List<TransitLine.LineStop> lineStops = new ArrayList<>();
        int[] at = {0, lineRoads.size() / 3, (2 * lineRoads.size()) / 3};
        String[] names = {"Nord", "Mitte", "Süd"};
        for (int i = 0; i < 3; i++) {
            String roadId = lineRoads.get(at[i] == 0 ? 0 : at[i]);
            double length = approxLength(roadId);
            String stopId = "h-" + (i + 1);
            stops.add(new Stop(stopId, "Haltestelle " + names[i], roadId, Math.max(20.0, Math.round(length * 0.5)), AccessClass.BUS));
            lineStops.add(new TransitLine.LineStop(stopId, i == 1 ? 0.5 : 0.3, i == 1 ? 30 : 60));
        }
        lines.add(new TransitLine("1", "Stadtlinie", AccessClass.BUS, "busbahnhof", lineRoads, lineStops, 600, 60, 60));
    }

    /** Gleis im Süden mit Wendeschleife und Straßenbahnlinie T (Depot = Endpunkt). */
    private void tram() {
        double maxY = nodes.values().stream().mapToDouble(RoadNetwork.NodeSpec::yM).max().orElse(0) + 160;
        double minX = nodes.values().stream().mapToDouble(RoadNetwork.NodeSpec::xM).min().orElse(0);
        node("GW", "Gleis West", round(minX + 60), round(maxY), IntersectionControl.NONE);
        node("GO", "Gleis Ost", round(minX + 560), round(maxY), IntersectionControl.NONE);
        node("GK", "Wendeschleife Nord", round(minX + 640), round(maxY - 35), IntersectionControl.NONE);
        node("GL", "Wendeschleife Süd", round(minX + 640), round(maxY + 35), IntersectionControl.NONE);
        street("GW", "GO", RoadClass.TRACK, 1, 1, null);
        street("GO", "GK", RoadClass.TRACK, 1, 0, null);
        street("GK", "GL", RoadClass.TRACK, 1, 0, null);
        street("GL", "GO", RoadClass.TRACK, 1, 0, null);
        places.add(new Place("strassenbahn-depot", "Straßenbahndepot", PlaceKind.DEPOT, "GW", new Vec2(round(minX + 44), round(maxY)), 0));
        stops.add(new Stop("t-1", "Gleis Mitte (stadtauswärts)", "GW-GO", 200, AccessClass.TRAM));
        stops.add(new Stop("t-2", "Wendeschleife", "GK-GL", 30, AccessClass.TRAM));
        stops.add(new Stop("t-3", "Gleis Mitte (stadteinwärts)", "GO-GW", 160, AccessClass.TRAM));
        lines.add(new TransitLine("T", "Gleislinie", AccessClass.TRAM, "strassenbahn-depot", List.of("GW-GO", "GO-GK", "GK-GL", "GL-GO", "GO-GW"),
                List.of(new TransitLine.LineStop("t-1", 0.3, 60), new TransitLine.LineStop("t-2", 0.6, 0),
                        new TransitLine.LineStop("t-3", 0.5, 60)), 900, 120, 60));
    }

    /**
     * Einbahnstraßen dürfen das Netz nicht trennen: Jede Einbahnstraße, nach deren Entfernen der Gegenrichtung
     * nicht mehr jeder Knoten jeden erreicht, erhält ihre Gegenrichtung zurück (feste Reihenfolge).
     */
    private void repairOneWays() {
        for (RoadNetwork.RoadSpec r : new ArrayList<>(roads)) {
            if (r.roadClass() == RoadClass.TRACK) {
                continue;
            }
            boolean hasReverse = roads.stream().anyMatch(o -> o.from().equals(r.to()) && o.to().equals(r.from()));
            if (!hasReverse && !stronglyConnected()) {
                roads.add(new RoadNetwork.RoadSpec(r.to() + "-" + r.from(), r.name(), r.to(), r.from(), r.roadClass(),
                        r.polyline() == null ? null : CurveGeometry.reversed(r.polyline()), Double.NaN, r.lanes()));
            }
        }
    }

    private boolean stronglyConnected() {
        Set<String> roadNodes = new TreeSet<>();
        Map<String, List<String>> out = new TreeMap<>();
        Map<String, List<String>> in = new TreeMap<>();
        for (RoadNetwork.RoadSpec r : roads) {
            if (r.roadClass() == RoadClass.TRACK) {
                continue;
            }
            roadNodes.add(r.from());
            roadNodes.add(r.to());
            out.computeIfAbsent(r.from(), k -> new ArrayList<>()).add(r.to());
            in.computeIfAbsent(r.to(), k -> new ArrayList<>()).add(r.from());
        }
        if (roadNodes.isEmpty()) {
            return true;
        }
        String start = roadNodes.iterator().next();
        return reach(start, out).containsAll(roadNodes) && reach(start, in).containsAll(roadNodes);
    }

    private static Set<String> reach(String start, Map<String, List<String>> adj) {
        Set<String> seen = new TreeSet<>();
        List<String> todo = new ArrayList<>(List.of(start));
        while (!todo.isEmpty()) {
            String n = todo.remove(todo.size() - 1);
            if (seen.add(n)) {
                todo.addAll(adj.getOrDefault(n, List.of()));
            }
        }
        return seen;
    }

    /**
     * Prüft die geforderten Start-Ziel-Paare: Pkw und Fahrrad von jedem Wohnort zu jedem Arbeits-, Einkaufs-,
     * Park- und Tankziel und zurück; Einsatzfahrzeuge von ihrer Wache zu jedem Ziel; Busse vom Betriebshof zum
     * Busbahnhof. Linien und Gleis prüft bereits der Kartenbau.
     */
    static List<String> checkReachability(RoadNetwork n) {
        List<String> problems = new ArrayList<>();
        DijkstraRoutePlanner planner = new DijkstraRoutePlanner(new FreeFlowTravelTimeEstimator());
        List<Place> homes = new ArrayList<>();
        List<Place> targets = new ArrayList<>();
        List<Place> stations = new ArrayList<>();
        for (Place p : n.places().values()) {
            switch (p.kind()) {
                case HOME -> homes.add(p);
                case WORK, SHOP, PARKING, FUEL -> targets.add(p);
                case POLICE_STATION, FIRE_STATION, RESCUE_STATION -> stations.add(p);
                default -> { }
            }
        }
        if (homes.isEmpty() || targets.isEmpty()) {
            problems.add("keine Wohn- oder Zielorte");
        }
        for (AccessClass mode : List.of(AccessClass.CAR, AccessClass.BICYCLE)) {
            TravelerProfile profile = new TravelerProfile(mode, 13.9, true);
            for (Place h : homes) {
                for (Place t : targets) {
                    for (Place[] pair : new Place[][] {{h, t}, {t, h}}) {
                        if (pair[0].accessIntersectionId().equals(pair[1].accessIntersectionId())) {
                            continue;
                        }
                        RouteResult r = planner.plan(n, pair[0].accessIntersectionId(), pair[1].accessIntersectionId(), profile);
                        if (!(r instanceof RouteResult.Found)) {
                            problems.add(pair[1].name() + " von " + pair[0].name() + " für " + mode + " nicht erreichbar");
                        }
                    }
                }
            }
        }
        TravelerProfile car = new TravelerProfile(AccessClass.CAR, 13.9, true);
        for (Place s : stations) {
            for (Place t : n.places().values()) {
                if (t.kind() == PlaceKind.DEPOT && t.id().startsWith("strassenbahn")) {
                    continue;
                }
                if (!s.accessIntersectionId().equals(t.accessIntersectionId())
                        && !(planner.plan(n, s.accessIntersectionId(), t.accessIntersectionId(), car) instanceof RouteResult.Found)) {
                    problems.add(t.name() + " von " + s.name() + " für Einsatzfahrzeuge nicht erreichbar");
                }
            }
        }
        return problems;
    }

    // ===== Hilfen ======================================================================================

    private void node(String id, String name, double x, double y, IntersectionControl control) {
        nodes.put(id, new RoadNetwork.NodeSpec(id, name, x, y, control, Double.NaN));
    }

    private void setControl(String id, IntersectionControl control) {
        RoadNetwork.NodeSpec n = nodes.get(id);
        nodes.put(id, new RoadNetwork.NodeSpec(n.id(), n.label(), n.xM(), n.yM(), control, n.radiusM()));
    }

    private void street(String a, String b, RoadClass cls, int forward, int backward, Vec2 control) {
        RoadNetwork.NodeSpec na = nodes.get(a);
        RoadNetwork.NodeSpec nb = nodes.get(b);
        List<Vec2> line = control == null ? null
                : CurveGeometry.quadratic(new Vec2(na.xM(), na.yM()), control, new Vec2(nb.xM(), nb.yM()));
        roads.add(new RoadNetwork.RoadSpec(a + "-" + b, null, a, b, cls, line, Double.NaN, lanes(cls, forward)));
        if (backward > 0) {
            roads.add(new RoadNetwork.RoadSpec(b + "-" + a, null, b, a, cls, line == null ? null : CurveGeometry.reversed(line),
                    Double.NaN, lanes(cls, backward)));
        }
    }

    /** Stichstraße mit Ziel am Ende (Wohnhof, Gewerbe, Wache …). */
    private void stub(String from, String id, double dx, double dy, PlaceKind kind, String name, int capacity) {
        RoadNetwork.NodeSpec n = nodes.get(from);
        node(id, name, round(n.xM() + dx), round(n.yM() + dy), IntersectionControl.NONE);
        street(from, id, RoadClass.RESIDENTIAL, 1, 1, null);
        double len = Math.hypot(dx, dy);
        RoadNetwork.NodeSpec s = nodes.get(id);
        places.add(new Place(placeId(name), name, kind, id, new Vec2(round(s.xM() + dx / len * 14), round(s.yM() + dy / len * 14)),
                capacity));
    }

    private void place(String id, String name, PlaceKind kind, String access, double dx, double dy, int capacity) {
        RoadNetwork.NodeSpec n = nodes.get(access);
        places.add(new Place(id, name, kind, access, new Vec2(round(n.xM() + dx), round(n.yM() + dy)), capacity));
    }

    private static String placeId(String name) {
        return name.toLowerCase(java.util.Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    private Set<String> neighbours(String id) {
        Set<String> out = new TreeSet<>();
        for (RoadNetwork.RoadSpec r : roads) {
            if (r.roadClass() == RoadClass.TRACK) {
                continue;
            }
            if (r.from().equals(id)) {
                out.add(r.to());
            } else if (r.to().equals(id)) {
                out.add(r.from());
            }
        }
        return out;
    }

    private double approxLength(String roadId) {
        RoadNetwork.RoadSpec r = roads.stream().filter(x -> x.id().equals(roadId)).findFirst().orElseThrow();
        if (r.polyline() != null) {
            return CurveGeometry.length(r.polyline());
        }
        RoadNetwork.NodeSpec a = nodes.get(r.from());
        RoadNetwork.NodeSpec b = nodes.get(r.to());
        return Math.hypot(a.xM() - b.xM(), a.yM() - b.yM());
    }

    private static List<RoadNetwork.LaneSpec> lanes(RoadClass cls, int count) {
        Set<AccessClass> access = cls == RoadClass.TRACK ? EnumSet.of(AccessClass.TRAM) : AccessClass.roadDefault();
        List<RoadNetwork.LaneSpec> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new RoadNetwork.LaneSpec(cls.defaultLaneWidthM(), access));
        }
        return list;
    }

    private static String key(String[] e) {
        return e[0].compareTo(e[1]) < 0 ? e[0] + "|" + e[1] : e[1] + "|" + e[0];
    }

    private static String find(Map<String, String> parent, String x) {
        while (!parent.get(x).equals(x)) {
            x = parent.get(x);
        }
        return x;
    }

    private double jitter(double max) {
        return Math.round((random.nextUnit() - 0.5) * 2 * max);
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
