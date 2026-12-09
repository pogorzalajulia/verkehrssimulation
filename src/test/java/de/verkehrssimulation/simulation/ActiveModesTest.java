package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Crossing;
import de.verkehrssimulation.map.CrossingType;
import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.ReferenceCityMap;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.routing.DijkstraRoutePlanner;
import de.verkehrssimulation.routing.FreeFlowTravelTimeEstimator;
import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.TravelerProfile;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;
import de.verkehrssimulation.walking.CrossingSignal;
import de.verkehrssimulation.walking.FootRouter;
import de.verkehrssimulation.walking.PedestrianState;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.List;

/**
 * S12: Radverkehr (Radwege zuerst, Mischnetz mit Zuschlag, gesperrte Brücke) und Fußverkehr (markierte
 * Übergänge, Zebrastreifen, Fußgängerampel mit Räumzeit, Grundmenge, zusätzliche Starts, belegte Startplätze).
 */
public final class ActiveModesTest {

    private ActiveModesTest() {
    }

    private static TravelerProfile bike() {
        return new TravelerProfile(AccessClass.BICYCLE, VehicleType.BICYCLE.maxSpeedMps(), true);
    }

    private static Route found(RouteResult r) {
        if (r instanceof RouteResult.Found f) {
            return f.route();
        }
        throw new AssertionError("keine Route: " + r);
    }

