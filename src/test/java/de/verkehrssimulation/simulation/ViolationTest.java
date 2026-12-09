package de.verkehrssimulation.simulation;

import de.verkehrssimulation.statistics.MeasurementLog;
import de.verkehrssimulation.storage.ProjectFiles;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.ui.controller.SimulationController;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.VehicleType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * S16 (Abschnitt 5.2): modellierte Regelverstöße als ausdrücklich benannte Profile. „Zu schnell“ überschreitet das
 * Straßenlimit höchstens um 20 % und nie die Typgrenze; „missachtet Rot“ fährt nur bei freier Konfliktfläche ein; Absicht und
 * Ausführung werden getrennt protokolliert; regeltreue Fahrzeuge verstoßen nie.
 */
public final class ViolationTest {

    private ViolationTest() {
    }

    private static Simulation scenarioRun;

    /** Fehlerszenario S16, einmal 420 s gerechnet. */
    static synchronized Simulation scenarioRun() {
        if (scenarioRun == null) {
            scenarioRun = ScenarioLibrary.byId(ScenarioLibrary.VIOLATIONS_ID).createSimulation();
            scenarioRun.run(420);
        }
        return scenarioRun;
    }

    public static void register(TestRegistry r) {
        r.add("Profile: Verstoßart aus der Profil-ID; gespeicherte Profile bleiben ohne neues Feld lesbar", () -> {
            Check.equal(DrivingProfile.Violation.NONE, DrivingProfile.REGULAR.violation(), "regeltreu");
            Check.equal(DrivingProfile.Violation.NONE, DrivingProfile.ANTICIPATING.violation(), "vorausschauend");
            Check.equal(DrivingProfile.Violation.FOLLOWING, DrivingProfile.INATTENTIVE.violation(), "unaufmerksam");
            Check.equal(DrivingProfile.Violation.SPEEDING, DrivingProfile.byId("SPEEDING").violation(), "zu schnell");
            Check.equal(DrivingProfile.Violation.RED_LIGHT, new DrivingProfile("RED_LIGHT", "missachtet Rot", 1.0, 1.0, false).violation(),
                    "aus der Datei neu erzeugt");
            Check.near(1.2, DrivingProfile.SPEEDING.freeSpeedFactor(), 0.0, "20 % über dem Limit");
            Check.near(0.9, DrivingProfile.ANTICIPATING.freeSpeedFactor(), 0.0, "vorausschauend 0,9");
            Check.near(1.25, DrivingProfile.ANTICIPATING.timeGapFactor(), 0.0, "vorausschauend 1,25-facher Zeitabstand");
        });

        r.add("S16: Fehlverhalten „zu schnell“ – bis 1,2 × Straßenlimit, nie über der Typgrenze, je Straße mit Höchstwert protokolliert", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.VIOLATIONS_ID).createSimulation();
            Map<Integer, Double> maxRatio = new TreeMap<>();
            Map<Integer, Double> maxTypeRatio = new TreeMap<>();
            for (int t = 0; t < 300; t++) {
                sim.run(1);
                for (VehicleSnapshot v : sim.snapshot().vehicles()) {
                    if (v.roadId() != null && v.laneIndex() >= 0 && sim.network().hasRoad(v.roadId())) {
                        maxRatio.merge(v.id(), v.speedMps() / sim.network().road(v.roadId()).speedLimitMps(), Math::max);
                    }
                    maxTypeRatio.merge(v.id(), v.speedMps() / v.type().maxSpeedMps(), Math::max);
                }
            }
            int speeders = 0;
            for (VehicleSnapshot v : sim.snapshot().vehicles()) {
                double ratio = maxRatio.getOrDefault(v.id(), 0.0);
                Check.isTrue(maxTypeRatio.getOrDefault(v.id(), 0.0) <= 1.0 + 1e-9, "V" + v.id() + " höchstens Typgrenze");
                if (v.profileLabel().contains("zu schnell")) {
                    speeders++;
                    Check.isTrue(ratio > 1.15 && ratio <= 1.2 + 1e-6, "V" + v.id() + " fährt bis 20 % zu schnell (" + ratio + ")");
                } else {
                    Check.isTrue(ratio <= 1.0 + 1e-6, "V" + v.id() + " (" + v.profileLabel() + ") hält das Limit (" + ratio + ")");
                }
            }
            Check.equal(2, speeders, "Pkw und Motorrad mit „zu schnell“");
            List<MeasurementLog.Violation> speeding = sim.measurements().violations().stream()
                    .filter(x -> x.kind().equals("SPEEDING")).toList();
            Check.isTrue(speeding.size() >= 4, "je befahrener Straße eine Meldung (" + speeding.size() + ")");
            Check.equal((long) speeding.size(), sim.snapshot().stats().speedingViolations(), "Kennzahl = Einträge");
            Check.isTrue(speeding.stream().allMatch(x -> x.detail().matches("bis \\d+ km/h bei \\d+ km/h")), "Höchstwert und Limit");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("Fehlverhalten „zu schnell“")
                    && e.message().contains("bis 60 km/h bei 50 km/h")), "Protokoll nennt 60 bei 50 km/h");
        });

        r.add("S16: Fehlverhalten „missachtet Rot“ – Absicht und Einfahrt getrennt, nur bei freier Konfliktfläche, keine Kollision", () -> {
            Simulation sim = scenarioRun();
            List<LogEntry> log = sim.logEntries();
            List<MeasurementLog.Violation> red = sim.measurements().violations().stream()
                    .filter(x -> x.kind().equals("RED_LIGHT")).toList();
            Check.isTrue(red.stream().filter(MeasurementLog.Violation::executed).count() >= 2, "mehrere ausgeführte Verstöße");
            for (MeasurementLog.Violation v : red) {
                String vid = "V" + v.vehicleId() + " ";
                int intent = -1;
                int entry = -1;
                for (int i = 0; i < log.size(); i++) {
                    String m = log.get(i).message();
                    if (intent < 0 && m.startsWith("Fehlverhalten (Absicht): " + vid)) {
                        intent = i;
                    }
                    if (entry < 0 && (m.startsWith("Fehlverhalten „missachtet Rot“: " + vid) || m.startsWith("Fehlverhalten ohne Verstoß: " + vid))) {
                        entry = i;
                    }
                }
                Check.isTrue(intent >= 0 && entry > intent, vid + "Absicht vor der Einfahrt protokolliert");
                Check.equal("A3", v.location(), "Knoten");
            }
            Check.equal(sim.snapshot().stats().redLightIntentions(), (long) red.size(), "jede Absicht endet mit Einfahrt oder Grün");
            Check.equal(0L, sim.snapshot().stats().collisionAccidents(), "Konfliktprüfung bleibt: keine Kollision");
            Check.isTrue(log.stream().anyMatch(e -> e.message().contains("fährt bei Rot in A3 ein")
                    && e.message().contains("Konfliktfläche frei")), "Ausführung mit Begründung");
        });

        r.add("Rotfahrer wartet, solange die Konfliktprüfung die Einfahrt verweigert (Grund im Detail), und behält eine erteilte Freigabe", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.VIOLATIONS_ID).createSimulation();
            boolean sawWaitingDespiteIntent = false;
            for (int t = 0; t < 420 && !sawWaitingDespiteIntent; t++) {
                sim.run(1);
                for (VehicleSnapshot v : sim.snapshot().vehicles()) {
                    if (v.profileLabel().contains("missachtet Rot") && v.waitDetail() != null && v.waitDetail().startsWith("Kreuzung A3: V")) {
                        sawWaitingDespiteIntent = true;
                    }
                }
            }
            Check.isTrue(sawWaitingDespiteIntent, "Konfliktfläche belegt → Rotfahrer wartet mit Grund");
        });

        r.add("Regeltreue Läufe: kein Regelverstoß (Lehrlauf 30 min, Fehlverhalten nur im eigenen Szenario)", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(1800);
            Check.equal(0, sim.measurements().violations().size(), "keine Verstöße");
            Check.equal(0L, sim.snapshot().stats().redLightIntentions(), "keine Absichten");
        });

        r.add("Sandbox: Fahrzeug mit vorausschauendem bzw. Fehlverhaltensprofil hinzufügen; Stand mit diesem Befehl speicher- und ladbar", () -> {
            Check.throwsException(IllegalArgumentException.class,
                    () -> new SandboxCommands.AddVehicleWithProfile(VehicleType.CAR, "wohnhof-lindenstrasse", "RASER"), "unbekanntes Profil");
            SimulationController controller = new SimulationController(ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID));
            try {
                controller.submit(new SandboxCommands.AddVehicleWithProfile(VehicleType.CAR, "ersatzparkplatz", "ANTICIPATING"));
                controller.submit(new SandboxCommands.AddVehicleWithProfile(VehicleType.CAR, "ersatzparkplatz", "SPEEDING"));
                for (int i = 0; i < 3; i++) {
                    controller.stepOnce();
                }
                long deadline = System.currentTimeMillis() + 10_000;
                while (controller.snapshot().tick() < 3 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                }
                List<String> labels = controller.snapshot().vehicles().stream().map(VehicleSnapshot::profileLabel).toList();
                Check.isTrue(labels.contains("vorausschauend"), "vorausschauendes Fahrzeug vorhanden");
                Check.isTrue(labels.stream().anyMatch(l -> l.contains("zu schnell")), "Fehlverhalten klar bezeichnet");
                Check.isTrue(controller.snapshot().recentLog().stream().anyMatch(e -> e.message().contains("Profil „vorausschauend“")),
                        "Protokoll nennt das Profil");
                Path file = Files.createTempDirectory("vs-s16-").resolve("stand.json");
                Files.writeString(file, JsonWriter.pretty(controller.captureState()));
                Check.contains(Files.readString(file), "\"command\": \"AddVehicleWithProfile\"", "Befehl im Journal");
                new ProjectFiles().loadState(file, null);
            } finally {
                controller.shutdown();
            }
        });
    }
}
