package de.verkehrssimulation.editor;

import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.List;

/** S13: reproduzierbare Stadtgenerierung in zwei Varianten, Erreichbarkeitsprüfung, lesbare Ablehnung. */
public final class GeneratorTest {

    private GeneratorTest() {
    }

    /** Kanonische Beschreibung: IDs, Verbindungen und Geometrien. */
    static String canonical(RoadNetwork n) {
        StringBuilder sb = new StringBuilder(n.id()).append('\n');
        for (Intersection i : n.intersections().values()) {
            sb.append(i.id()).append(i.position()).append(i.control()).append('\n');
        }
        for (Road r : n.roads().values()) {
            sb.append(r.id()).append(' ').append(r.roadClass()).append(' ').append(r.lanes().size()).append(' ')
                    .append(r.centerline().points()).append('\n');
        }
        for (Place p : n.places().values()) {
            sb.append(p).append('\n');
        }
        n.lines().values().forEach(l -> sb.append(l).append('\n'));
        n.movements().keySet().forEach(m -> sb.append(m).append(','));
        return sb.toString();
    }

    public static void register(TestRegistry r) {
        r.add("S13-Abnahme: gleiche Variante und gleicher Startwert ergeben dieselbe Karte, ein anderer Startwert eine andere", () -> {
            for (CityGenerator.Variant v : CityGenerator.Variant.values()) {
                String a = canonical(CityGenerator.generate(v, 7).network());
                String b = canonical(CityGenerator.generate(v, 7).network());
                String c = canonical(CityGenerator.generate(v, 8).network());
                Check.equal(a, b, v.label() + ": identische IDs, Verbindungen und Geometrien");
                Check.isFalse(a.equals(c), v.label() + ": anderer Startwert, andere Karte");
            }
        });

        r.add("Generierte Karten: verbundenes Netz, Hauptachse, Ziele, Wachen, Bus- und Straßenbahnlinie; Ringstadt mit Kurven", () -> {
            for (long seed = 1; seed <= 10; seed++) {
                for (CityGenerator.Variant v : CityGenerator.Variant.values()) {
                    CityGenerator.Result res = CityGenerator.generate(v, seed);
                    RoadNetwork n = res.network();
                    Check.equal(List.of(), CityGenerator.checkReachability(n), v.label() + " " + seed + ": alle Paare erreichbar");
                    Check.isTrue(n.roads().values().stream().anyMatch(x -> x.roadClass() == RoadClass.MAIN), "Hauptachse");
                    Check.isTrue(n.lines().containsKey("1") && n.lines().containsKey("T"), "Bus- und Straßenbahnlinie");
                    for (PlaceKind k : List.of(PlaceKind.HOME, PlaceKind.WORK, PlaceKind.SHOP, PlaceKind.DEPOT, PlaceKind.POLICE_STATION,
                            PlaceKind.FIRE_STATION, PlaceKind.RESCUE_STATION, PlaceKind.TERMINUS)) {
                        Check.isTrue(n.places().values().stream().anyMatch(p -> p.kind() == k), v.label() + ": Ziel " + k.label());
                    }
                    Check.isTrue(n.intersections().values().stream().anyMatch(i -> i.control() == IntersectionControl.TRAFFIC_LIGHT),
                            "mindestens eine Ampel");
                }
            }
            RoadNetwork ring = CityGenerator.generate(CityGenerator.Variant.RING, 3).network();
            Road arc = ring.road("R0-R1");
            Check.isTrue(arc.centerline().points().size() > 10, "Ringabschnitt als Kurve");
            double chord = ring.intersection("R0").position().distanceTo(ring.intersection("R1").position());
            Check.isTrue(arc.lengthM() > chord, "Bogen länger als Sehne");
        });

        r.add("Abgelehnter Entwurf nennt einen lesbaren Grund (unerreichbares Ziel)", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("test-unerreichbar", "Test");
            b.intersection("A", "A", 0, 0, IntersectionControl.NONE);
            b.intersection("B", "B", 200, 0, IntersectionControl.NONE);
            b.intersection("C", "C", 400, 300, IntersectionControl.NONE);
            b.intersection("D", "D", 600, 300, IntersectionControl.NONE);
            b.twoWayRoad("A", "B", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("C", "D", RoadClass.RESIDENTIAL, 1);
            b.place(new Place("wohnen", "Wohnen", PlaceKind.HOME, "A", new Vec2(-10, 0), 0));
            b.place(new Place("arbeit", "Arbeit", PlaceKind.WORK, "D", new Vec2(610, 300), 0));
            List<String> problems = CityGenerator.checkReachability(b.build());
            Check.isFalse(problems.isEmpty(), "Problem erkannt");
            Check.contains(problems.get(0), "Arbeit von Wohnen für CAR nicht erreichbar", "lesbarer Grund");
        });
    }
}