    /** Querungsstraße mit Pkw in beiden Richtungen alle {@code every} Sekunden bis {@code until}. */
    static Simulation crossingStreet(CrossingType type, long every, long until) throws Exception {
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (long t = 0; t < until; t += every) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "west", "ost", t, List.of(), "Durchgang"));
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "ost", "west", t + every / 2, List.of(), "Durchgang"));
        }
        return new Scenario("querung-test", "Querungsstraße", "Test", SampleMaps.crossingStreet(type, false),
                SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withRandomAccidents(false),
                DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(), List.of(), List.of(), WalkingSetup.none()).createSimulation();
    }

    /** Fahrzeug, dessen Körper die Querungsfläche (Position ± halbe Breite) auf einer gekreuzten Spur berührt. */
    static Vehicle vehicleInZone(Simulation sim, Crossing c) {
        for (Vehicle v : sim.vehicles()) {
            Crossing.CrossedLane hit = null;
            for (Crossing.CrossedLane cl : c.lanes()) {
                if (cl.laneId().equals(v.segmentId())) {
                    hit = cl;
                }
            }
            if (hit != null && v.frontPositionM() > hit.positionM() - c.halfWidthM()
                    && v.frontPositionM() - v.type().lengthM() < hit.positionM() + c.halfWidthM()) {
                return v;
            }
        }
        return null;
    }

    private static int crossingNow(Simulation sim) {
        return (int) sim.walking().pedestrians().values().stream().filter(p -> p.state() == PedestrianState.CROSSING).count();
    }

    private static String routeLogged(Simulation sim, String vehicleLabel) {
        return sim.logEntries().stream().filter(e -> e.message().startsWith(vehicleLabel + ": Fahrt") && e.message().contains("Route:"))
                .map(LogEntry::message).findFirst().orElse("");
    }

    private static long arrivalTick(Simulation sim, String vehicleLabel) {
        return sim.logEntries().stream().filter(e -> e.message().startsWith(vehicleLabel + " angekommen")).mapToLong(LogEntry::tick)
                .findFirst().orElse(-1);
    }

    public static void register(TestRegistry r) {
        // ===== Radverkehr ==========================================================================
        r.add("Radweglücke: Rad nimmt Uferweg, die Lücke B–C legal auf der Fahrbahn und die Radbrücke", () -> {
            RoadNetwork n = SampleMaps.bikeGap();
            FreeFlowTravelTimeEstimator free = new FreeFlowTravelTimeEstimator();
            Route route = found(new DijkstraRoutePlanner(free).plan(n, "A", "E", bike()));
            Check.equal(List.of("rad-A-B", "B-C", "rad-C-D", "rad-D-E"), route.roadIds(), "Weg über die Lücke");
            Check.contains(route.note(), "Radweglücke: 150 m Fahrbahn", "Hinweis zur Wegwahl");
            double physical = 0.0;
            for (int i = 0; i < route.size(); i++) {
                physical += free.roadSeconds(n.road(route.roadId(i)), bike());
                if (i > 0) {
                    physical += free.transitionSeconds(n.road(route.roadId(i - 1)), n.road(route.roadId(i)), bike());
                }
            }
            Check.near(physical, route.estimatedSeconds(), 1e-6, "angezeigte Fahrzeit ist die physische ohne Zuschlag");
            double road = free.roadSeconds(n.road("A-B"), bike());
            double path = free.roadSeconds(n.road("rad-A-B"), bike());
            Check.isTrue(road < path && road * DijkstraRoutePlanner.BIKE_ROAD_SURCHARGE > path,
                    "Fahrbahn physisch kürzer, mit 15 % Zuschlag aber länger als der Uferweg");
            Route car = found(new DijkstraRoutePlanner(free).plan(n, "A", "E",
                    new TravelerProfile(AccessClass.CAR, VehicleType.CAR.maxSpeedMps(), true)));
            Check.isTrue(car.roadIds().stream().noneMatch(id -> id.startsWith("rad-")), "Pkw nie auf Radwegen: " + car);
        });

        r.add("Durchgehender Radweg hat Vorrang; Übergänge Radweg–Fahrbahn nur an ausdrücklichen Anschlüssen", () -> {
            RoadNetwork city = ReferenceCityMap.build();
            Route route = found(new DijkstraRoutePlanner(new FreeFlowTravelTimeEstimator()).plan(city, "W3", "W2", bike()));
            Check.equal(List.of("rad-W3-W2"), route.roadIds(), "Radweg Nordallee");
            Check.equal("durchgehend auf Radwegen", route.note(), "Stufe 1");
            for (RoadNetwork n : List.of(city, SampleMaps.bikeGap())) {
                for (Movement m : n.movements().values()) {
                    EdgeKind a = m.fromLane().road().kind();
                    EdgeKind b = m.toLane().road().kind();
                    if (a != b) {
                        Check.isTrue(n.isBikeConnection(m.intersectionId()), "Übergang " + m.id() + " ohne Anschluss");
                        Check.isTrue(m.allows(AccessClass.BICYCLE) && !m.allows(AccessClass.CAR), "nur für Räder: " + m.id());
                    }
                }
            }
            Check.throwsException(MapValidationException.class, () -> RoadNetwork.builder("x", "x")
                    .intersection("A", "A", 0, 0, de.verkehrssimulation.map.IntersectionControl.NONE)
                    .intersection("B", "B", 100, 0, de.verkehrssimulation.map.IntersectionControl.NONE)
                    .twoWayRoad("A", "B", de.verkehrssimulation.map.RoadClass.RESIDENTIAL, 1).bikeConnection("Q").build(),
                    "Anschluss an unbekanntem Knoten");
        });

        r.add("S12-Abnahme: gesperrte Straßenbrücke – Pkw fahren Umweg, Räder unverändert über die Radbrücke", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.BIKE_ID).createSimulation();
            sim.run(400);
            Check.contains(routeLogged(sim, "V1"), "B-C → C-D → D-E", "Pkw vor der Sperrung über die Straßenbrücke");
            Check.contains(routeLogged(sim, "V3"), "C-S1 → S1-S2 → S2-D", "Pkw während der Sperrung über die Südbrücke");
            Check.contains(routeLogged(sim, "V2"), "rad-A-B → B-C → rad-C-D → rad-D-E", "Rad vor der Sperrung");
            Check.contains(routeLogged(sim, "V4"), "rad-A-B → B-C → rad-C-D → rad-D-E", "Rad während der Sperrung unverändert");
            long car1 = arrivalTick(sim, "V1");
            long car2 = arrivalTick(sim, "V3") - 120;
            long bike1 = arrivalTick(sim, "V2") - 5;
            long bike2 = arrivalTick(sim, "V4") - 125;
            Check.isTrue(car1 > 0 && car2 > car1 + 30, "Umweg kostet Pkw deutlich Zeit: " + car1 + " / " + car2);
            Check.isTrue(bike1 > 0 && Math.abs(bike2 - bike1) <= 2, "Rad gleich schnell: " + bike1 + " / " + bike2);
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("Radweglücke: 150 m Fahrbahn")),
                    "Abfahrt nennt die Lücke und die physische Fahrzeit");
        });

        // ===== Fußverkehr ==========================================================================
        r.add("Gehweg über eine Fahrbahn ohne Markierung wird abgewiesen; Wege führen über markierte Übergänge", () -> {
            MapValidationException ex = Check.throwsException(MapValidationException.class,
                    () -> SampleMaps.crossingStreet(CrossingType.ZEBRA, true), "unmarkierte Querung");
            Check.contains(ex.getMessage(), "ohne markierten Übergang", "Meldung");
            RoadNetwork street = SampleMaps.crossingStreet(CrossingType.ZEBRA, false);
            Check.equal(List.of("FN-FNB", "FNB-FSB", "FSB-FS"), new FootRouter(street).route("FN", "FS"), "Weg über den Zebrastreifen");
            Crossing c = street.crossings().get("uebergang");
            Check.equal(2, c.lanes().size(), "beide Fahrtrichtungen gekreuzt");
            Check.near(7.0, c.lengthM(), 1e-9, "Querung 7 m");
            List<String> city = new FootRouter(ReferenceCityMap.build()).route("FRH", "FSP");
            Check.isTrue(city.contains("FZN-FZS") && city.contains("FMN-FMS"), "Rathaus → Südpark über Ampel und Zebrastreifen: " + city);
            for (String id : city) {
                Check.equal(EdgeKind.FOOT_PATH, ReferenceCityMap.build().road(id).kind(), "nur Gehwege");
            }
        });

        r.add("Querung von 7 m dauert bei 1,4 m/s genau 5 s", () -> {
            Simulation sim = crossingStreet(CrossingType.ZEBRA, 1000, 0);
            sim.placePedestrian("FN");
            sim.run(90);
            Check.equal(1L, sim.walking().crossingsCompleted(), "eine Querung");
            Check.near(5.0, sim.walking().lastCrossingDurationS(), 0.05, "7 m / 1,4 m/s");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("F1 am Ziel Süd – verlässt den Bereich (1 Querung")),
                    "am Ziel Süd angekommen und gegangen");
            Check.equal(0, sim.walking().present(), "manuell platzierte Person geht einen Weg");
            Check.throwsException(IllegalArgumentException.class, () -> sim.placePedestrian("W"), "nur an Gehweg-Endpunkten");
        });

        r.add("S12-Abnahme: Zebrastreifen – Pkw halten für wartende Personen, niemand quert neben einem Fahrzeug", () -> {
            Simulation sim = crossingStreet(CrossingType.ZEBRA, 5, 150);
            Crossing c = sim.network().crossings().get("uebergang");
            boolean carWaited = false;
            for (int t = 0; t < 400; t++) {
                if (t % 12 == 0 && t < 150) {
                    sim.placePedestrian(t % 24 == 0 ? "FN" : "FS");
                }
                sim.step();
                if (crossingNow(sim) > 0) {
                    Vehicle v = vehicleInZone(sim, c);
                    Check.isTrue(v == null, "t = " + t + ": Person quert, " + (v == null ? "" : v.label()) + " auf dem Übergang");
                }
                for (Vehicle v : sim.vehicles()) {
                    carWaited |= v.waitReason() == WaitReason.CROSSING && v.waitDetail().contains("Zebrastreifen");
                }
            }
            Check.isTrue(carWaited, "mindestens ein Pkw hält am Zebrastreifen");
            Check.equal(13L, sim.walking().crossingsCompleted(), "alle Personen haben gequert");
            Check.equal(60L, sim.snapshot().stats().completedTrips(), "alle Pkw angekommen");
        });

        r.add("Fußgängerampel: Fahrzeuge bleiben gesperrt, bis die letzte Person geräumt hat", () -> {
            Simulation sim = crossingStreet(CrossingType.SIGNAL, 6, 180);
            Crossing c = sim.network().crossings().get("uebergang");
            CrossingSignal signal = sim.walking().signal("uebergang");
            boolean clearingWithPeople = false;
            boolean carHeld = false;
            long cycles = 0;
            CrossingSignal.Phase last = signal.phase();
            for (int t = 0; t < 420; t++) {
                if (t >= 20 && t < 160 && t % 3 == 0) {
                    sim.placePedestrian(t % 2 == 0 ? "FN" : "FS");
                }
                sim.step();
                int crossing = crossingNow(sim);
                if (signal.phase() == CrossingSignal.Phase.VEHICLE_GREEN) {
                    Check.equal(0, crossing, "t = " + t + ": Fahrzeuggrün nur bei geräumter Querung");
                }
                if (signal.phase() == CrossingSignal.Phase.CLEARANCE && crossing > 0) {
                    clearingWithPeople = true;
                    Check.isFalse(sim.walking().closedReason(c) == null, "Räumen: Fahrzeuge weiter gesperrt");
                }
                if (crossing > 0) {
                    Vehicle v = vehicleInZone(sim, c);
                    Check.isTrue(v == null, "t = " + t + ": Person quert, " + (v == null ? "" : v.label()) + " auf dem Übergang");
                }
                for (Vehicle v : sim.vehicles()) {
                    carHeld |= v.waitReason() == WaitReason.CROSSING && v.waitDetail().contains("Fußgängerampel");
                }
                if (last != CrossingSignal.Phase.VEHICLE_GREEN && signal.phase() == CrossingSignal.Phase.VEHICLE_GREEN) {
                    cycles++;
                }
                last = signal.phase();
            }
            Check.isTrue(clearingWithPeople, "in der Räumphase waren noch Personen auf der Querung");
            Check.isTrue(carHeld, "Pkw halten bei Rot an der Haltelinie");
            Check.isTrue(cycles >= 3, "mehrere Fußgängerphasen: " + cycles);
            Check.equal(sim.walking().created(), (int) sim.walking().crossingsCompleted(), "alle haben gequert");
            Check.equal(60L, sim.snapshot().stats().completedTrips(), "alle Pkw angekommen");
        });

        r.add("Grundmenge 12 in der Referenzstadt; zusätzliche Starts und Ziele sind für Vergleichsläufe gleich", () -> {
            Simulation ref = ScenarioLibrary.byId(ScenarioLibrary.REFERENCE_ID).createSimulation();
            ref.run(10);
            Check.equal(12, ref.snapshot().stats().pedestrians(), "Grundmenge");
            Check.equal(12, ref.walking().created(), "stabile IDs 1–12");
            List<String> first = new ArrayList<>();
            List<String> second = new ArrayList<>();
            for (List<String> out : List.of(first, second)) {
                Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
                sim.run(1600);
                Check.equal(36, sim.walking().created(), "12 + 24 zusätzliche Fußwege bis 1500 s");
                for (SimulationSnapshot.PedestrianView p : sim.snapshot().pedestrians()) {
                    out.add(p.label() + "→" + p.destination());
                }
                out.add("Querungen " + sim.walking().crossingsCompleted() + ", Ziehungen " + sim.walking().randomDraws());
            }
            Check.equal(first, second, "identische Läufe");
            Check.isTrue(first.size() >= 10, "Personen unterwegs: " + first);
        });

        r.add("Belegter Startplatz: Startanforderung bleibt erhalten und wird später erfüllt", () -> {
            Simulation sim = crossingStreet(CrossingType.ZEBRA, 1000, 0);
            sim.placePedestrian("FN");
            sim.placePedestrian("FN");
            sim.run(1);
            Check.equal(1, sim.walking().present(), "nur eine Person am Start");
            Check.equal(1, sim.walking().pendingStarts(), "zweite Anforderung wartet");
            Check.isTrue(sim.walking().blockedStarts() >= 1, "Zähler belegter Starts");
            sim.run(2);
            Check.equal(2, sim.walking().present(), "zweite Person startet, sobald der Platz frei ist");
            Check.equal(0, sim.walking().pendingStarts(), "keine offene Anforderung");
            Check.equal(java.util.Set.of(1, 2), sim.walking().pedestrians().keySet(), "stabile IDs");
        });
    }
}
