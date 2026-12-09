package de.verkehrssimulation.storage;

import de.verkehrssimulation.simulation.RunMeasurement;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.statistics.TimeSeries;
import de.verkehrssimulation.statistics.TripStatistics;
import de.verkehrssimulation.storage.json.JsonParser;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.nio.file.Files;
import java.nio.file.Path;

/** S14: Ergebnisdatei – Messfenster, Stichproben, Einheiten, Zeitreihen; Laden ohne erneutes Simulieren. */
public final class ResultFileTest {

    private ResultFileTest() {
    }

    public static void register(TestRegistry r) {
        r.add("Ergebnis: Messfenster [von, bis), Hauptstichprobe, Aufwärmfahrten, offene Fahrten und Zeitreihen nachprüfbar", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(1800);
            RunResult res = RunMeasurement.measure(sim, 600, 1800, "Test", "jetzt");
            Check.equal(600L, res.window().fromTick(), "von");
            Check.equal(1800L, res.window().toTick(), "bis");
            long main = 0;
            long warm = 0;
            double sum = 0;
            for (TripStatistics.TripRecord t : sim.tripStatistics().records()) {
                if (t.arrivalTick() >= 600 && t.arrivalTick() < 1800) {
                    if (t.departureTick() >= 600) {
                        main++;
                        sum += t.travelSeconds();
                    } else {
                        warm++;
                    }
                }
            }
            Check.isTrue(main > 0, "Fahrten im Fenster");
            Check.equal(main, res.metric("completedTrips").sampleSize(), "Stichprobengröße");
            Check.near(sum / main, res.metric("averageTravelTime").value(), 1e-9, "Mittel aus den Einzelwerten");
            Check.equal((int) warm, res.samples().warmup(), "Aufwärmfahrten getrennt");
            Check.equal(main + warm, (long) res.metric("throughput").value(), "Durchsatz unabhängig vom Beginn");
            RunResult.Series driving = res.series().get(TimeSeries.Column.DRIVING.ordinal());
            Check.equal(1200, driving.values().size(), "1200 Sekundenwerte");
            Check.equal(601L, driving.firstTick(), "erster Zeitstempel = Ende der Sekunde [600, 601)");
            Check.equal("s", res.metric("averageWaitingTime").unit(), "Einheit");
            Check.isTrue(res.run().signalModes().containsKey("A3"), "Ampelmodus je Kreuzung");
            Check.equal(42L, res.run().seed(), "Startwert");
        });

        r.add("Leere Stichprobe ergibt „keine Daten“ statt 0; Ankunft genau zur Endzeit zählt zum nächsten Fenster", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(300);
            RunResult early = RunMeasurement.measure(sim, 0, 5, "Test", "jetzt");
            Check.isTrue(Double.isNaN(early.metric("averageTravelTime").value()), "kein Mittelwert ohne Fahrt");
            Check.equal(0L, early.metric("averageTravelTime").sampleSize(), "Stichprobe 0");
            Check.equal("keine Daten", de.verkehrssimulation.ui.view.ResultDialogAccess.value(Double.NaN, "s"), "Anzeige");
            TripStatistics.TripRecord first = sim.tripStatistics().records().get(0);
            RunResult until = RunMeasurement.measure(sim, 0, first.arrivalTick(), "Test", "jetzt");
            RunResult after = RunMeasurement.measure(sim, 0, first.arrivalTick() + 1, "Test", "jetzt");
            Check.isTrue(until.samples().completed().stream().noneMatch(t -> t.tripId().equals(first.tripId())), "Endzeit ausgeschlossen");
            Check.isTrue(after.samples().completed().stream().anyMatch(t -> t.tripId().equals(first.tripId())), "eine Sekunde später enthalten");
            Check.throwsException(IllegalArgumentException.class, () -> RunMeasurement.measure(sim, 0, 301, "T", "j"), "Ende nach dem Lauf");
        });

        r.add("Ergebnisdatei: Speichern, Laden ohne Simulation, gleiche Werte; fehlende Werte als null; Ansicht zeigt sie an", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
            sim.run(900);
            RunResult res = RunMeasurement.measure(sim, 0, 900, ProgramInfo.text(), ProgramInfo.now());
            Path file = Files.createTempDirectory("vs-s14-").resolve("ergebnis.json");
            new ProjectFiles().saveResult(file, res);
            String text = Files.readString(file);
            Check.contains(text, "\"kind\": \"result\"", "Dateikennzeichen");
            Check.contains(text, "\"averageTravelTime\"", "Kennzahl mit ID");
            RunResult back = new ProjectFiles().loadResult(file);
            Check.equal(res, back, "identisches Ergebnis nach dem Laden");
            Check.equal(JsonWriter.pretty(ResultCodec.toJson(res)), JsonWriter.pretty(ResultCodec.toJson(back)), "identische Datei");
            String withNull = text.replaceFirst("\"value\": [0-9.]+", "\"value\": null");
            RunResult nullValue = ResultCodec.fromJson(JsonParser.parse(withNull));
            Check.isTrue(Double.isNaN(nullValue.metrics().get(0).value()), "null wird als fehlender Wert gelesen");
            String header = de.verkehrssimulation.ui.view.ResultDialogAccess.header(back);
            Check.contains(header, "referenzstadt", "Karte in der Ansicht");
            Check.contains(header, "Messfenster", "Fenster in der Ansicht");
        });
    }
}
