package de.verkehrssimulation.experiment;

import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.simulation.AccidentDraws;
import de.verkehrssimulation.simulation.DayProfile;
import de.verkehrssimulation.simulation.RunMeasurement;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.statistics.Comparison;
import de.verkehrssimulation.statistics.MeasurementLog;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.statistics.TimeSeries;
import de.verkehrssimulation.storage.ProjectFiles;
import de.verkehrssimulation.storage.ResultCodec;
import de.verkehrssimulation.storage.StateCapture;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.ui.controller.SimulationController;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * S15: Messregeln (Durchfahrten, Einfahrten, streckengewichtete Geschwindigkeit, Grün- und Ruhezeiten), vorbereiteter
 * gemeinsamer Start, Paarvergleich mit Vorzeichen und Hinweisen, Reproduzierbarkeit, manueller gegen automatischen
 * Vergleich und Unabhängigkeit von Darstellung und Ablauftempo.
 */
public final class ComparisonTest {

    private ComparisonTest() {
    }

    private static Comparison.Pair reference;

    /** Referenzpaar „Hauptachse“ mit Startwert 42 (einmal gerechnet, von mehreren Tests gelesen). */
    static synchronized Comparison.Pair referencePair() {
        if (reference == null) {
            reference = ComparisonRunner.pair(Experiment.MAIN_AND_SIDE, 42, "Test", "jetzt");
        }
        return reference;
    }

