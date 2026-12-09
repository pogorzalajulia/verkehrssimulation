package de.verkehrssimulation.experiment;

import de.verkehrssimulation.simulation.RunMeasurement;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.statistics.Comparison;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.traffic.SignalMode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Automatischer Vergleich „fest gegen adaptiv“ ohne Darstellung (S15, Abschnitt 9.2 Nr. 5). Je Startwert entstehen aus
 * demselben vorbereiteten Start zwei unabhängige Läufe im Genauigkeitsmodus (jeder Tick vollständig, keine verworfenen
 * Ticks), beide werden bis zum Messende gerechnet und im selben Fenster ausgewertet. Der manuelle Vergleich in der
 * Oberfläche nutzt dieselben Szenarien ({@link ComparisonScenarios}) und dieselbe Auswertung ({@link #measure}); seine
 * Ergebnisdateien lassen sich deshalb mit denen des automatischen Vergleichs paaren.
 */
public final class ComparisonRunner {

    private ComparisonRunner() {
    }

    /** Fortschritt: Text und Anteil 0–1. */
    public interface Progress {
        void report(String text, double fraction);
    }

    /** Rechnet ein Szenario bis zum Ende seines Messfensters und wertet das Fenster aus. */
    public static RunResult runSingle(Scenario scenario, String program, String savedAt) {
        Scenario.MeasurementWindow w = scenario.window();
        if (w == null) {
            throw new IllegalArgumentException("Szenario " + scenario.id() + " hat kein Messfenster.");
        }
        Simulation sim = scenario.createSimulation();
        sim.run(w.toTick());
        return measure(sim, program, savedAt);
    }

    /** Auswertung eines Laufs im Messfenster seines Szenarios mit der Vergleichskreuzung des Versuchsplans. */
    public static RunResult measure(Simulation sim, String program, String savedAt) {
        Scenario.MeasurementWindow w = sim.origin() == null ? null : sim.origin().window();
        if (w == null) {
            throw new IllegalArgumentException("Lauf ohne Messfenster.");
        }
        if (sim.clock().tick() < w.toTick()) {
            throw new IllegalStateException("Messende Tick " + w.toTick() + " noch nicht erreicht (aktuell " + sim.clock().tick() + ").");
        }
        return RunMeasurement.measure(sim, w.fromTick(), w.toTick(), ExperimentPlan.FOCUS_INTERSECTION, program, savedAt);
    }

    /** Paar für einen Startwert. */
    public static Comparison.Pair pair(Experiment experiment, long seed, String program, String savedAt) {
        RunResult fixed = runSingle(ComparisonScenarios.build(experiment, seed, SignalMode.FIXED), program, savedAt);
        RunResult adaptive = runSingle(ComparisonScenarios.build(experiment, seed, SignalMode.ADAPTIVE), program, savedAt);
        return Comparison.pair(fixed, adaptive);
    }

    /** Vergleich über die angegebenen Startwerte (je Startwert ein Paar, nacheinander gerechnet). */
    public static Comparison compare(Experiment experiment, List<Long> seeds, String program, String savedAt, Progress progress) {
        List<Comparison.Pair> pairs = new ArrayList<>();
        int done = 0;
        for (long seed : seeds) {
            report(progress, experiment.label() + ": Startwert " + seed + " – fest", done / (2.0 * seeds.size()));
            RunResult fixed = runSingle(ComparisonScenarios.build(experiment, seed, SignalMode.FIXED), program, savedAt);
            done++;
            report(progress, experiment.label() + ": Startwert " + seed + " – adaptiv", done / (2.0 * seeds.size()));
            RunResult adaptive = runSingle(ComparisonScenarios.build(experiment, seed, SignalMode.ADAPTIVE), program, savedAt);
            done++;
            pairs.add(Comparison.pair(fixed, adaptive));
        }
        report(progress, "fertig", 1.0);
        return Comparison.of(experiment.key(), experiment.label(), ExperimentPlan.QUESTION, pairs, note(experiment, seeds));
    }

    static String note(Experiment experiment, List<Long> seeds) {
        return "Automatischer Vergleich, Genauigkeitsmodus, Startwerte " + seeds + "; Differenz = adaptiv − fest. Zeigen soll: "
                + experiment.shows() + ". Eine einzelne Simulation belegt keine allgemeine Überlegenheit einer Ampelart.";
    }

    private static void report(Progress p, String text, double fraction) {
        if (p != null) {
            p.report(text, fraction);
        }
    }

    /** Fortschritt als einfache Ausgabe (Kommandozeile). */
    public static Progress printer(Consumer<String> out) {
        return (text, fraction) -> out.accept(Math.round(fraction * 100) + " % – " + text);
    }
}
