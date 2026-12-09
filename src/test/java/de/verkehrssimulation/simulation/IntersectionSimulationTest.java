package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Movement;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** S07 im laufenden Kern: Wartezyklus, Stoppschild, Ampel und Konfliktfreiheit. */
public final class IntersectionSimulationTest {

    private IntersectionSimulationTest() {
    }

    /** Unbeschilderte Kreuzung X mit vier gleich langen Armen und Zielen an den Enden. */
    private static RoadNetwork fourWay() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("vier-arme", null);
        b.intersection("X", null, 0, 0, IntersectionControl.RIGHT_BEFORE_LEFT);
        String[][] arms = {{"N", "0", "-100"}, {"O", "100", "0"}, {"S", "0", "100"}, {"W", "-100", "0"}};
        for (String[] a : arms) {
            b.intersection(a[0], null, Double.parseDouble(a[1]), Double.parseDouble(a[2]), IntersectionControl.NONE);
            b.twoWayRoad(a[0], "X", RoadClass.RESIDENTIAL, 1);
            b.place(new Place("p-" + a[0], a[0], PlaceKind.DESTINATION, a[0],
                    new Vec2(Double.parseDouble(a[1]), Double.parseDouble(a[2])), 0));
        }
        return b.build();
    }

    public static void register(TestRegistry r) {
        r.add("Rechts vor links: vier gleichzeitig ankommende Fahrzeuge – Wartezyklus wird nach ältester Anforderung aufgelöst", () -> {
            Simulation sim = new Simulation(fourWay(), SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED));
            String[][] trips = {{"N", "S"}, {"O", "W"}, {"S", "N"}, {"W", "O"}};
            for (String[] t : trips) {
                Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "p-" + t[0], null);
                sim.planTrip(v.id(), "p-" + t[1], 0, 0, "geradeaus", List.of());
            }
            for (int t = 0; t < 120; t++) {
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
            }
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Wartezyklus an X")),
                    "Modellentscheidung im Protokoll");
            Check.equal(4L, sim.tripStatistics().completedTrips(), "alle vier fahren");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("Stoppschild B2: jedes Fahrzeug der Nebenzufahrt steht vor der Einfahrt mindestens 1 s", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            String sideLane = "W2-B2-0";
            Map<Integer, Integer> run = new HashMap<>();
            Map<Integer, Integer> best = new HashMap<>();
            Map<Integer, Vec2> last = new HashMap<>();
            int checked = 0;
            for (int t = 0; t < 900; t++) {
                sim.step();
                for (VehicleSnapshot v : sim.snapshot().vehicles()) {
                    boolean onSide = sideLane.equals(v.segmentId());
                    boolean entered = v.segmentId() != null && sim.network().movements().containsKey(v.segmentId())
                            && sim.network().movement(v.segmentId()).fromLane().id().equals(sideLane) && best.containsKey(v.id());
                    if (onSide || entered) {
                        // Lagen dieses Ticks zuerst auswerten – auch im Tick der Einfahrt.
                        List<VehicleSnapshot.BodyPose> poses = v.poses();
                        for (int i = 1; i < poses.size(); i++) {
                            Vec2 p = poses.get(i).front();
                            Vec2 prev = last.get(v.id());
                            int current = prev != null && prev.distanceTo(p) < 1e-9 ? run.getOrDefault(v.id(), 0) + 1 : 0;
                            run.put(v.id(), current);
                            best.merge(v.id(), current, Math::max);
                            last.put(v.id(), p);
                        }
                    }
                    if (entered) {
                        Check.isTrue(best.get(v.id()) >= 10, v.label() + " stand nur " + best.get(v.id()) + " volle Subschritte");
                        best.remove(v.id());
                        run.remove(v.id());
                        last.remove(v.id());
                        checked++;
                    }
                }
            }
            Check.isTrue(checked >= 3, "mindestens drei Fahrzeuge geprüft (" + checked + ")");
        });
        r.add("Referenzstadt mit Ampeln und Vorfahrt: konfliktfrei, Wartegrund „Ampel“ sichtbar, alle Fahrten enden", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            boolean sawRed = false;
            List<String> redTexts = new ArrayList<>();
            for (int t = 0; t < 1800; t++) {
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                for (Vehicle v : sim.vehicles()) {
                    if (v.state() == VehicleState.DRIVING && v.waitReason() == WaitReason.RED_LIGHT && v.speedMps() < 0.5) {
                        sawRed = true;
                        redTexts.add(v.waitDetail());
                    }
                }
            }
            Check.isTrue(sawRed, "Fahrzeuge warten an roten Ampeln");
            Check.isTrue(redTexts.stream().anyMatch(s -> s.startsWith("wartet vor Ampel A")), "Text nennt die Ampel");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Check.equal(0, sim.snapshot().stats().driving(), "alle wieder geparkt");
            Check.isTrue(sim.tripStatistics().completedTrips() >= 50, "Fahrten abgeschlossen: " + sim.tripStatistics().completedTrips());
        });
        r.add("Ampelanzeige im Snapshot: Zustand, Restzeit und Signalbild je Zufahrtsspur", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(46);
            SimulationSnapshot.SignalView a3 = sim.snapshot().signals().get("A3");
            Check.equal("Nebenrichtung", a3.status().phaseLabel(), "bei t=46 Nebengrün");
            Check.equal(de.verkehrssimulation.traffic.SignalColor.GREEN, a3.laneColors().get("B2-A3-0"), "Nebenzufahrt grün");
            Check.equal(de.verkehrssimulation.traffic.SignalColor.RED, a3.laneColors().get("A2-A3-0"), "Hauptzufahrt rot");
            Movement any = sim.network().movementsBetween("B2-A3", "A3-C1").get(0);
            Check.equal(de.verkehrssimulation.traffic.SignalColor.GREEN, sim.trafficRules().signalOf(any), "Regeln lesen dieselbe Anlage");
        });
    }
}