    static Simulation singleCarThroughK() {
        List<Scenario.VehicleSpawn> spawns = List.of(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "ziel-W", "ziel-O",
                5, List.of(), "Durchfahrt"));
        return new Scenario("einzel", "Einzelfahrt", null, SampleMaps.starterCrossing(), SimulationConfig.defaults().withRandomAccidents(false),
                DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(), List.of(), List.of(), WalkingSetup.none()).createSimulation();
    }

    public static void register(TestRegistry r) {
        r.add("Kreuzungsdurchfahrt: ein Fahrzeug zählt einmal beim Räumen, Einfahrten je gerichteter Straße, Strecke und Tempo", () -> {
            Simulation sim = singleCarThroughK();
            double tripDistance = 0;
            for (int t = 0; t < 120; t++) {
                sim.run(1);
                for (var v : sim.snapshot().vehicles()) {
                    tripDistance = Math.max(tripDistance, v.tripDistanceM());
                }
            }
            List<MeasurementLog.Passage> passages = sim.measurements().passages();
            Check.equal(1, passages.size(), "genau eine Durchfahrt, obwohl das Fahrzeug mehrere Subschritte auf K stand");
            MeasurementLog.Passage p = passages.get(0);
            Check.equal("K", p.intersectionId(), "Knoten");
            Check.equal("W-K", p.approachRoadId(), "Zufahrt");
            Check.isTrue(p.tick() > p.entryTick(), "gezählt nach der Einfahrt, beim Räumen");
            List<String> roads = sim.measurements().roadEntries().stream().map(MeasurementLog.RoadEntry::roadId).toList();
            Check.equal(List.of("W-K", "K-O"), roads, "eine Einfahrt je befahrener Straße");
            var trip = sim.tripStatistics().records().get(0);
            RunResult res = RunMeasurement.measure(sim, 0, 120, "T", "j");
            Check.near(tripDistance, res.metric("distance").value() * 1000.0, 1e-6, "Strecke = vom Fahrzeug selbst gezählter Fahrtweg");
            Check.isTrue(tripDistance > 300 && tripDistance < sim.network().road("W-K").lengthM() + sim.network().road("K-O").lengthM() + 20,
                    "Weg über W-K, K und K-O, Start hinter der Einfahrt, Halt vor dem Straßenende");
            Check.near(3.6 * res.metric("distance").value() * 1000.0 / trip.travelSeconds(), res.metric("averageSpeed").value(), 0.6,
                    "Tempo = Meter ÷ aktive Zeit × 3,6");
            Check.equal(1L, res.details().intersection("K").passages(), "Durchfahrt im Ergebnis");
            Check.equal(List.of("K-O", "W-K"), res.details().mostUsedRoads(), "meistbefahrene Straßen bei Gleichstand alle");
        });

        r.add("Messvertrag: Durchfahrt genau zur Endzeit gehört zum nächsten Fenster", () -> {
            Simulation sim = singleCarThroughK();
            sim.run(120);
            long t = sim.measurements().passages().get(0).tick();
            Check.equal(0L, RunMeasurement.measure(sim, 0, t, "T", "j").details().intersection("K").passages(), "bis t ausgeschlossen");
            Check.equal(1L, RunMeasurement.measure(sim, 0, t + 1, "T", "j").details().intersection("K").passages(), "bis t + 1 enthalten");
            Check.equal(1L, RunMeasurement.measure(sim, t, t + 1, "T", "j").details().intersection("K").passages(), "ab t enthalten");
        });

        r.add("Vorbereiteter Start: Fahrtenplan 3 : 1, gleicher Fingerabdruck für fest und adaptiv, anderer Startwert ändert ihn", () -> {
            Scenario fixed = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.FIXED);
            Scenario adaptive = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.ADAPTIVE);
            Check.equal(fixed.startFingerprint(), adaptive.startFingerprint(), "nur die Ampelsteuerung unterscheidet sich");
            Check.isFalse(fixed.startFingerprint().equals(ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 43, SignalMode.FIXED)
                    .startFingerprint()), "anderer Startwert, andere Ausgangslage");
            Check.isFalse(fixed.startFingerprint().equals(ComparisonScenarios.build(Experiment.CONSTRUCTION, 42, SignalMode.FIXED)
                    .startFingerprint()), "zusätzliche Sperrung, andere Ausgangslage");
            Check.equal(fixed.trips(), adaptive.trips(), "identischer Fahrtenplan");
            Check.equal(30, fixed.spawns().size(), "30 Fahrzeuge Referenzmischung");
            List<Scenario.TripSpec> through = fixed.trips().stream().filter(t -> t.purpose().startsWith("Versuch")).toList();
            for (int k = 0; k < through.size(); k++) {
                boolean side = through.get(k).purpose().contains("Neben");
                Check.equal(k % 4 == 3, side, "Anforderung " + k + ": drei Haupt, eine Neben");
                if (k > 0) {
                    Check.isTrue(through.get(k).departureSecond() >= through.get(k - 1).departureSecond() + 10, "gestaffelt (≥ 10 s)");
                }
            }
            Check.isTrue(through.get(through.size() - 1).departureSecond() < ExperimentPlan.END_TICK, "Anforderungen bis 07:10");
            Map<Integer, String> last = new TreeMap<>();
            for (Scenario.TripSpec t : through) {
                Check.isFalse(t.destinationPlaceId().equals(last.get(t.vehicleId())), "V" + t.vehicleId() + " pendelt zwischen zwei Zielen");
                last.put(t.vehicleId(), t.destinationPlaceId());
            }
            Check.equal(new Scenario.MeasurementWindow(600, 4200), fixed.window(), "Fenster 06:10–07:10");
            Check.equal(6 * 3600, fixed.config().startSecondOfDay(), "Start 06:00");
            Check.isFalse(fixed.config().randomAccidents(), "kontrollierter Vergleich ohne Zufallsunfälle");
            Check.isTrue(fixed.spawns().stream().allMatch(s -> s.profile() == DrivingProfile.REGULAR), "keine regelwidrige Fahrweise");
            Check.equal(15, ComparisonScenarios.build(Experiment.LOW_TRAFFIC, 42, SignalMode.FIXED).spawns().size(), "schwacher Verkehr: 15");
        });

        r.add("S15-Abnahme: Paarvergleich Hauptachse (Startwert 42) – gleiche Ausgangslage, Differenz adaptiv − fest an den Einzelwerten nachprüfbar", () -> {
            Comparison.Pair p = referencePair();
            Check.equal(p.fixed().run().startFingerprint(), p.adaptive().run().startFingerprint(), "derselbe vorbereitete Start");
            Check.equal("FIXED", p.fixed().run().uniformSignalMode(), "fest");
            Check.equal("ADAPTIVE", p.adaptive().run().uniformSignalMode(), "adaptiv");
            Check.equal(600L, p.fixed().window().fromTick(), "Fenster ab 06:10");
            Check.equal("06:10:00", p.fixed().window().from(), "Uhrzeit");
            Check.equal("07:10:00", p.fixed().window().to(), "Ende");
            for (RunResult side : List.of(p.fixed(), p.adaptive())) {
                double sum = side.samples().completed().stream().mapToDouble(t -> t.waitingSeconds()).sum();
                Check.near(sum / side.samples().completed().size(), side.metric("averageWaitingTime").value(), 1e-9,
                        "Mittel aus den gespeicherten Einzelfahrten");
                Check.isTrue(side.samples().completed().stream().allMatch(t -> t.departureTick() >= 600 && t.arrivalTick() < 4200),
                        "Hauptstichprobe: Beginn und Ankunft im Fenster");
            }
            Comparison.Difference d = p.difference("averageWaitingTime");
            Check.near(p.adaptive().metric("averageWaitingTime").value() - p.fixed().metric("averageWaitingTime").value(), d.difference(), 1e-12,
                    "Differenz = adaptiv − fest");
            Check.near(100.0 * d.difference() / d.fixed(), d.percent(), 1e-9, "Prozent = 100 × Differenz / fest");
            Comparison.Difference side = p.difference("sideWait");
            Check.isTrue(side != null && side.samplesFixed() > 0 && side.samplesAdaptive() > 0, "Nebenrichtung an A3 mit Stichprobe");
            Check.isTrue(p.fixed().details().intersection("A3").greenPhases() > 90, "feste Steuerung: Umlauf 70 s → rund 103 Grünzeiten je Stunde");
            Check.isTrue(p.adaptive().details().intersection("A3").restSeconds() > 0, "adaptive Ruhe bei fehlender Anforderung");
            Check.isTrue(p.fixed().metric("throughput").value() > 150, "Durchsatz im Fenster");
            Check.near(0.0, p.fixed().metric("violations").value(), 0.0, "regeltreue Fahrweise im Vergleich: kein Verstoß");
            Check.near(0.0, p.adaptive().metric("violations").value(), 0.0, "auch adaptiv kein Verstoß");
            Comparison.Difference zero = p.difference("cancelledTrips");
            Check.contains(String.valueOf(zero.note()), "Prozentwert nicht definiert", "Grund bei Nenner 0");
            Comparison.Difference none = p.difference("emergencyResponse");
            Check.contains(String.valueOf(none.note()), "ohne Stichprobe", "Grund bei fehlender Stichprobe");
            Check.isTrue(Double.isNaN(none.difference()), "keine Differenz ohne Stichprobe");
        });

        r.add("Grünzeiten an A3: fest mit leeren Grünzeiten bei schwachem Verkehr, adaptiv ohne leere Grünzeit, dafür Ruhe", () -> {
            Comparison.Pair p = ComparisonRunner.pair(Experiment.LOW_TRAFFIC, 42, "Test", "jetzt");
            RunResult.IntersectionStats f = p.fixed().details().intersection("A3");
            RunResult.IntersectionStats a = p.adaptive().details().intersection("A3");
            Check.isTrue(f.signalized() && a.signalized(), "Ampelkreuzung");
            Check.isTrue(f.emptyGreenPhases() > f.greenPhases() / 3, "fest: viele Grünzeiten ohne Fahrzeug (" + f.emptyGreenPhases() + " von "
                    + f.greenPhases() + ")");
            Check.equal(0L, f.restSeconds(), "fest: keine Ruhe");
            Check.equal(0L, a.emptyGreenPhases(), "adaptiv: Grün nur auf Anforderung");
            Check.isTrue(a.restSeconds() > 1800, "adaptiv: überwiegend Ruhe (" + a.restSeconds() + " s)");
            Check.isTrue(a.restSeconds() <= 3600, "Ruhe ≤ Fensterlänge");
            Check.equal(f.passages(), f.main().passages() + f.side().passages(), "Durchfahrten = Haupt + Neben");
        });

        r.add("Baustelle: 06:25–06:40 keine Einfahrt nach A2-A3, Ausweichverkehr über andere Straßen, danach wieder befahren", () -> {
            Simulation sim = ComparisonScenarios.build(Experiment.CONSTRUCTION, 42, SignalMode.FIXED).createSimulation();
            sim.run(3000);
            long during = sim.measurements().roadEntries().stream()
                    .filter(e -> e.roadId().equals("A2-A3") && e.tick() > 1500 && e.tick() < 2400).count();
            long after = sim.measurements().roadEntries().stream()
                    .filter(e -> e.roadId().equals("A2-A3") && e.tick() >= 2400).count();
            Check.equal(0L, during, "gesperrt: keine neue Einfahrt");
            Check.isTrue(after > 0, "nach der Freigabe wieder befahren (" + after + ")");
            Simulation base = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.FIXED).createSimulation();
            base.run(2400);
            for (String road : List.of("A2-B1", "B1-B2", "B2-A3")) {
                long detour = sim.measurements().roadEntries().stream().filter(e -> e.roadId().equals(road) && e.tick() > 1500 && e.tick() < 2400)
                        .count();
                long normal = base.measurements().roadEntries().stream().filter(e -> e.roadId().equals(road) && e.tick() > 1500).count();
                Check.isTrue(detour >= normal + 8, "Ausweichroute A2 → B1 → B2 → A3, " + road + ": " + detour + " statt " + normal + " Einfahrten");
            }
        });

        r.add("Wetter und Einsatz: gleicher Unfall in beiden Läufen, Anfahrtszeiten und Platzmachen mit registrierter Ursache", () -> {
            Comparison.Pair p = ComparisonRunner.pair(Experiment.WEATHER_EMERGENCY, 42, "Test", "jetzt");
            Check.equal(1, p.fixed().details().accidents().size(), "ein vorgeplanter Unfall");
            RunResult.Accident f = p.fixed().details().accidents().get(0);
            RunResult.Accident a = p.adaptive().details().accidents().get(0);
            Check.equal(List.of(f.eventId(), f.cause(), f.severity(), f.location()), List.of(a.eventId(), a.cause(), a.severity(), a.location()),
                    "gleicher Unfall: Ereignis, Ursache, Schwere, Ort");
            Check.isTrue(f.startTick() >= 1800 && a.startTick() >= 1800 && f.startTick() < 1900 && a.startTick() < 1900,
                    "ab 06:30 fällig, ausgelöst beim nächsten Fahrzeug an der Stelle (" + f.startTick() + " / " + a.startTick() + ")");
            for (RunResult side : List.of(p.fixed(), p.adaptive())) {
                Check.isTrue(side.details().emergencyArrivals().size() >= 3, "Einsatzfahrzeuge angekommen");
                Check.isTrue(side.metric("emergencyResponse").value() > 0, "Anfahrtszeit gemessen");
                Check.isTrue(side.details().yields().stream().allMatch(y -> y.cause().contains("erkannt über")), "Ursache registriert");
                Check.equal("FOG", side.run().weather(), "Nebel ab 06:20 (Wetter am Messende)");
                Check.equal("PLAN", side.run().weatherMode(), "vorbereiteter Wetterplan in beiden Läufen");
            }
            Check.isTrue(p.difference("emergencyResponse") != null, "Differenz der Anfahrtszeit");
        });

        r.add("Rückstau je Zufahrt: stehende Reihe ab Haltelinie je Sekunde gemessen, Kennzahl = Höchstwert im Fenster", () -> {
            Simulation sim = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.FIXED).createSimulation();
            sim.run(ExperimentPlan.END_TICK);
            RunResult res = ComparisonRunner.measure(sim, "Test", "jetzt");
            Check.near(referencePair().fixed().metric("sideQueue").value(), res.metric("sideQueue").value(), 0.0, "wie im Vergleichslauf");
            java.util.Set<String> main = sim.mainAxisApproaches("A3");
            double sideMax = 0;
            double mainMax = 0;
            for (MeasurementLog.QueueSample q : sim.measurements().queueSamples()) {
                Check.isTrue(q.vehicles() >= 1 && q.lengthM() >= q.vehicles() * 1.5 && q.lengthM() <= 15.0 + q.vehicles() * (19.0 + 8.0),
                        "plausible Länge " + q);
                if (q.tick() >= 600 && q.tick() < 4200 && sim.network().road(q.roadId()).toId().equals("A3")) {
                    if (main.contains(q.roadId())) {
                        mainMax = Math.max(mainMax, q.lengthM());
                    } else {
                        sideMax = Math.max(sideMax, q.lengthM());
                    }
                }
            }
            Check.near(sideMax, res.metric("sideQueue").value(), 1e-12, "Höchstwert Nebenrichtung");
            Check.near(mainMax, res.metric("mainQueue").value(), 1e-12, "Höchstwert Hauptrichtung");
            Check.isTrue(sideMax > 4.5, "bei fester Steuerung stehen Fahrzeuge vor Rot (" + sideMax + " m)");
        });

        r.add("Reproduzierbarkeit: derselbe Vergleich ein zweites Mal ergibt dieselben Werte; Datei enthält beide Läufe und Vorzeichen", () -> {
            Comparison.Pair again = ComparisonRunner.pair(Experiment.MAIN_AND_SIDE, 42, "Test", "jetzt");
            Comparison.Pair p = referencePair();
            Check.equal(JsonWriter.compact(ResultCodec.toJson(p.fixed())), JsonWriter.compact(ResultCodec.toJson(again.fixed())), "fest identisch");
            Check.equal(JsonWriter.compact(ResultCodec.toJson(p.adaptive())), JsonWriter.compact(ResultCodec.toJson(again.adaptive())),
                    "adaptiv identisch");
            Comparison c = Comparison.of("hauptachse", "Hauptachse und Nebenstraße", ExperimentPlan.QUESTION, List.of(p), "Test");
            Path file = Files.createTempDirectory("vs-s15-").resolve("vergleich.json");
            new ProjectFiles().saveComparison(file, c);
            ResultCodec.Document doc = new ProjectFiles().loadResultDocument(file);
            Check.isTrue(doc.comparison() != null, "Vergleichsdatei");
            Comparison back = doc.comparison();
            Check.equal(c, back, "identisch nach Speichern und Laden");
            Comparison.Pair bp = back.pairs().get(0);
            Check.near(bp.adaptive().metric("sideWait").value() - bp.fixed().metric("sideWait").value(),
                    bp.difference("sideWait").difference(), 1e-12, "Differenz aus den gespeicherten Einzelläufen nachrechenbar");
            Check.contains(Files.readString(file), "\"fixed\"", "fester Einzellauf gespeichert");
        });

        r.add("Nicht vergleichbare Läufe werden mit Grund abgewiesen (Startwert, Ausgangslage, gemischte Steuerung)", () -> {
            Comparison.Pair p = referencePair();
            RunResult other = ComparisonRunner.runSingle(ComparisonScenarios.build(Experiment.LOW_TRAFFIC, 43, SignalMode.ADAPTIVE), "T", "j");
            IllegalArgumentException e = Check.throwsException(IllegalArgumentException.class, () -> Comparison.pair(p.fixed(), other), "abgewiesen");
            Check.contains(e.getMessage(), "unterschiedliche Ausgangslage", "Fingerabdruck");
            Check.contains(e.getMessage(), "unterschiedliche Startwerte 42 / 43", "Startwert");
            IllegalArgumentException swapped = Check.throwsException(IllegalArgumentException.class,
                    () -> Comparison.pair(p.adaptive(), p.fixed()), "vertauscht");
            Check.contains(swapped.getMessage(), "nicht durchgehend fest", "Steuerung des ersten Laufs");
        });

        r.add("S15-Abnahme: manueller Lauf über die Steuerung (Vergleichslauf, bis Messende) = automatischer Lauf", () -> {
            Scenario s = ComparisonScenarios.build(Experiment.MAIN_AND_SIDE, 42, SignalMode.ADAPTIVE);
            SimulationController controller = new SimulationController(s);
            try {
                controller.setSpeed(10.0);
                controller.start();
                Thread.sleep(300);
                controller.fastForwardTo(ExperimentPlan.END_TICK);
                long deadline = System.currentTimeMillis() + 60_000;
                while ((controller.isFastForwarding() || controller.snapshot().tick() < ExperimentPlan.END_TICK)
                        && System.currentTimeMillis() < deadline) {
                    Thread.sleep(50);
                }
                Check.equal(ExperimentPlan.END_TICK, controller.snapshot().tick(), "bis Messende gerechnet und angehalten");
                RunResult manual = controller.captureScenarioResult();
                RunResult automatic = referencePair().adaptive();
                Check.equal(automatic.run().startFingerprint(), manual.run().startFingerprint(), "derselbe vorbereitete Start");
                Check.equal(JsonWriter.compact(ResultCodec.toJson(automatic)).replaceAll("\"savedAt\": \"[^\"]*\"", "").replaceAll("\"program\": \"[^\"]*\"", ""),
                        JsonWriter.compact(ResultCodec.toJson(manual)).replaceAll("\"savedAt\": \"[^\"]*\"", "").replaceAll("\"program\": \"[^\"]*\"", ""),
                        "gleiche Werte, Stichproben und Zeitreihen trotz Wiedergabetempo und Vorspulen");
                Comparison.Pair mixed = Comparison.pair(referencePair().fixed(), manual);
                Check.near(referencePair().difference("averageWaitingTime").difference(), mixed.difference("averageWaitingTime").difference(),
                        0.0, "manuell und automatisch gepaart: dieselbe Differenz");
            } finally {
                controller.shutdown();
            }
        });

        r.add("Kontrolltest: Ablauftempo und Wiedergabe ändern bei gleicher simulierter Dauer nichts am fachlichen Stand", () -> {
            Scenario s = ComparisonScenarios.build(Experiment.LOW_TRAFFIC, 44, SignalMode.FIXED);
            SimulationController controller = new SimulationController(s);
            try {
                controller.setSpeed(10.0);
                controller.start();
                long deadline = System.currentTimeMillis() + 30_000;
                while (controller.snapshot().tick() < 25 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                }
                controller.pause();
                controller.setSpeed(0.5);
                for (int i = 0; i < 7; i++) {
                    controller.stepOnce();
                }
                JsonValue.Obj shown = controller.atTickBoundary(() -> {
                    java.lang.reflect.Field f = SimulationController.class.getDeclaredField("simulation");
                    f.setAccessible(true);
                    return StateCapture.capture((Simulation) f.get(controller));
                });
                long tick = ((JsonValue.Num) shown.get("tick")).asLongOrNull();
                Simulation headless = s.createSimulation();
                headless.run(tick);
                Check.equal(null, JsonValue.firstDifference(StateCapture.capture(headless), shown, "$"),
                        "gleicher Stand nach " + tick + " s, unabhängig von Tempo und Einzelschritt");
            } finally {
                controller.shutdown();
            }
        });

        r.add("Vorbereitete Zufallsversuche: gleiche Straße und Zeit ergeben in beiden Läufen denselben Versuchswert", () -> {
            double[] a = AccidentDraws.prepared(42, 1200, "A3-A4");
            double[] b = AccidentDraws.prepared(42, 1200, "A3-A4");
            Check.isTrue(java.util.Arrays.equals(a, b), "deterministisch");
            Check.isFalse(java.util.Arrays.equals(a, AccidentDraws.prepared(42, 1260, "A3-A4")), "anderer Zeitpunkt, anderer Wert");
            Simulation fixed = ComparisonScenarios.build(Experiment.RANDOM_ACCIDENTS, 42, SignalMode.FIXED).createSimulation();
            Simulation adaptive = ComparisonScenarios.build(Experiment.RANDOM_ACCIDENTS, 42, SignalMode.ADAPTIVE).createSimulation();
            fixed.run(1500);
            adaptive.run(1500);
            Map<String, Double> uFixed = new TreeMap<>();
            fixed.recentAccidentAttempts().forEach(x -> uFixed.put(x.tick() + "/" + x.roadId(), x.u()));
            int common = 0;
            for (var x : adaptive.recentAccidentAttempts()) {
                Double u = uFixed.get(x.tick() + "/" + x.roadId());
                if (u != null) {
                    common++;
                    Check.near(u, x.u(), 0.0, "Versuchswert " + x.tick() + "/" + x.roadId());
                }
                Check.near(AccidentDraws.prepared(42, x.tick(), x.roadId())[0], x.u(), 0.0, "vorbereiteter Wert");
            }
            Check.isTrue(common > 0, "gemeinsame Versuche vorhanden (" + common + ")");
            RunResult res = RunMeasurement.measure(fixed, 600, 1500, "T", "j");
            List<MeasurementLog.AccidentAttempt> inWindow = fixed.measurements().accidentAttempts().stream()
                    .filter(x -> x.tick() >= 600 && x.tick() < 1500).toList();
            Check.equal((double) inWindow.size(), res.metric("randomAttempts").value(), "Versuche im Fenster gezählt");
            Check.near(inWindow.stream().mapToDouble(MeasurementLog.AccidentAttempt::probability).sum(),
                    res.metric("expectedRandomAccidents").value(), 1e-12, "Erwartungswert = Summe der p");
            Check.isTrue(inWindow.stream().allMatch(x -> x.probability() <= 0.02), "p höchstens 0,02");
            Check.equal(0L, fixed.randomStreams().get(4).drawCount(), "Ereignisstrom wird für vorbereitete Versuche nicht verbraucht");
        });

        r.add("Zeitreihen: Strecke und aktive Zeit je Sekunde; Geschwindigkeitskennzahl daraus nachrechenbar", () -> {
            Comparison.Pair p = referencePair();
            RunResult.Series distance = p.fixed().series(TimeSeries.Column.DISTANCE.name());
            RunResult.Series active = p.fixed().series(TimeSeries.Column.ACTIVE_TIME.name());
            Check.equal(3600, distance.values().size(), "3.600 Sekundenwerte");
            double sd = distance.values().stream().mapToDouble(Double::doubleValue).sum();
            double sa = active.values().stream().mapToDouble(Double::doubleValue).sum();
            Check.near(3.6 * sd / sa, p.fixed().metric("averageSpeed").value(), 1e-9, "Kennzahl aus den gespeicherten Zeitreihen");
            List<Double> driving = new ArrayList<>(p.fixed().series(TimeSeries.Column.DRIVING.name()).values());
            for (int i = 1; i < driving.size(); i++) {
                Check.isTrue(active.values().get(i) >= 0 && active.values().get(i) <= driving.get(i - 1) + driving.get(i) + 1e-9,
                        "aktiv in Sekunde " + i + " nur, wer zu Beginn oder am Ende im Netz fuhr");
            }
        });

        r.add("Aktive Fahrzeugzeit: Halt an einer Haltestelle zählt nicht, die Fahrt dorthin schon", () -> {
            Scenario base = ComparisonScenarios.build(Experiment.LOW_TRAFFIC, 42, SignalMode.FIXED);
            Simulation sim = new Scenario("bus", "nur Bus", null, base.network(), base.config(), base.dayProfile(), null,
                    List.of(Scenario.VehicleSpawn.stationed(VehicleType.BUS, de.verkehrssimulation.map.ReferenceCityMap.BUS_TERMINUS)),
                    base.weather(), List.of(), List.of(), WalkingSetup.none()).createSimulation();
            boolean before = false;
            int dwellSeconds = 0;
            double drivingActive = 0;
            for (int t = 0; t < 900; t++) {
                sim.run(1);
                boolean atStop = sim.snapshot().vehicles().stream()
                        .anyMatch(v -> v.waitReason() == de.verkehrssimulation.vehicle.WaitReason.TRANSIT_STOP);
                double active = sim.timeSeries().value(TimeSeries.Column.ACTIVE_TIME, sim.timeSeries().size() - 1);
                if (before && atStop) {
                    dwellSeconds++;
                    Check.near(0.0, active, 1e-12, "Sekunde " + sim.snapshot().tick() + " ganz am Halt");
                } else {
                    drivingActive += active;
                }
                before = atStop;
            }
            Check.isTrue(dwellSeconds > 100, "Haltezeiten vorhanden (" + dwellSeconds + " s)");
            Check.isTrue(drivingActive > 100, "Fahrzeit zwischen den Halten zählt (" + drivingActive + " s)");
        });
    }
}
