package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.List;

public final class RoutingTest {

    private static final TravelerProfile CAR = new TravelerProfile(AccessClass.CAR, 130 / 3.6, true);
    private static final TravelerProfile BIKE = new TravelerProfile(AccessClass.BICYCLE, 25 / 3.6, true);
    private static final TravelerProfile TRUCK = new TravelerProfile(AccessClass.TRUCK, 80 / 3.6, true);

    private RoutingTest() {
    }

    private static RoadNetwork.LaneSpec lane() {
        return new RoadNetwork.LaneSpec(3.0, null);
    }

    /** Direkte Straße 300 m mit 36 km/h gegen Umweg 2 × 200 m mit 72 km/h. */
    private static RoadNetwork detourNetwork() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("umweg", null);
        double cy = -Math.sqrt(200 * 200 - 150 * 150);
        b.intersection("A", null, 0, 0, IntersectionControl.NONE);
        b.intersection("B", null, 300, 0, IntersectionControl.NONE);
        b.intersection("C", null, 150, cy, IntersectionControl.NONE);
        b.road(new RoadNetwork.RoadSpec("direkt", null, "A", "B", RoadClass.RESIDENTIAL, null, 36, List.of(lane())));
        b.road(new RoadNetwork.RoadSpec("umweg1", null, "A", "C", RoadClass.MAIN, null, 72, List.of(lane())));
        b.road(new RoadNetwork.RoadSpec("umweg2", null, "C", "B", RoadClass.MAIN, null, 72, List.of(lane())));
        return b.build();
    }

    public static void register(TestRegistry r) {
        DijkstraRoutePlanner planner = new DijkstraRoutePlanner(new FreeFlowTravelTimeEstimator());
        FixedRouteValidator fixed = new FixedRouteValidator(new FreeFlowTravelTimeEstimator());

        r.add("Fahrzeitbeispiel 5.5: 300 m bei 20/10 m/s = 30 s, 400 m bei 20 m/s = 20 s", () -> {
            Check.near(30.0, FreeFlowTravelTimeEstimator.seconds(300, 20, 10, true, 1.0, 0, 0), 1e-12, "300 m");
            Check.near(20.0, FreeFlowTravelTimeEstimator.seconds(400, 20, 20, true, 1.0, 0, 0), 1e-12, "400 m");
            Check.near(15.0, FreeFlowTravelTimeEstimator.seconds(300, 20, 10, false, 1.0, 0, 0), 1e-12, "Limit aus");
            Check.throwsException(IllegalArgumentException.class,
                    () -> FreeFlowTravelTimeEstimator.seconds(300, 20, 10, true, 1.2, 0, 0), "Wetterfaktor > 1");
            Check.throwsException(IllegalArgumentException.class,
                    () -> FreeFlowTravelTimeEstimator.seconds(0, 20, 10, true, 1.0, 0, 0), "Länge 0");
        });
        r.add("Einstiegskarte: berechneter Weg S → K → N", () -> {
            RouteResult res = planner.plan(SampleMaps.starterCrossing(), "S", "N", CAR);
            Check.isTrue(res instanceof RouteResult.Found, res.message());
            Check.equal(List.of("S-K", "K-N"), ((RouteResult.Found) res).route().roadIds(), "Kantenfolge");
        });
        r.add("Schnellerer längerer Weg wird gewählt; für das Fahrrad der direkte", () -> {
            RoadNetwork n = detourNetwork();
            RouteResult car = planner.plan(n, "A", "B", CAR);
            Check.equal(List.of("umweg1", "umweg2"), ((RouteResult.Found) car).route().roadIds(), "Pkw nimmt den Umweg");
            Check.near(20.0, ((RouteResult.Found) car).route().estimatedSeconds(), 1e-9, "20 s");
            RouteResult bike = planner.plan(n, "A", "B", BIKE);
            Check.equal(List.of("direkt"), ((RouteResult.Found) bike).route().roadIds(), "Fahrrad fährt direkt");
        });
        r.add("Einbahnstraße: Gegenrichtung ist unerreichbar", () -> {
            RoadNetwork n = detourNetwork();
            RouteResult res = planner.plan(n, "B", "A", CAR);
            Check.isTrue(res instanceof RouteResult.InvalidStart || res instanceof RouteResult.Unreachable, res.message());
        });
        r.add("Start gleich Ziel, unbekannter Start und unbekanntes Ziel sind getrennte Ergebnisse", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            Check.isTrue(planner.plan(n, "K", "K", CAR) instanceof RouteResult.AlreadyAtDestination, "gleich");
            Check.isTrue(planner.plan(n, "X", "K", CAR) instanceof RouteResult.InvalidStart, "Start fehlt");
            Check.isTrue(planner.plan(n, "K", "X", CAR) instanceof RouteResult.Unreachable, "Ziel fehlt");
        });
        r.add("Parallele Straßen bleiben unterscheidbar; Gleichstand stabil nach ID", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("parallel", null);
            b.intersection("A", null, 0, 0, IntersectionControl.NONE);
            b.intersection("B", null, 100, 0, IntersectionControl.NONE);
            b.road(new RoadNetwork.RoadSpec("nord", null, "A", "B", RoadClass.RESIDENTIAL,
                    List.of(new Vec2(0, 0), new Vec2(50, -30), new Vec2(100, 0)), 30, List.of(lane())));
            b.road(new RoadNetwork.RoadSpec("sued", null, "A", "B", RoadClass.RESIDENTIAL,
                    List.of(new Vec2(0, 0), new Vec2(50, 20), new Vec2(100, 0)), 30, List.of(lane())));
            b.road(new RoadNetwork.RoadSpec("b-gleich", null, "A", "B", RoadClass.RESIDENTIAL,
                    List.of(new Vec2(0, 0), new Vec2(50, -20), new Vec2(100, 0)), 30, List.of(lane())));
            RoadNetwork n = b.build();
            RouteResult first = planner.plan(n, "A", "B", CAR);
            Check.equal(List.of("b-gleich"), ((RouteResult.Found) first).route().roadIds(), "gleich lang wie sued, kleinere ID");
            for (int i = 0; i < 5; i++) {
                Check.equal(first, planner.plan(n, "A", "B", CAR), "wiederholbar");
            }
        });
        r.add("Abbiegeverbot über fehlende Fahrbeziehung wird beachtet", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("verbot", null);
            b.autoMovements(false);
            b.intersection("A", null, 0, 0, IntersectionControl.NONE);
            b.intersection("B", null, 100, 0, IntersectionControl.RIGHT_BEFORE_LEFT);
            b.intersection("C", null, 200, 0, IntersectionControl.NONE);
            b.intersection("D", null, 100, 100, IntersectionControl.NONE);
            b.oneWayRoad("AB", "A", "B", RoadClass.RESIDENTIAL, 1);
            b.oneWayRoad("BC", "B", "C", RoadClass.RESIDENTIAL, 1);
            b.oneWayRoad("BD", "B", "D", RoadClass.RESIDENTIAL, 1);
            b.movement("nur-rechts", "AB-0", "BD-0");
            RoadNetwork n = b.build();
            Check.isTrue(planner.plan(n, "A", "C", CAR) instanceof RouteResult.Unreachable, "geradeaus verboten");
            Check.equal(List.of("AB", "BD"), ((RouteResult.Found) planner.plan(n, "A", "D", CAR)).route().roadIds(), "rechts erlaubt");
        });
        r.add("Feste Teststrecke W → K → O ist gültig", () -> {
            RouteResult res = fixed.validate(SampleMaps.starterCrossing(), "W", "O", List.of("W-K", "K-O"), CAR);
            Check.isTrue(res.isFound(), res.message());
            Check.isTrue(((RouteResult.Found) res).route().fixed(), "als fest markiert");
        });
        r.add("Gerichtete Kante rückwärts befahren wird mit Hinweis auf die Gegenrichtung abgewiesen", () -> {
            RouteResult res = fixed.validate(SampleMaps.starterCrossing(), "K", "W", List.of("W-K"), CAR);
            Check.isTrue(res instanceof RouteResult.InvalidRoute, "abgewiesen");
            Check.contains(res.message(), "Gegenrichtung hat die eigene ID 'K-W'", "Hinweis");
        });
        r.add("Unverbundene Teststrecke erhält eine konkrete Fehlermeldung", () -> {
            RouteResult res = fixed.validate(SampleMaps.starterCrossing(), "W", "N", List.of("W-K", "S-K"), CAR);
            Check.isTrue(res instanceof RouteResult.InvalidRoute, "abgewiesen");
            Check.contains(res.message(), "Nicht zusammenhängend: 'W-K' endet bei 'K', 'S-K' beginnt bei 'S'", "Meldung");
            RouteResult unknown = fixed.validate(SampleMaps.starterCrossing(), "W", "O", List.of("W-K", "K-Z"), CAR);
            Check.contains(unknown.message(), "'K-Z' (Position 2) existiert nicht", "unbekannte Kante");
            RouteResult wrongEnd = fixed.validate(SampleMaps.starterCrossing(), "W", "O", List.of("W-K", "K-N"), CAR);
            Check.contains(wrongEnd.message(), "endet bei 'N'", "falsches Ende");
        });
        r.add("Für den Typ verbotene Teststrecke wird abgewiesen", () -> {
            RouteResult res = fixed.validate(SampleMaps.testStraight(), "A", "C", List.of("AB", "BC"), TRUCK);
            Check.isTrue(res instanceof RouteResult.InvalidRoute, "Lkw auf Pkw-Spur");
            Check.contains(res.message(), "nicht zugelassen", "Meldung");
            Check.isTrue(fixed.validate(SampleMaps.testStraight(), "A", "C", List.of("AB", "BC"), CAR).isFound(), "Pkw erlaubt");
        });
    }
}
