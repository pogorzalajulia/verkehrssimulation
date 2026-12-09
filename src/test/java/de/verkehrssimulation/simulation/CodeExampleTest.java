package de.verkehrssimulation.simulation;

import de.verkehrssimulation.experiment.ComparisonScenarios;
import de.verkehrssimulation.experiment.Experiment;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.SignalColor;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.vehicle.MotionModel;
import de.verkehrssimulation.vehicle.WaitReason;

/**
 * S17: Die beiden Codebeispiele der Essaygrundlage ({@code docs/CODEBEISPIELE.md}) als feste Szenen. Ändert sich das
 * Modell so, dass die im Essay beschriebene Szene anders abläuft, schlägt dieser Test fehl und die Beschreibung muss
 * nachgezogen werden. Szene: Versuch „Hauptachse und Nebenstraße“, Startwert 42 (Menü „Auswertung → Vergleichslauf
 * vorbereiten …“), Kreuzung A3, Zufahrt A4-A3 (Hauptrichtung).
 */
public final class CodeExampleTest {

    private CodeExampleTest() {
    }

    private static boolean holdsGrantFrom(Simulation sim, int vehicleId, String laneId) {
        return sim.reservations().copy().entrySet().stream()
                .anyMatch(e -> e.getValue().contains(vehicleId) && sim.network().movement(e.getKey()).fromLane().id().equals(laneId));
    }

    private static VehicleSnapshot vehicle(Simulation sim, int id) {
        return sim.snapshot().vehicles().stream().filter(v -> v.id() == id).findFirst().orElseThrow();
    }

    public static void register(TestRegistry r) {
        r.add("Codebeispiel 1 (Haltelinie): bei Gelbbeginn verliert V5 64,5 m vor der Linie die Freigabe und hält sanft; V11 ist mit 36,8 m zu nah und fährt bei Gelb durch", () -> {
            Simulation sim = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.FIXED).createSimulation();
            Lane approach = sim.network().lane("A4-A3-0");
            double needed = MotionModel.stoppingDistance(50.0 / 3.6, SimulationConfig.DEFAULT_REACTION_TIME_S, 3.0);
            Check.near(46.0, needed, 0.05, "Anhalteweg bei 50 km/h: 1 s Reaktion + v²/(2 · 3,0 m/s²)");

            sim.run(530);
            Check.equal(SignalColor.GREEN, sim.snapshot().signals().get("A3").laneColors().get("A4-A3-0"), "Tick 530: Hauptrichtung grün");
            VehicleSnapshot v5 = vehicle(sim, 5);
            Check.isTrue(holdsGrantFrom(sim, 5, "A4-A3-0"), "V5 hat die Freigabe");
            Check.near(64.5, approach.lengthM() - v5.frontPositionM(), 0.1, "V5: Abstand zur Linie");
            Check.near(50.0, v5.speedMps() * 3.6, 0.1, "V5: Tempo");
            sim.run(1);
            Check.equal(SignalColor.YELLOW, sim.snapshot().signals().get("A3").laneColors().get("A4-A3-0"), "Tick 531: Gelb");
            Check.isFalse(holdsGrantFrom(sim, 5, "A4-A3-0"), "64,5 m ≥ 46,0 m → Freigabe zurückgenommen");
            Check.equal(WaitReason.RED_LIGHT, vehicle(sim, 5).waitReason(), "Grund „wartet vor Ampel A3, Hauptrichtung gelb“");
            double strongest = 0.0;
            for (int t = 0; t < 20 && vehicle(sim, 5).speedMps() > 0.0; t++) {
                sim.run(1);
                strongest = Math.min(strongest, vehicle(sim, 5).accelerationMps2());
            }
            VehicleSnapshot stopped = vehicle(sim, 5);
            Check.near(0.0, stopped.speedMps(), 1e-9, "V5 steht");
            Check.equal("A4-A3-0", stopped.segmentId(), "vor der Linie");
            Check.isTrue(approach.lengthM() - stopped.frontPositionM() >= SimulationConfig.STOP_LINE_MARGIN_M - 0.05, "Haltelinie nicht überfahren");
            Check.isTrue(strongest >= -1.9, "stärkste Verzögerung " + strongest + " m/s², weit unter der Betriebsbremse 3,0");

            Simulation second = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.FIXED).createSimulation();
            second.run(670);
            Check.equal(SignalColor.GREEN, second.snapshot().signals().get("A3").laneColors().get("A4-A3-0"), "Tick 670: noch grün");
            VehicleSnapshot v11 = vehicle(second, 11);
            Check.near(36.8, approach.lengthM() - v11.frontPositionM(), 0.1, "V11: Abstand zur Linie vor Gelbbeginn");
            second.run(1);
            Check.equal(SignalColor.YELLOW, second.snapshot().signals().get("A3").laneColors().get("A4-A3-0"), "Tick 671: Gelb");
            Check.isTrue(holdsGrantFrom(second, 11, "A4-A3-0"), "36,8 m < 46,0 m → V11 behält die Freigabe");
            second.run(2);
            Check.isTrue(vehicle(second, 11).segmentId().startsWith("m:A4-A3-0"), "Tick 673: V11 auf der Kreuzung");
            Check.equal(SignalColor.YELLOW, second.snapshot().signals().get("A3").laneColors().get("A4-A3-0"), "noch im Gelb (3. Sekunde)");
        });

        r.add("Codebeispiel 2 (Phasenwahl): A3 adaptiv – Tick 834 Gleichstand 1,0 : 1,0 verlängert, Tick 835 Nebenrichtung mit W = 1 s (Rang 1,07) gewinnt; Gelb 3 s, Alles-Rot 2 s, Grün ab Tick 840", () -> {
            Simulation sim = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.ADAPTIVE).createSimulation();
            sim.run(834);
            SimulationSnapshot.SignalView a3 = sim.snapshot().signals().get("A3");
            Check.equal("verlängert: Hauptrichtung (Q=0, A=1, W=0 s → Rang 1,0) ≥ Nebenrichtung (Q=0, A=1, W=0 s → Rang 1,0) (höchstens bis 50 s)",
                    a3.diagnostics().decision(), "Tick 834: Gleichstand → Grün bleibt");
            sim.run(1);
            a3 = sim.snapshot().signals().get("A3");
            Check.equal("Wechsel: Nebenrichtung (Q=0, A=1, W=1 s → Rang 1,1) > Hauptrichtung (Q=0, A=1, W=0 s → Rang 1,0)",
                    a3.diagnostics().decision(), "Tick 835: 1,0 + 1/15 > 1,0");
            Check.equal(SignalColor.YELLOW, a3.laneColors().get("A4-A3-0"), "Hauptrichtung Gelb");
            sim.run(3);
            Check.equal(SignalColor.RED, sim.snapshot().signals().get("A3").laneColors().get("A4-A3-0"), "Tick 838: Alles-Rot");
            Check.equal(SignalColor.RED, sim.snapshot().signals().get("A3").laneColors().get("B2-A3-0"), "Tick 838: Nebenrichtung noch rot");
            sim.run(2);
            Check.equal(SignalColor.GREEN, sim.snapshot().signals().get("A3").laneColors().get("B2-A3-0"), "Tick 840: Nebenrichtung grün");
            Check.isTrue(sim.snapshot().signals().get("A3").diagnostics().decision().startsWith("vorgemerkt: Grün für Nebenrichtung"),
                    "die beim Grünende bestimmte Phase wird bedient");
        });
    }
}
