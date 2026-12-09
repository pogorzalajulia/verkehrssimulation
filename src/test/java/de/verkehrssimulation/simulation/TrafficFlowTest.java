package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.routing.Destination;
import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.Trip;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.CongestionDetector;
import de.verkehrssimulation.traffic.IntersectionReservations;
import de.verkehrssimulation.traffic.LaneChangeArbiter;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.IntelligentDriverModel;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** S08: Bremsen, Warteschlange, Stau, Spurwechsel und Stauumleitung im laufenden Kern. */
public final class TrafficFlowTest {

    private TrafficFlowTest() {
    }

    private static RoadNetwork.LaneSpec lane() {
        return new RoadNetwork.LaneSpec(3.25, null);
    }

    /** A (0,0) – B (200,0) beidseitig; Start an A, Markt mit einem Stellplatz an B. */
    static RoadNetwork queueNetwork() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("schlange", null);
        b.intersection("A", null, 0, 0, IntersectionControl.NONE);
        b.intersection("B", null, 200, 0, IntersectionControl.NONE);
        b.twoWayRoad("A", "B", RoadClass.COLLECTOR, 1);
        b.place(new Place("start", "Start", PlaceKind.DESTINATION, "A", new Vec2(-5, 0), 0));
        b.place(new Place("markt", "Markt", PlaceKind.SHOP, "B", new Vec2(205, 0), 1));
        return b.build();
    }

    /**
     * Dreispurige Einbahnstraße R (W → X, 300 m), danach einspurig S (X → E). Nur die mittlere Spur
     * R-1 hat eine Fahrbeziehung nach S: Wer auf R-0 oder R-2 fährt, muss auf R-1 wechseln.
     */
    static RoadNetwork threeLaneNetwork() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("dreispurig", null);
        b.autoMovements(false);
        b.intersection("W", null, 0, 0, IntersectionControl.NONE);
        b.intersection("X", null, 300, 0, IntersectionControl.NONE);
        b.intersection("E", null, 400, 0, IntersectionControl.NONE);
        b.road(new RoadNetwork.RoadSpec("R", null, "W", "X", RoadClass.COLLECTOR, null, 40, List.of(lane(), lane(), lane())));
        b.road(new RoadNetwork.RoadSpec("S", null, "X", "E", RoadClass.COLLECTOR, null, 40, List.of(lane())));
        b.movement("R1-S", "R-1", "S-0");
        b.place(new Place("ziel", "Ziel", PlaceKind.DESTINATION, "E", new Vec2(405, 0), 0));
        return b.build();
    }

    /** W –P (einspurig, 100 m)→ J –R (zweispurig, 600 m)→ X –S (einspurig, 100 m)→ E. */
    static RoadNetwork overtakingNetwork() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("ueberholen", null);
        b.intersection("W", null, 0, 0, IntersectionControl.NONE);
        b.intersection("J", null, 100, 0, IntersectionControl.NONE);
        b.intersection("X", null, 700, 0, IntersectionControl.NONE);
        b.intersection("E", null, 800, 0, IntersectionControl.NONE);
        b.oneWayRoad("P", "W", "J", RoadClass.COLLECTOR, 1);
        b.oneWayRoad("R", "J", "X", RoadClass.COLLECTOR, 2);
        b.oneWayRoad("S", "X", "E", RoadClass.COLLECTOR, 1);
        b.place(new Place("start", "Start", PlaceKind.DESTINATION, "W", new Vec2(-5, 0), 0));
        b.place(new Place("ziel", "Ziel", PlaceKind.DESTINATION, "E", new Vec2(805, 0), 0));
        return b.build();
    }

    private static Vehicle carOnLane(RoadNetwork n, int id, String laneId, double front) {
        Vehicle v = new Vehicle(id, VehicleType.CAR, DrivingProfile.REGULAR, null, "W");
        v.assignTrip(new Trip("F" + id, "Test", "W", Destination.of(n.place("ziel")), 0, List.of(), false),
                new Route(List.of("R", "S"), 0.0, false));
        v.depart(laneId, front, 0);
        return v;
    }

    public static void register(TestRegistry r) {
        r.add("Normales Bremsmanöver und Schlange aus drei Pkw: Betriebsbremsung genügt, Stau mit 17,5 m", () -> {
            Simulation sim = new Simulation(queueNetwork(), SimulationConfig.defaults());
            Vehicle parked = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "markt", null);
            List<Vehicle> cars = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
                sim.planTrip(v.id(), "markt", 4L * i, 0, "Einkauf", List.of());
                cars.add(v);
            }
            double strongest = 0.0;
            for (int t = 0; t < 90; t++) {
                sim.step();
                for (Vehicle v : cars) {
                    Check.isFalse(v.emergencyBraking(), v.label() + " ohne Notbremsung");
                    strongest = Math.min(strongest, v.accelerationMps2());
                }
            }
            Check.isTrue(strongest < -0.5, "es wurde gebremst (" + strongest + ")");
            Check.isTrue(strongest >= -VehicleType.CAR.serviceBrakeMps2() - 1e-9, "höchstens Betriebsbremsung: " + strongest);
            Check.equal(WaitReason.PARKING_FULL, cars.get(0).waitReason(), "erstes Fahrzeug wartet auf einen Stellplatz");
            Check.equal(WaitReason.LEADER, cars.get(2).waitReason(), "drittes wartet hinter dem Vordermann");
            List<CongestionDetector.Jam> jams = sim.congestion().activeJams();
            Check.equal(1, jams.size(), "ein Stau auf A-B");
            Check.equal("A-B", jams.get(0).roadId(), "Straße");
            Check.equal(3, jams.get(0).vehicles(), "drei Fahrzeuge");
            Check.near(17.5, jams.get(0).lengthM(), 0.25, "3 × 4,5 m + 2 × 2 m");
            Check.equal(1, sim.snapshot().jams().size(), "Snapshot zeigt den Stau");
            sim.removeVehicle(parked.id());
            sim.run(20);
            Check.isTrue(sim.congestion().activeJams().isEmpty(), "Platz frei: nur noch zwei warten, Stau beendet");
            Check.equal(1, sim.congestion().totalStarted(), "genau ein Ereignis");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Stau J1 auf A-B aufgelöst")), "Ende im Protokoll");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("Spurwechselkonflikt: zwei Pkw wollen dieselbe Lücke – genau einer erhält sie, der andere nennt den Grund", () -> {
            RoadNetwork n = threeLaneNetwork();
            SimulationConfig config = SimulationConfig.defaults();
            PathNavigator nav = new PathNavigator(n);
            IntelligentDriverModel idm = new IntelligentDriverModel();
            LaneChangeController controller = new LaneChangeController(n, nav, new DrivingController(nav, idm, config), idm, config);
            Vehicle right = carOnLane(n, 1, "R-0", 120.0);
            Vehicle left = carOnLane(n, 2, "R-2", 120.0);
            List<Vehicle> both = List.of(right, left);
            LaneChangeController.Outcome outcome = controller.decide(both, OccupancyIndex.build(both, n),
                    new IntersectionReservations(), 7);
            Check.equal(1, outcome.started().size(), "genau ein Wechsel beginnt");
            Check.equal(1, outcome.started().get(0).vehicle().id(), "Gleichstand: kleinere ID");
            Check.equal("R-1", outcome.started().get(0).target().id(), "Zielspur");
            Check.isTrue(outcome.started().get(0).mandatory(), "notwendiger Wechsel (Abbiegezwang)");
            Check.equal(1, outcome.conflicts().size(), "ein Konflikt");
            Check.contains(outcome.notes().get(2), "für V1 reserviert", "V2 begründet seine Warteentscheidung");
            Check.contains(outcome.notes().get(2), "kleinere ID", "Regel genannt");
        });
        r.add("Schiedsrichter: notwendiger Wechsel vor freiwilligem, getrennte Lücken werden beide vergeben", () -> {
            LaneChangeArbiter arbiter = new LaneChangeArbiter(2.0, 2.0);
            List<LaneChangeArbiter.Decision> d = arbiter.arbitrate(List.of(
                    new LaneChangeArbiter.Request(1, "R-0", "R-1", 100, 104.5, 10, false, 5),
                    new LaneChangeArbiter.Request(2, "R-2", "R-1", 101, 105.5, 10, true, 9)));
            Check.isTrue(d.get(0).granted() && d.get(0).request().vehicleId() == 2, "V2 (notwendig) zuerst");
            Check.isFalse(d.get(1).granted(), "V1 wartet");
            Check.contains(d.get(1).detail(), "notwendiger Wechsel hat Vorrang", "Grund");
            List<LaneChangeArbiter.Decision> apart = arbiter.arbitrate(List.of(
                    new LaneChangeArbiter.Request(1, "R-0", "R-1", 100, 104.5, 10, false, 5),
                    new LaneChangeArbiter.Request(2, "R-2", "R-1", 120, 124.5, 10, false, 5)));
            Check.isTrue(apart.get(0).granted() && apart.get(1).granted(), "15,5 m Abstand: beide");
            List<LaneChangeArbiter.Decision> closing = arbiter.arbitrate(List.of(
                    new LaneChangeArbiter.Request(1, "R-0", "R-1", 100, 104.5, 14, false, 5),
                    new LaneChangeArbiter.Request(2, "R-2", "R-1", 110, 114.5, 8, false, 5)));
            Check.isFalse(closing.get(1).granted(), "schnellerer Hintermann holt in 2 s 12 m auf: nur einer");
        });
        r.add("Beide Pkw erreichen über die mittlere Spur ihr Ziel – nacheinander und überlappungsfrei", () -> {
            RoadNetwork n = threeLaneNetwork();
            Simulation sim = new Simulation(n, SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED));
            // Start beider Fahrzeuge im selben Vorzustand nebeneinander auf den äußeren Spuren.
            Vehicle a = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, null, "W");
            Vehicle b = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, null, "W");
            sim.planTrip(a.id(), "ziel", 0, 0, "Test", List.of());
            sim.planTrip(b.id(), "ziel", 0, 0, "Test", List.of());
            sim.placeOnLaneForTest(a.id(), "R-0", 60.0);
            sim.placeOnLaneForTest(b.id(), "R-2", 60.0);
            Map<Integer, Integer> changeTicks = new HashMap<>();
            boolean ghostSeen = false;
            for (int t = 0; t < 90; t++) {
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                for (Vehicle v : List.of(a, b)) {
                    if (v.laneChange() != null) {
                        changeTicks.merge(v.id(), 1, Integer::sum);
                        OccupancyIndex occ = OccupancyIndex.build(List.of(a, b).stream()
                                .filter(x -> x.state() == VehicleState.DRIVING).toList(), n);
                        ghostSeen |= occ.on(v.laneChange().sourceLaneId()).stream()
                                .anyMatch(o -> o.vehicle() == v && o.laneChangeGhost());
                    }
                }
            }
            Check.equal(2L, sim.tripStatistics().completedTrips(), "beide angekommen");
            Check.equal(2L, sim.laneChangeCount(), "zwei Wechsel");
            Check.isTrue(ghostSeen, "während des Wechsels belegt das Fahrzeug beide Spuren");
            Check.isTrue(changeTicks.values().stream().allMatch(c -> c >= 1 && c <= 2), "Wechsel dauert 2 s: " + changeTicks);
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Spurwechselkonflikt: V2 wartet")),
                    "Konflikt im Protokoll");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("Überholen eines Fahrrads auf zweispuriger Straße und Rückkehr nach rechts", () -> {
            Simulation sim = new Simulation(overtakingNetwork(), SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED));
            Vehicle bike = sim.addVehicle(VehicleType.BICYCLE, DrivingProfile.REGULAR, "start", null);
            Vehicle car = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            sim.planTrip(bike.id(), "ziel", 0, 0, "Test", List.of());
            sim.planTrip(car.id(), "ziel", 6, 0, "Test", List.of());
            Set<String> purposes = new HashSet<>();
            long carArrival = -1;
            long bikeArrival = -1;
            for (int t = 0; t < 200; t++) {
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                if (car.laneChange() != null) {
                    purposes.add(car.laneChange().purpose());
                }
                if (carArrival < 0 && car.state() == VehicleState.PARKED && car.completedTrips() == 1) {
                    carArrival = sim.clock().tick();
                }
                if (bikeArrival < 0 && bike.state() == VehicleState.PARKED && bike.completedTrips() == 1) {
                    bikeArrival = sim.clock().tick();
                }
            }
            Check.isTrue(purposes.contains("Überholen"), "Wechsel nach links zum Überholen: " + purposes);
            Check.isTrue(purposes.contains("Rechtsfahrgebot"), "danach zurück nach rechts: " + purposes);
            Check.isTrue(carArrival > 0 && bikeArrival > 0 && carArrival < bikeArrival, "Pkw überholt (" + carArrival + " < " + bikeArrival + ")");
            Check.equal(0, bike.laneChangeCount(), "Fahrrad bleibt rechts");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("M5-Szenario: Stau vor der Ampel entsteht und endet; Umleitung erst ab 45 s Ersparnis", () -> {
            Scenario scenario = ScenarioLibrary.byId(ScenarioLibrary.JAM_DETOUR_ID);
            Simulation sim = scenario.createSimulation();
            Map<Integer, Long> switchedAt = new HashMap<>();
            for (int t = 0; t < 700; t++) {
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                for (RerouteRecord rec : sim.rerouteRecords()) {
                    if (rec.switched()) {
                        switchedAt.putIfAbsent(rec.vehicleId(), rec.tick());
                    }
                }
                for (Map.Entry<Integer, Long> e : switchedAt.entrySet()) {
                    Vehicle v = sim.vehicle(e.getKey());
                    if (v.state() == VehicleState.DRIVING && sim.network().segment(v.segmentId()) instanceof Lane lane) {
                        Check.isFalse(lane.road().id().equals("M-K"), v.label() + " fährt nach der Umleitung nicht mehr in den Stau");
                    }
                }
            }
            Check.isTrue(sim.congestion().totalStarted() >= 1, "Stau erkannt");
            Check.isTrue(sim.congestion().activeJams().isEmpty(), "Stau aufgelöst");
            CongestionDetector.Jam first = sim.congestion().finishedJams().get(0);
            Check.equal("M-K", first.roadId(), "vor der Ampel K");
            Check.isTrue(first.peakLengthM() > 50.0, "messbare Länge: " + first.peakLengthM());
            List<RerouteRecord> records = sim.rerouteRecords();
            Check.isTrue(records.stream().anyMatch(x -> !x.switched() && x.decision().savingsS() >= 30 && x.decision().savingsS() < 45),
                    "unterhalb der Schwelle wird geblieben");
            Check.isTrue(records.stream().anyMatch(RerouteRecord::switched), "Umleitung genutzt");
            for (RerouteRecord x : records) {
                Check.equal(x.switched(), x.decision().savingsS() >= 45 - 1e-6, "Schwelle eingehalten: " + x.describe());
                Check.equal(45, x.decision().thresholdS(), "Standardschwelle");
            }
            RerouteRecord sw = records.stream().filter(RerouteRecord::switched).findFirst().orElseThrow();
            Check.equal("B", sw.switchNodeId(), "Wechselknoten B");
            Check.equal(List.of("Q-B", "B-U", "U-V", "V-E"), sw.roadIds(), "gewählte Kantenfolge");
            Check.contains(sw.trigger(), "Stau J", "Auslöser");
            for (int id : switchedAt.keySet()) {
                Vehicle v = sim.vehicle(id);
                Check.equal(VehicleState.PARKED, v.state(), v.label() + " angekommen");
                Check.isTrue(v.route().roadIds().contains("B-U"), v.label() + " fuhr die Umleitung");
            }
            Check.equal(50L, sim.tripStatistics().completedTrips(), "alle Fahrten beendet");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("M5-Szenario mit Schwelle 60 s: dieselben Prognosen, aber keine Umleitung", () -> {
            Scenario scenario = ScenarioLibrary.byId(ScenarioLibrary.JAM_DETOUR_ID);
            Simulation sim = scenario.createSimulation(scenario.config().withRerouteThresholdS(60));
            sim.run(400);
            Check.isTrue(sim.rerouteRecords().stream().noneMatch(RerouteRecord::switched), "Ersparnis unter 60 s");
            Check.isTrue(sim.rerouteRecords().stream().anyMatch(x -> x.decision().savingsS() >= 45), "Ersparnis ≥ 45 s kam vor");
        });
    }
}
