package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SimulationTest {

    private SimulationTest() {
    }

    private static Simulation straightWithOneCar() {
        return straightWithOneCar(SimulationConfig.defaults());
    }

    /** Testnetz 8.5 mit einem Pkw am Knoten A und einer Fahrt zum „Büro“ an C. */
    static Simulation straightWithOneCar(SimulationConfig config) {
        RoadNetwork n = SampleMaps.testStraight();
        Simulation sim = new Simulation(n, config);
        Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, null, "A");
        sim.planTrip(v.id(), "ziel-buero", 0, 0, "Test", List.of());
        return sim;
    }

    /** Für andere Testklassen des Pakets. */
    static void assertConflictFreeFor(Simulation sim) {
        assertConflictFree(sim);
    }

    /** Prüft nach jedem Tick: keine zwei konfligierenden Fahrbeziehungen gleichzeitig freigegeben oder befahren. */
    private static void assertConflictFree(Simulation sim) {
        RoadNetwork n = sim.network();
        List<String> reserved = new ArrayList<>(sim.reservations().copy().keySet());
        for (int i = 0; i < reserved.size(); i++) {
            for (int j = i + 1; j < reserved.size(); j++) {
                Check.isFalse(n.conflictsOf(reserved.get(i)).contains(reserved.get(j)),
                        "t=" + sim.clock().tick() + ": konfligierende Freigaben " + reserved.get(i) + " / " + reserved.get(j));
            }
        }
        for (Vehicle v : sim.vehicles()) {
            if (v.state() == VehicleState.DRIVING && n.movements().containsKey(v.segmentId())) {
                Check.isTrue(sim.reservations().holds(v.id(), v.segmentId()),
                        v.label() + " befährt " + v.segmentId() + " ohne Freigabe");
            }
        }
    }

    public static void register(TestRegistry r) {
        r.add("Ein Schritt = genau 1 s Modellzeit mit 10 Subschritten", () -> {
            Simulation sim = straightWithOneCar();
            Check.equal("06:00:00", sim.snapshot().timeOfDayText(), "Startzeit");
            sim.step();
            Check.equal(1L, sim.clock().tick(), "Tick");
            Check.equal("06:00:01", sim.snapshot().timeOfDayText(), "Uhrzeit");
            VehicleSnapshot v = sim.snapshot().vehicle(1);
            Check.equal(11, v.poses().size(), "Startlage + 10 Subschritt-Lagen");
            Check.isTrue(v.speedMps() > 0, "fährt an");
        });
        r.add("Teilung 5 und 20 Subschritte ergeben ebenfalls je 1 s", () -> {
            for (int sub : new int[] {5, 20}) {
                Simulation sim = straightWithOneCar(SimulationConfig.defaults().withSubStepsPerSecond(sub));
                sim.run(3);
                Check.equal(3L, sim.clock().tick(), "Tick bei " + sub);
                Check.equal(sub + 1, sim.snapshot().vehicle(1).poses().size(), "Lagen bei " + sub);
            }
        });
        r.add("Kantenwechsel überträgt die Restbewegung (8 m: 3 m + 2 m Kreuzung + 3 m)", () -> {
            Simulation sim = straightWithOneCar();
            sim.step();
            Vehicle v = sim.vehicle(1);
            double laneLength = sim.network().lane("AB-0").lengthM();
            v.moveWithinSegment(laneLength - 3.0, 8.0, 0.0, 0.0);
            sim.reservations().reserve("gerade-B", v.id());
            Movement m = sim.network().movement("gerade-B");
            Check.near(2.0, m.lengthM(), 1e-9, "Kreuzungsstück 2 m");
            double before = v.tripDistanceM();
            sim.moveWithAccelerationForTest(v, 0.0, 1.0);
            Check.equal("BC-0", v.segmentId(), "neue Spur");
            Check.near(3.0, v.frontPositionM(), 1e-9, "Restbewegung auf BC-0");
            Check.near(8.0, v.speedMps(), 0.0, "Geschwindigkeit");
            Check.near(8.0, v.tripDistanceM() - before, 1e-9, "zurückgelegt");
            Check.equal(1, v.routeIndex(), "Routenindex auf BC");
            Check.equal(List.of(new Vehicle.TrailEntry("gerade-B", m.lengthM())), v.trail(), "Heck steht noch auf der Kreuzung");
        });
        r.add("Ohne Freigabe hält das Fahrzeug an der Haltelinie statt durchzuspringen", () -> {
            Simulation sim = straightWithOneCar();
            sim.step();
            Vehicle v = sim.vehicle(1);
            double laneLength = sim.network().lane("AB-0").lengthM();
            v.moveWithinSegment(laneLength - 3.0, 8.0, 0.0, 0.0);
            // Die kurze Teststrecke liegt im Anfragehorizont: die reguläre Freigabe für diesen Prüffall entziehen.
            sim.reservations().releaseAll(v.id());
            sim.moveWithAccelerationForTest(v, 0.0, 1.0);
            Check.equal("AB-0", v.segmentId(), "bleibt vor der Kreuzung");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("ohne Freigabe")), "protokolliert");
            Check.near(laneLength, v.frontPositionM(), 1e-9, "an der Haltelinie");
            Check.near(0.0, v.speedMps(), 0.0, "steht");
        });
        r.add("Ein Fahrzeug vor seiner Abfahrtszeit bleibt am Startort", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            Simulation sim = new Simulation(n, SimulationConfig.defaults());
            Vehicle added = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "ziel-W", null);
            sim.planTrip(added.id(), "ziel-O", 1000, 0, "Test", List.of());
            sim.run(30);
            VehicleSnapshot v = sim.snapshot().vehicle(1);
            Check.equal(VehicleState.PARKED, v.state(), "wartet geparkt");
            Check.equal(1000L, v.nextDepartureTick(), "nächste Abfahrt sichtbar");
            Check.equal("W", v.locationIntersectionId(), "am Start");
            Check.isTrue(v.poses().isEmpty(), "nicht auf der Fahrbahn");
        });
        r.add("M3: zwei Fahrzeuge fahren sofort los und erreichen unterschiedliche Ziele", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            Check.equal(15, sim.snapshot().stats().fleetSize(), "15 Pkw");
            sim.step();
            Check.equal(2, sim.snapshot().stats().driving(), "zwei im ersten Abschnitt unterwegs");
            sim.run(120);
            Vehicle v1 = sim.vehicle(1);
            Vehicle v2 = sim.vehicle(2);
            Check.equal(VehicleState.PARKED, v1.state(), "V1 angekommen und geparkt");
            Check.equal(VehicleState.PARKED, v2.state(), "V2 angekommen und geparkt");
            Check.equal(1, v1.completedTrips(), "eine Fahrt");
            Check.equal("O", v1.locationIntersectionId(), "V1 im Osten (feste Folge W → K → O)");
            Check.equal("N", v2.locationIntersectionId(), "V2 im Norden (berechnet S → K → N)");
            Check.isTrue(v1.route().fixed() && !v2.route().fixed(), "fest bzw. berechnet");
            Check.equal(List.of("S-K", "K-N"), v2.route().roadIds(), "berechneter Weg");
        });
        r.add("M3: alle 15 Fahrzeuge kommen an, ohne Überlappung und ohne Konflikt", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            for (int t = 0; t < 400; t++) {
                sim.step();
                assertConflictFree(sim);
            }
            Check.equal(15L, sim.tripStatistics().completedTrips(), "abgeschlossene Fahrten");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            for (Vehicle v : sim.vehicles()) {
                Check.equal(v.trip().destination().accessIntersectionId(), v.locationIntersectionId(), v.label() + " am eigenen Ziel");
            }
            Check.isTrue(Double.isFinite(sim.tripStatistics().averageTravelSeconds()), "mittlere Fahrzeit vorhanden");
        });
        r.add("Gleichzeitige Abfahrt an derselben Einfahrt: nacheinander, ohne Überlappung", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            sim.run(60);
            Vehicle v5 = sim.vehicle(5);
            Vehicle v6 = sim.vehicle(6);
            Check.equal(12L, v5.departureTick(), "V5 startet planmäßig");
            Check.isTrue(v6.departureTick() > v5.departureTick(), "V6 wartet auf freie Einfahrt (" + v6.departureTick() + ")");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Check.equal(1L, sim.snapshot().stats().departuresDelayed(), "eine verzögerte Abfahrt protokolliert");
        });
        r.add("Unverbundene feste Strecke: konkrete Meldung, Fahrzeug bleibt in der Flotte und fährt nicht", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            Simulation sim = new Simulation(n, SimulationConfig.defaults());
            Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "ziel-W", null);
            sim.planTrip(v.id(), "ziel-N", 0, 0, "Test", List.of("W-K", "S-K"));
            sim.run(20);
            Check.equal(VehicleState.PARKED, v.state(), "fährt nicht");
            Check.equal(1L, sim.tripStatistics().rejectedTrips(), "als nicht angetreten gezählt");
            Check.contains(v.waitDetail(), "Nicht zusammenhängend", "Grund sichtbar");
            Check.equal(1, sim.snapshot().stats().fleetSize(), "bleibt Teil der Flotte");
        });
        r.add("Reproduzierbarkeit: zwei Läufe ergeben identische Zustände", () -> {
            Simulation a = ScenarioLibrary.starter().createSimulation();
            Simulation b = ScenarioLibrary.starter().createSimulation();
            a.run(150);
            b.run(150);
            for (int id = 1; id <= 15; id++) {
                VehicleSnapshot va = a.snapshot().vehicle(id);
                VehicleSnapshot vb = b.snapshot().vehicle(id);
                Check.equal(va.state(), vb.state(), "Zustand V" + id);
                Check.equal(va.segmentId(), vb.segmentId(), "Stück V" + id);
                Check.equal(va.frontPositionM(), vb.frontPositionM(), "Position V" + id);
            }
            List<String> la = new ArrayList<>();
            List<String> lb = new ArrayList<>();
            a.logEntries().forEach(e -> la.add(e.tick() + " " + e.message()));
            b.logEntries().forEach(e -> lb.add(e.tick() + " " + e.message()));
            Check.equal(la, lb, "gleiches Protokoll");
        });
        r.add("Snapshot: jede ID genau einmal, Flotte konstant, Ankunft erzeugt keine neue Instanz", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            for (int t = 0; t < 200; t++) {
                sim.step();
                Set<Integer> ids = new HashSet<>();
                for (VehicleSnapshot v : sim.snapshot().vehicles()) {
                    Check.isTrue(ids.add(v.id()), "doppelte ID " + v.id());
                }
                Check.equal(15, ids.size(), "Flottengröße t=" + t);
            }
        });
        r.add("Befehle wirken an der nächsten Tickgrenze in Eingangsreihenfolge", () -> {
            Simulation sim = straightWithOneCar();
            List<String> seen = new ArrayList<>();
            sim.submit(s -> seen.add("a@" + s.clock().tick()));
            sim.submit(s -> seen.add("b@" + s.clock().tick()));
            sim.schedule(3, s -> seen.add("c@" + s.clock().tick()));
            Check.isTrue(seen.isEmpty(), "nicht sofort");
            sim.step();
            Check.equal(List.of("a@0", "b@0"), seen, "bei t=0");
            sim.run(3);
            Check.equal(List.of("a@0", "b@0", "c@3"), seen, "geplanter Befehl bei t=3");
        });
        r.add("Fehlerhafter Befehl wird protokolliert und ändert den Lauf nicht", () -> {
            Simulation sim = straightWithOneCar();
            sim.submit(s -> {
                throw new IllegalArgumentException("Testfehler");
            });
            sim.step();
            boolean found = sim.logEntries().stream().anyMatch(e -> e.message().contains("abgewiesen: Testfehler"));
            Check.isTrue(found, "Meldung im Protokoll");
            Check.equal(1L, sim.clock().tick(), "Lauf geht weiter");
        });
    }
}
