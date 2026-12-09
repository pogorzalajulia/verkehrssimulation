package de.verkehrssimulation.storage;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.routing.DijkstraRoutePlanner;
import de.verkehrssimulation.routing.FreeFlowTravelTimeEstimator;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.TravelerProfile;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.storage.json.JsonParser;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** S14: Kartendatei nach Abschnitt 8.5 – Testkarte aus dem Auftrag, Fehlermeldungen mit Pfad, Rundlauf aller Karten. */
public final class MapFileTest {

    private MapFileTest() {
    }

    /** Kontrollierte Testdatei aus {@code src/test/resources/de/verkehrssimulation/storage}. */
    static Path resource(String name) throws Exception {
        Path dir = Files.createTempDirectory("vs-s14-");
        try (InputStream in = MapFileTest.class.getResourceAsStream(name)) {
            Check.isTrue(in != null, "Testdatei " + name + " vorhanden");
            Path p = dir.resolve(name);
            Files.copy(in, p);
            return p;
        }
    }

    static StorageException loadFails(String name) throws Exception {
        Path p = resource(name);
        return Check.throwsException(StorageException.class, () -> new ProjectFiles().loadMap(p), name + " wird abgewiesen");
    }

    public static void register(TestRegistry r) {
        r.add("Gültige Testkarte des Auftrags: drei Knoten, zwei Kanten, 100 m von A nach C, Route A→C über AB und BC", () -> {
            RoadNetwork n = new ProjectFiles().loadMap(resource("test-gerade.json"));
            Check.equal("test-gerade", n.id(), "ID");
            Check.equal(3, n.intersections().size(), "Knoten");
            Check.equal(2, n.roads().size(), "Kanten");
            Check.near(100.0, n.road("AB").lengthM() + n.road("BC").lengthM(), 1e-9, "Gesamtlänge");
            Check.equal(List.of("gerade-B"), List.copyOf(n.movements().keySet()), "nur die ausdrückliche Bewegung");
            Check.equal("Büro", n.place("ziel-buero").name(), "Ziel mit Umlaut");
            Check.equal(PlaceKind.DESTINATION, n.place("ziel-buero").kind(), "Standardart");
            Check.near(30.0 / 3.6, n.road("AB").speedLimitMps(), 1e-9, "Tempolimit aus der Datei");
            RouteResult res = new DijkstraRoutePlanner(new FreeFlowTravelTimeEstimator()).plan(n, "A", "C",
                    new TravelerProfile(AccessClass.CAR, 130 / 3.6, true));
            Check.isTrue(res instanceof RouteResult.Found, "Route gefunden: " + res);
            Check.equal(List.of("AB", "BC"), ((RouteResult.Found) res).route().roadIds(), "Kantenfolge");
        });

        r.add("Fehlender Knoten Z: Pfad $.edges[1].to, Wert Z, fehlende Referenz; der aktive Lauf bleibt erhalten", () -> {
            Simulation active = ScenarioLibrary.starter().createSimulation();
            active.run(30);
            String before = JsonWriter.compact(StateCapture.capture(active));
            StorageException e = loadFails("test-gerade-fehlender-knoten.json");
            Check.equal(StorageException.Kind.CONTENT, e.kind(), "Inhaltsfehler");
            Check.equal("$.edges[1].to", e.path(), "Pfad");
            Check.contains(e.getMessage(), "'Z'", "Wert");
            Check.contains(e.getMessage(), "fehlende Referenz", "Befund");
            Check.contains(e.getMessage(), "test-gerade-fehlender-knoten.json", "Dateiname");
            Check.equal(before, JsonWriter.compact(StateCapture.capture(active)), "aktiver Lauf unverändert");
        });

        r.add("Tippfehler speedLimitKh wird mit Pfad zurückgewiesen, Version 2 nennt gelieferte und unterstützte Version", () -> {
            StorageException typo = loadFails("test-gerade-tippfehler.json");
            Check.equal(StorageException.Kind.SCHEMA, typo.kind(), "Formatfehler");
            Check.equal("$.edges[0].speedLimitKh", typo.path(), "Pfad des unbekannten Feldes");
            StorageException v2 = loadFails("test-gerade-version-2.json");
            Check.equal(StorageException.Kind.VERSION, v2.kind(), "Versionsfehler");
            Check.contains(v2.getMessage(), "geliefert: 2, unterstützt: 1", "beide Versionen");
            StorageException syntax = loadFails("test-gerade-syntaxfehler.json");
            Check.equal(StorageException.Kind.SYNTAX, syntax.kind(), "Syntaxfehler statt Formatprüfung");
            Check.contains(syntax.getMessage(), "Zeile 24", "Position im Dokument");
        });

        r.add("Weitere Befunde mit Pfad: falsche Dateiart, Spur-ID, fehlende Spur, Bewegung, Typ, Wertebereich, doppelte Kante", () -> {
            String base = Files.readString(resource("test-gerade.json"));
            Object[][] cases = {
                    {base.replace("\"kind\": \"map\"", "\"kind\": \"result\""), "$.kind", "erwartet wird ein(e) Karte"},
                    {base.replace("\"id\": \"BC-0\"", "\"id\": \"BC-1\""), "$.lanes[1].id", "muss 'BC-0' lauten"},
                    {base.replace("\"edgeId\": \"BC\"", "\"edgeId\": \"XY\""), "$.lanes[1].edgeId", "Kante existiert nicht"},
                    {base.replace("\"toLane\": \"BC-0\"", "\"toLane\": \"BC-7\""), "$.movements[0].toLane", "Spur existiert nicht"},
                    {base.replace("\"xM\": 50,", "\"xM\": \"50\","), "$.junctions[1].xM", "Zahl erwartet"},
                    {base.replace("\"widthM\": 3, \"allowedTypes\": [\"CAR\"]}\n  ]", "\"widthM\": 30, \"allowedTypes\": [\"CAR\"]}\n  ]"),
                            "$.lanes[1].widthM", "außerhalb von 0.5–10 m"},
                    {base.replace("[\"CAR\"]}\n  ]", "[\"PLANE\"]}\n  ]"), "$.lanes[1].allowedTypes[0]", "erlaubt: CAR, TRUCK"},
                    {base.replace("\"id\": \"BC\", \"kind\"", "\"id\": \"AB\", \"kind\""), "$.edges[1].id", "doppelte Kanten-ID"},
                    {base.replace("\"kind\": \"ROAD\", \"from\": \"B\"", "\"kind\": \"ROAD\", \"roadClass\": \"TRACK\", \"from\": \"B\""),
                            "$.edges[1].roadClass", "passt nicht zur Kantenart"},
                    {base.replace("\"accessJunction\": \"C\"", "\"accessJunction\": \"Q\""), "$.destinations[0].accessJunction", "Q"},
            };
            for (Object[] c : cases) {
                StorageException e = Check.throwsException(StorageException.class,
                        () -> MapCodec.fromJson(JsonParser.parse((String) c[0])), "abgewiesen: " + c[1]);
                Check.equal(c[1], e.path(), "Pfad für " + c[2]);
                Check.contains(e.getMessage(), (String) c[2], "Befund " + c[1]);
            }
        });

        r.add("Rundlauf mit Umlauten und Escapes: Namen, Revision, -0.0, Exponent und Zulassungen bleiben erhalten", () -> {
            RoadNetwork n = new ProjectFiles().loadMap(resource("umlaute-escapes.json"));
            Check.equal("Größenweg \"Süd\" – Prüfkarte", n.name(), "Kartenname");
            Check.equal(3, n.revision(), "Revision");
            Check.equal("Ölmühle\tWest", n.intersection("A").name(), "Tabulator");
            Check.equal("Straße\\Platz äöüß", n.intersection("B").name(), "Rückstrich und \\u-Folgen");
            Check.equal("Café „Zur Brücke“ 😀", n.place("ziel-cafe").name(), "typografische Zeichen und Emoji");
            Check.near(15.0 / 3.6, n.road("BA").speedLimitMps(), 1e-12, "1.5e1 km/h");
            Path out = Files.createTempDirectory("vs-s14-").resolve("rundlauf.json");
            new ProjectFiles().saveMap(out, n);
            RoadNetwork back = new ProjectFiles().loadMap(out);
            Check.equal(JsonWriter.pretty(MapCodec.toJson(n)), JsonWriter.pretty(MapCodec.toJson(back)), "identisch nach Speichern und Laden");
            Check.equal(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(back.intersection("B").position().y()), "-0.0");
            Check.contains(Files.readString(out), "Äußere Gärtnerstraße", "UTF-8 lesbar in der Datei");
        });

        r.add("Alle eingebauten und generierten Karten überstehen den Rundlauf; die Kartenressourcen entsprechen dem Code", () -> {
            for (String id : ScenarioLibrary.ids()) {
                Scenario s = ScenarioLibrary.byId(id);
                String text = JsonWriter.pretty(MapCodec.toJson(s.network()));
                RoadNetwork back = MapCodec.fromJson(JsonParser.parse(text));
                Check.equal(text, JsonWriter.pretty(MapCodec.toJson(back)), id + ": gleiche Datei");
                Check.equal(s.network().movements().keySet(), back.movements().keySet(), id + ": gleiche Fahrbeziehungen");
                Check.equal(s.network().lanes().keySet(), back.lanes().keySet(), id + ": gleiche Spuren");
            }
            for (String id : List.of("einstieg-m3", "referenzstadt")) {
                try (InputStream in = MapCodec.class.getResourceAsStream("/de/verkehrssimulation/maps/" + id + ".json")) {
                    Check.isTrue(in != null, "Ressource " + id);
                    RoadNetwork fromResource = MapCodec.fromJson(JsonParser.parse(in.readAllBytes()));
                    RoadNetwork fromCode = ScenarioLibrary.byId(id).network();
                    Check.equal(JsonWriter.pretty(MapCodec.toJson(fromCode)), JsonWriter.pretty(MapCodec.toJson(fromResource)),
                            id + ": Ressource = Code");
                }
            }
        });

        r.add("Geladene Karte: Referenzstadt erhält die Standardflotte, eine Karte ohne Ziele einen Lauf ohne Flotte mit Grund", () -> {
            ScenarioLibrary.LoadedMap city = ScenarioLibrary.forLoadedMap(ScenarioLibrary.byId("referenzstadt").network());
            Check.equal(null, city.note(), "geeignet");
            Check.isTrue(city.scenario().createSimulation().vehicles().size() >= 15, "Flotte aufgestellt");
            ScenarioLibrary.LoadedMap test = ScenarioLibrary.forLoadedMap(new ProjectFiles().loadMap(resource("test-gerade.json")));
            Check.isTrue(test.note() != null, "Grund genannt");
            Check.equal(0, test.scenario().createSimulation().vehicles().size(), "ohne Flotte");
            JsonValue embedded = JsonParser.parse(JsonWriter.pretty(ScenarioCodec.toJson(test.scenario())));
            Check.equal(JsonWriter.pretty(ScenarioCodec.toJson(test.scenario())),
                    JsonWriter.pretty(ScenarioCodec.toJson(ScenarioCodec.read(embedded, "$.scenario"))), "Szenario-Rundlauf");
        });
    }
}
