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
import de.verkehrssimulation.traffic.SignalColor;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.traffic.sensor.SensorReading;
import de.verkehrssimulation.traffic.sensor.SensorType;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** S09 im laufenden Kern: adaptive Ampeln, Sensoren, Moduswahl, Sensor- und Ampelausfall. */
public final class AdaptiveSimulationTest {

    private AdaptiveSimulationTest() {
    }

    /** Ampelkreuzung X mit Hauptachse N–S (Hauptstraße, 250 m) und Nebenrichtung W–O (Wohnstraße, 150 m). */
    static RoadNetwork cross() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("ampelkreuz-sim", null);
        b.intersection("X", null, 0, 0, IntersectionControl.TRAFFIC_LIGHT);
        String[][] arms = {{"N", "0", "-250"}, {"S", "0", "250"}, {"W", "-150", "0"}, {"O", "150", "0"}};
        for (String[] a : arms) {
            double x = Double.parseDouble(a[1]);
            double y = Double.parseDouble(a[2]);
            b.intersection(a[0], null, x, y, IntersectionControl.NONE);
            b.twoWayRoad(a[0], "X", a[0].equals("N") || a[0].equals("S") ? RoadClass.MAIN : RoadClass.RESIDENTIAL, 1);
            b.place(new Place("p-" + a[0], a[0], PlaceKind.DESTINATION, a[0], new Vec2(x * 1.04, y * 1.04), 0));
        }
        return b.build();
    }

    /**
     * Überwacht die Signalfolge aller Fahrbeziehungen eines Knotens: Grün → Gelb (genau 3 s) → Rot,
     * neues Grün frühestens 2 s nach dem letzten Gelbende, nie zwei Phasen gleichzeitig frei.
     */
    static final class SignalSequence {
        private final Map<String, SignalColor> last = new HashMap<>();
        private final Map<String, Integer> yellow = new HashMap<>();
        private long lastYellowEnd = -1000;
        private boolean restartSeen;

        void check(Simulation sim, String node) {
            SignalPlant plant = sim.plants().get(node);
            long t = sim.clock().tick();
            java.util.Set<String> greenPhases = new java.util.TreeSet<>();
            java.util.Set<String> yellowPhases = new java.util.TreeSet<>();
            for (Movement m : sim.network().movements().values()) {
                if (!m.intersectionId().equals(node)) {
                    continue;
                }
                SignalColor now = plant.colorOf(m.id());
                SignalColor before = last.getOrDefault(m.id(), SignalColor.RED);
                if (before == SignalColor.GREEN && now != SignalColor.GREEN && now != SignalColor.OFF) {
                    Check.equal(SignalColor.YELLOW, now, "t=" + t + " " + m.id() + ": Grün → Gelb");
                }
                if (now == SignalColor.YELLOW) {
                    yellow.merge(m.id(), 1, Integer::sum);
                } else if (before == SignalColor.YELLOW) {
                    Check.equal(3, yellow.remove(m.id()), "t=" + t + " " + m.id() + ": Gelb 3 s");
                    lastYellowEnd = t;
                }
                if (now == SignalColor.GREEN && before != SignalColor.GREEN) {
                    Check.isTrue(t - lastYellowEnd >= 2, "t=" + t + " " + m.id() + ": Grün erst nach 2 s Räumzeit");
                }
                if (now == SignalColor.GREEN) {
                    greenPhases.add(plant.phaseLabelOf(m.id()));
                } else if (now == SignalColor.YELLOW) {
                    yellowPhases.add(plant.phaseLabelOf(m.id()));
                }
                last.put(m.id(), now);
            }
            Check.isTrue(greenPhases.size() <= 1, "t=" + t + ": höchstens eine Phase grün " + greenPhases);
            if (!greenPhases.isEmpty()) {
                yellowPhases.addAll(greenPhases);
                Check.isTrue(yellowPhases.size() <= 1, "t=" + t + ": neben Grün kein Gelb einer anderen Phase " + yellowPhases);
            }
            // Beim Wiederanlauf nach Ampelausfall zeigen alle Zufahrten gleichzeitig 3 s Gelb (kein Grün).
            restartSeen |= plant.operation() == SignalPlant.Operation.RESTARTING && yellowPhases.size() > 1;
        }
    }

    public static void register(TestRegistry r) {
        r.add("Lehrlauf adaptiv: konfliktfrei, alle Fahrten enden, weniger Wartezeit als fest, Begründung als Text", () -> {
            Scenario base = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID);
            Simulation adaptive = base.createSimulation(base.config().withSignalMode(SignalMode.ADAPTIVE));
            SignalSequence a3 = new SignalSequence();
            SignalSequence a4 = new SignalSequence();
            boolean sawRank = false;
            for (int t = 0; t < 1800; t++) {
                adaptive.step();
                SimulationTest.assertConflictFreeFor(adaptive);
                a3.check(adaptive, "A3");
                a4.check(adaptive, "A4");
                sawRank |= adaptive.snapshot().signals().get("A3").diagnostics().decision().contains("Rang");
            }
            Check.isTrue(sawRank, "Begründung nennt die Rangzahl");
            Check.equal(0, adaptive.snapshot().stats().driving(), "alle wieder geparkt");
            Check.equal(0L, adaptive.overlapCount(), "keine Überlappung");
            Simulation fixed = base.createSimulation();
            fixed.run(1800);
            Check.equal(fixed.tripStatistics().completedTrips(), adaptive.tripStatistics().completedTrips(), "gleich viele Fahrten");
            Check.isTrue(adaptive.tripStatistics().averageWaitingSeconds() < fixed.tripStatistics().averageWaitingSeconds(),
                    "Ø Wartezeit adaptiv " + adaptive.tripStatistics().averageWaitingSeconds() + " < fest "
                            + fixed.tripStatistics().averageWaitingSeconds());
            Check.equal(2, adaptive.snapshot().stats().adaptiveSignals(), "beide Anlagen adaptiv");
        });
        r.add("Nebenrichtung erhält unter anhaltender Hauptnachfrage eine sichere Phase; die Sensoranzeige erklärt sie", () -> {
            Simulation sim = new Simulation(cross(), SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED)
                    .withSignalMode(SignalMode.ADAPTIVE));
            for (int i = 0; i < 24; i++) {
                Vehicle down = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "p-N", null);
                sim.planTrip(down.id(), "p-S", 3L * i, 0, "Haupt", List.of());
                Vehicle up = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "p-S", null);
                sim.planTrip(up.id(), "p-N", 3L * i + 1, 0, "Haupt", List.of());
            }
            Vehicle side = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "p-W", null);
            sim.planTrip(side.id(), "p-O", 5, 0, "Neben", List.of());
            String sideMove = sim.network().movementsBetween("W-X", "X-O").get(0).id();
            SignalSequence seq = new SignalSequence();
            long sideGreen = -1;
            String reason = null;
            boolean mainDemandAtSwitch = false;
            for (int t = 0; t < 300; t++) {
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                seq.check(sim, "X");
                if (sideGreen < 0 && sim.plants().get("X").colorOf(sideMove) == SignalColor.GREEN) {
                    sideGreen = sim.clock().tick();
                    SignalPlant.Diagnostics d = sim.plants().get("X").diagnostics();
                    reason = d.decision();
                    mainDemandAtSwitch = d.demand().get(0).hasDemand();
                }
            }
            Check.isTrue(sideGreen > 0 && sideGreen < 100, "Nebengrün bei t=" + sideGreen);
            Check.isTrue(mainDemandAtSwitch, "Hauptrichtung hatte beim Wechsel weiterhin Nachfrage");
            Check.contains(reason, "Nebenrichtung (Q=", "Begründung nennt Q, A, W und Rang");
            Check.equal(VehicleState.PARKED, side.state(), "Nebenfahrzeug kam an");
            Check.equal(49L, sim.tripStatistics().completedTrips(), "alle Fahrten beendet");
        });
        r.add("Sensorausfall an A3: Ersatzprogramm, Rückkehr hält Gelb und Räumzeit ein; Protokoll getrennt vom Ampelausfall", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.ADAPTIVE_ID).createSimulation();
            SignalSequence seq = new SignalSequence();
            long fixedFrom = -1;
            long adaptiveAgain = -1;
            for (int t = 0; t < 900; t++) {
                if (t == 200) {
                    sim.submit(new SandboxCommands.SetSensorFailure("A3", null, true));
                }
                if (t == 400) {
                    sim.submit(new SandboxCommands.SetSensorFailure("A3", null, false));
                }
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                seq.check(sim, "A3");
                SignalPlant a3 = sim.plants().get("A3");
                if (fixedFrom < 0 && a3.activeMode() == SignalMode.FIXED) {
                    fixedFrom = sim.clock().tick();
                }
                if (fixedFrom >= 0 && adaptiveAgain < 0 && a3.activeMode() == SignalMode.ADAPTIVE) {
                    adaptiveAgain = sim.clock().tick();
                }
                if (t == 250) {
                    SimulationSnapshot.SignalView view = sim.snapshot().signals().get("A3");
                    Check.isTrue(view.diagnostics().readings().stream().noneMatch(SensorReading::healthy), "alle unbekannt");
                    Check.contains(view.status().mode(), "Ersatzprogramm", "Modus nennt das Ersatzprogramm");
                }
            }
            Check.isTrue(fixedFrom >= 203, "Ersatzprogramm erst nach 3 s ohne Messung (Ausfall t = 200, Wechsel t = " + fixedFrom + ")");
            Check.isTrue(adaptiveAgain > 405, "Rückkehr erst nach 5 s Beobachtbarkeit (t=" + adaptiveAgain + ")");
            Check.equal(SignalMode.FIXED, sim.plants().get("A4").activeMode(), "A4 bleibt fest (Überschreibung)");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.category() == LogEntry.Category.WARNING
                    && e.message().startsWith("Sensorausfall an A3")), "Sensorausfall als Warnung");
            Check.isTrue(sim.logEntries().stream().noneMatch(e -> e.message().startsWith("Ampelausfall")), "kein Ampelausfall");
            Check.equal(1L, sim.snapshot().stats().sensorFailures(), "ein Sensorausfall");
            Check.equal(0L, sim.snapshot().stats().signalFailures(), "kein Ampelausfall gezählt");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("Ampelausfall an A3: Einfahrten warten bis geräumt, dann Vorfahrtsschilder; Wiederanlauf mit Gelb und Räumzeit", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            SignalSequence seq = new SignalSequence();
            boolean sawClearing = false;
            boolean sawDark = false;
            boolean crossedWhileDark = false;
            for (int t = 0; t < 1800; t++) {
                if (t == 100) {
                    sim.submit(new SandboxCommands.SetSignalFailure("A3", true));
                }
                if (t == 300) {
                    sim.submit(new SandboxCommands.SetSignalFailure("A3", false));
                }
                int before = reservationsAt(sim, "A3");
                SignalPlant.Operation op = sim.plants().get("A3").operation();
                sim.step();
                SimulationTest.assertConflictFreeFor(sim);
                seq.check(sim, "A3");
                SignalPlant a3 = sim.plants().get("A3");
                if (op == SignalPlant.Operation.FAILED_CLEARING && a3.operation() == SignalPlant.Operation.FAILED_CLEARING) {
                    sawClearing = true;
                    Check.isTrue(reservationsAt(sim, "A3") <= before, "t=" + t + ": keine neuen Freigaben, solange geräumt wird");
                }
                if (a3.operation() == SignalPlant.Operation.FAILED) {
                    sawDark = true;
                    crossedWhileDark |= reservationsAt(sim, "A3") > 0;
                }
            }
            Check.isTrue(sawDark, "Vorfahrtsbetrieb erreicht");
            Check.isTrue(crossedWhileDark, "Fahrzeuge queren nach Vorfahrtsschildern");
            Check.equal(SignalPlant.Operation.NORMAL, sim.plants().get("A3").operation(), "wieder in Betrieb");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("es gelten die Vorfahrtsschilder")), "Übergang");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Ampel A3 wieder in Betrieb")), "Wiederanlauf");
            Check.equal(1L, sim.snapshot().stats().signalFailures(), "ein Ampelausfall");
            Check.equal(0L, sim.snapshot().stats().sensorFailures(), "getrennt gezählt");
            Check.equal(0, sim.snapshot().stats().driving(), "alle Fahrten enden");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            if (!sawClearing) {
                Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Ampelausfall an A3: Kreuzung geräumt")),
                        "Fläche war sofort frei");
            }
        });
        r.add("Stadtweiter Moduswechsel im Lauf wird an der sicheren Phasengrenze übernommen", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            SignalSequence seq = new SignalSequence();
            long switched = -1;
            for (int t = 0; t < 120; t++) {
                if (t == 10) {
                    sim.submit(new SandboxCommands.SetSignalMode(null, SignalMode.ADAPTIVE));
                }
                sim.step();
                seq.check(sim, "A3");
                if (switched < 0 && sim.plants().get("A3").activeMode() == SignalMode.ADAPTIVE) {
                    switched = sim.clock().tick() - 1;
                }
            }
            Check.equal(45L, switched, "erste Grünphase des festen Umlaufs nach dem Befehl (t = 10) beginnt bei t = 45");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Moduswechsel an A3: fest → adaptiv")),
                    "Protokoll");
            Check.equal(SignalMode.ADAPTIVE, sim.citySignalMode(), "Stadtvorgabe");
        });
        r.add("Schleife bei 1 Subschritt je Sekunde: Durchfahrten erzeugen Impulse; Nebel verkürzt die Kamera auf 30 m", () -> {
            Scenario base = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID);
            Simulation sim = base.createSimulation(base.config().withSubStepsPerSecond(1).withSignalMode(SignalMode.ADAPTIVE));
            int impulses = 0;
            for (int t = 0; t < 600; t++) {
                sim.step();
                for (SensorReading rd : sim.snapshot().signals().get("A3").diagnostics().readings()) {
                    impulses += rd.impulses();
                }
            }
            Check.isTrue(impulses >= 10, "Überfahrtsimpulse trotz grober Teilung: " + impulses);
            sim.setFogForTest(true);
            sim.step();
            SensorReading camera = sim.snapshot().signals().get("A3").diagnostics().readings().stream()
                    .filter(rd -> rd.sensor().type() == SensorType.CAMERA).findFirst().orElseThrow();
            Check.near(30.0, camera.rangeM(), 0.0, "Kamera bei Nebel");
        });
    }

    private static int reservationsAt(Simulation sim, String node) {
        int count = 0;
        for (Map.Entry<String, java.util.SortedSet<Integer>> e : sim.snapshot().reservations().entrySet()) {
            if (sim.network().movement(e.getKey()).intersectionId().equals(node)) {
                count += e.getValue().size();
            }
        }
        return count;
    }
}
