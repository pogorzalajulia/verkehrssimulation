package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.util.List;

/** S06: Stellplätze, Ersatzparkplatz, Warten, erneute Abfahrt, Sandbox-Flotte. */
public final class ParkingTest {

    private ParkingTest() {
    }

    /**
     * S (Start) – X – M (Markt, 1 Platz); von X geht es zu P (Ersatzparkplatz, 1 Platz) – 141 m
     * Luftlinie vom Markt, also innerhalb des 300-m-Suchradius.
     */
    static RoadNetwork marketNetwork(int marketCapacity, int alternativeCapacity) throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("parktest", null);
        b.intersection("S", null, 0, 0, IntersectionControl.NONE);
        b.intersection("X", null, 100, 0, IntersectionControl.RIGHT_BEFORE_LEFT);
        b.intersection("M", null, 200, 0, IntersectionControl.NONE);
        b.intersection("P", null, 100, 100, IntersectionControl.NONE);
        b.twoWayRoad("S", "X", RoadClass.RESIDENTIAL, 1);
        b.twoWayRoad("X", "M", RoadClass.RESIDENTIAL, 1);
        b.twoWayRoad("X", "P", RoadClass.RESIDENTIAL, 1);
        b.place(new Place("start", "Start", PlaceKind.DESTINATION, "S", new Vec2(-5, 0), 0));
        b.place(new Place("markt", "Markt", PlaceKind.SHOP, "M", new Vec2(205, 0), marketCapacity));
        b.place(new Place("ersatz", "Ersatzparkplatz", PlaceKind.PARKING, "P", new Vec2(100, 105), alternativeCapacity));
        return b.build();
    }

    private static Simulation sim(RoadNetwork n, ParkingProfile profile) {
        return new Simulation(n, SimulationConfig.defaults().withParkingProfile(profile));
    }

    private static void assertBalance(Simulation sim) {
        for (ParkingManager.Occupancy o : sim.parking().occupancy()) {
            Check.equal(o.capacity(), o.free() + o.reserved() + o.occupied(), "Bilanz " + o.name());
            Check.isTrue(o.free() >= 0, "nicht überbelegt: " + o.name());
        }
    }

    public static void register(TestRegistry r) {
        r.add("Stellplatzverwaltung: frei → reserviert → belegt → frei", () -> {
            ParkingManager pm = new ParkingManager(marketNetwork(1, 1), ParkingProfile.LIMITED);
            Check.isTrue(pm.isLimited("markt") && !pm.isLimited("start"), "nur Orte mit Kapazität");
            Check.isTrue(pm.tryReserve("markt", 1, "F1"), "reserviert");
            Check.isFalse(pm.tryReserve("markt", 2, "F2"), "voll");
            Check.equal(ParkingManager.SpaceUse.RESERVED, pm.use("markt", 1).orElseThrow(), "reserviert");
            pm.occupy("markt", 1);
            Check.equal(ParkingManager.SpaceUse.OCCUPIED, pm.use("markt", 1).orElseThrow(), "belegt");
            pm.release("markt", 1);
            Check.equal(1, pm.free("markt"), "wieder frei");
            Check.isTrue(pm.consumeReleaseFlag() && !pm.consumeReleaseFlag(), "Freigabe gemeldet, einmal");
            Check.isFalse(new ParkingManager(marketNetwork(1, 1), ParkingProfile.UNLIMITED).isLimited("markt"), "Profil unbegrenzt");
        });
        r.add("Zwei Pkw konkurrieren um den letzten Platz: genau einer erhält ihn, der andere den Ersatzparkplatz", () -> {
            Simulation sim = sim(marketNetwork(1, 1), ParkingProfile.LIMITED);
            Vehicle v1 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            Vehicle v2 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            TripSchedule.Entry e1 = sim.planTrip(v1.id(), "markt", 0, 300, "Einkauf", List.of());
            TripSchedule.Entry e2 = sim.planTrip(v2.id(), "markt", 0, 300, "Einkauf", List.of());
            sim.step();
            Check.equal("markt", e1.parkingPlaceId(), "V1 (kleinere ID) bekommt den Markt");
            Check.equal("ersatz", e2.parkingPlaceId(), "V2 weicht aus");
            Check.equal("markt", e2.destinationPlaceId(), "ursprüngliches Reiseziel bleibt sichtbar");
            Check.equal(ParkingManager.SpaceUse.RESERVED, sim.parking().use("markt", v1.id()).orElseThrow(), "reserviert");
            assertBalance(sim);
            sim.run(120);
            Check.equal(VehicleState.PARKED, v1.state(), "V1 eingeparkt");
            Check.equal(VehicleState.PARKED, v2.state(), "V2 eingeparkt");
            Check.equal("markt", v1.currentPlaceId(), "V1 am Markt");
            Check.equal("ersatz", v2.currentPlaceId(), "V2 am Ersatzparkplatz");
            Check.equal(ParkingManager.SpaceUse.OCCUPIED, sim.parking().use("markt", v1.id()).orElseThrow(), "belegt");
            Check.equal(ParkingManager.SpaceUse.OCCUPIED, sim.parking().use("ersatz", v2.id()).orElseThrow(), "belegt");
            assertBalance(sim);
            Check.equal(2L, sim.tripStatistics().completedTrips(), "beide Fahrten enden mit dem Einparken");
        });
        r.add("Platzbilanz und IDs stimmen nach Ankunft, Ausweichen und erneuter Abfahrt", () -> {
            Simulation sim = sim(marketNetwork(1, 1), ParkingProfile.LIMITED);
            Vehicle v1 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            Vehicle v2 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            sim.planTrip(v1.id(), "markt", 0, 30, "Einkauf", List.of());
            sim.planTrip(v2.id(), "markt", 0, 30, "Einkauf", List.of());
            sim.planTrip(v1.id(), "start", -1, 0, "nach Hause", List.of());
            sim.planTrip(v2.id(), "start", -1, 0, "nach Hause", List.of());
            for (int t = 0; t < 400; t++) {
                sim.step();
                assertBalance(sim);
            }
            Check.equal(1, sim.vehicle(1).id(), "V1 bleibt V1");
            Check.equal(2, sim.vehicle(2).id(), "V2 bleibt V2");
            Check.equal(2, v1.completedTrips(), "V1 hin und zurück");
            Check.equal(2, v2.completedTrips(), "V2 hin und zurück");
            Check.equal("start", v1.currentPlaceId(), "V1 zurück");
            Check.equal(1, sim.parking().free("markt"), "Markt wieder frei");
            Check.equal(1, sim.parking().free("ersatz"), "Ersatzparkplatz wieder frei");
            Check.equal(2, sim.vehicles().size(), "keine zusätzlichen Instanzen");
        });
        r.add("Ohne Ersatz wartet das Fahrzeug sichtbar vor dem Ziel und parkt nach Freigabe", () -> {
            Simulation sim = sim(marketNetwork(1, 1), ParkingProfile.LIMITED);
            Vehicle v1 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            Vehicle v2 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "ersatz", null); // Ersatzparkplatz ist voll
            Check.equal(0, sim.parking().free("ersatz"), "Ersatzparkplatz belegt");
            sim.planTrip(v1.id(), "markt", 0, 0, "Einkauf", List.of());
            sim.planTrip(v2.id(), "markt", 0, 0, "Einkauf", List.of());
            sim.planTrip(v1.id(), "start", 120, 0, "nach Hause", List.of());
            sim.run(90);
            Check.equal(VehicleState.PARKED, v1.state(), "V1 parkt");
            Check.equal(VehicleState.DRIVING, v2.state(), "V2 steht auf der Zufahrt");
            Check.equal("markt", v2.awaitingParkingPlaceId(), "wartet auf den Markt");
            Check.equal(WaitReason.PARKING_FULL, v2.waitReason(), "Grund");
            Check.contains(v2.waitDetail(), "kein Platz am Zielparkplatz Markt", "Text für die Detailansicht");
            Check.equal(1, sim.snapshot().stats().awaitingParking(), "Kennzahl");
            Check.near(0.0, v2.speedMps(), 0.01, "steht");
            sim.run(60);
            Check.equal(VehicleState.PARKED, v2.state(), "V2 parkt nach Abfahrt von V1");
            Check.equal("markt", v2.currentPlaceId(), "am Markt");
            assertBalance(sim);
        });
        r.add("Unbegrenztes Parkprofil: kein Ausweichen, beide parken am Markt", () -> {
            Simulation sim = sim(marketNetwork(1, 1), ParkingProfile.UNLIMITED);
            Vehicle v1 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            Vehicle v2 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            sim.planTrip(v1.id(), "markt", 0, 0, "Einkauf", List.of());
            sim.planTrip(v2.id(), "markt", 0, 0, "Einkauf", List.of());
            sim.run(120);
            Check.equal("markt", v1.currentPlaceId(), "V1");
            Check.equal("markt", v2.currentPlaceId(), "V2");
            Check.isTrue(sim.parking().occupancy().isEmpty(), "keine begrenzten Plätze");
        });
        r.add("Entfernen während der Fahrt: Fahrt abgebrochen, Reservierung frei, IDs werden nicht neu vergeben", () -> {
            Simulation sim = sim(marketNetwork(1, 1), ParkingProfile.LIMITED);
            Vehicle v1 = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "start", null);
            sim.planTrip(v1.id(), "markt", 0, 0, "Einkauf", List.of());
            sim.run(5);
            Check.equal(VehicleState.DRIVING, v1.state(), "unterwegs");
            Check.equal(0, sim.parking().free("markt"), "Markt reserviert");
            sim.submit(new SandboxCommands.RemoveVehicle(v1.id()));
            sim.step();
            Check.isFalse(sim.hasVehicle(1), "entfernt");
            Check.equal(1L, sim.tripStatistics().cancelledTrips(), "als abgebrochen gezählt");
            Check.equal(0L, sim.tripStatistics().completedTrips(), "nicht als Ankunft");
            Check.equal(1, sim.parking().free("markt"), "Reservierung freigegeben");
            Check.isTrue(sim.reservations().copy().isEmpty(), "Kreuzungsfreigaben gelöst");
            sim.submit(new SandboxCommands.AddVehicle(VehicleType.CAR, "start"));
            sim.step();
            Check.isTrue(sim.hasVehicle(2) && !sim.hasVehicle(1), "neues Fahrzeug erhält die nächste ID");
        });
        r.add("Hinzufügen prüft Standort, Stellplatz und Flottengröße", () -> {
            Simulation sim = ScenarioLibrary.referenceCity(DayProfile.TEACHING).createSimulation();
            int before = sim.vehicles().size();
            sim.submit(new SandboxCommands.AddVehicle(VehicleType.TRAM, "wohnhof-birkenweg"));
            sim.submit(new SandboxCommands.AddVehicle(VehicleType.CAR, "wohnhof-birkenweg"));
            sim.step();
            Check.equal(before + 1, sim.vehicles().size(), "nur der Pkw kommt hinzu");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("kann nicht an Wohnhof Birkenweg")),
                    "Straßenbahn mit Grund abgewiesen");
            for (int i = sim.vehicles().size(); i < Simulation.MAX_FLEET; i++) {
                sim.submit(new SandboxCommands.AddVehicle(VehicleType.BICYCLE, "einfahrt-west"));
            }
            sim.submit(new SandboxCommands.AddVehicle(VehicleType.BICYCLE, "einfahrt-west"));
            sim.step();
            Check.equal(Simulation.MAX_FLEET, sim.vehicles().size(), "höchstens 50");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("bereits 50")), "51. abgewiesen");
        });
    }
}
