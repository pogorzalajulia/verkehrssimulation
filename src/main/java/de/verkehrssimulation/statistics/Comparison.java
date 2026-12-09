package de.verkehrssimulation.statistics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Paarvergleich „fest gegen adaptiv“ (S15, Abschnitt 9.3). Ein Paar besteht aus zwei Einzelläufen mit demselben
 * vorbereiteten Start (gleicher Fingerabdruck der Ausgangslage, gleiches Messfenster), die sich nur in der
 * Ampelsteuerung unterscheiden. Für jede Kennzahl gilt {@code Differenz = adaptiv − fest} in der Einheit der Kennzahl;
 * bei einem festen Ausgangswert ungleich null zusätzlich {@code 100 × Differenz / fest}. Fehlt eine Stichprobe oder ist
 * der Nenner null, nennt der Hinweis den Grund. Über mehrere Startwerte werden Mittelwert und Spannweite der
 * Paardifferenzen gebildet; jedes Paar bleibt einzeln nachvollziehbar.
 *
 * @param experiment Schlüssel des Versuchs (z. B. {@code hauptachse})
 * @param question   Forschungsfrage
 */
public record Comparison(String experiment, String experimentLabel, String question, List<Pair> pairs, List<Summary> summary,
                         String note) {

    public Comparison {
        pairs = List.copyOf(pairs);
        summary = List.copyOf(summary);
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException("Vergleich ohne Paar.");
        }
    }

    /** Ein Startwert mit beiden Einzelläufen und den Differenzen je Kennzahl. */
    public record Pair(long seed, String startFingerprint, RunResult fixed, RunResult adaptive, List<Difference> differences) {
        public Pair {
            differences = List.copyOf(differences);
        }

        public Difference difference(String metricId) {
            for (Difference d : differences) {
                if (d.metricId().equals(metricId)) {
                    return d;
                }
            }
            return null;
        }
    }

    /**
     * Differenz einer Kennzahl.
     *
     * @param difference adaptiv − fest oder {@code NaN}
     * @param percent    100 × Differenz / fest oder {@code NaN}
     * @param note       Erläuterung (Stichprobengrößen, nicht definierter Nenner) oder {@code null}
     */
    public record Difference(String metricId, String label, String unit, double fixed, double adaptive, double difference,
                             double percent, long samplesFixed, long samplesAdaptive, String note) {
    }

    /**
     * Zusammenfassung einer Kennzahl über alle Paare.
     *
     * @param pairs Zahl der Paare mit definierter Differenz
     */
    public record Summary(String metricId, String label, String unit, int pairs, double meanDifference, double minDifference,
                          double maxDifference) {
    }

    // ===== Bildung =====================================================================

    /**
     * Bildet ein Paar und prüft die Vergleichsbedingungen: gleicher Fingerabdruck der Ausgangslage, gleiches Fenster,
     * gleicher Startwert, im einen Lauf alle Anlagen fest, im anderen alle adaptiv.
     *
     * @throws IllegalArgumentException mit dem Grund, wenn die Läufe nicht vergleichbar sind
     */
    public static Pair pair(RunResult fixed, RunResult adaptive) {
        List<String> problems = new ArrayList<>();
        String fpF = fixed.run().startFingerprint();
        String fpA = adaptive.run().startFingerprint();
        if (fpF == null || !fpF.equals(fpA)) {
            problems.add("unterschiedliche Ausgangslage (Fingerabdruck " + shortFp(fpF) + " / " + shortFp(fpA) + ")");
        }
        if (fixed.window().fromTick() != adaptive.window().fromTick() || fixed.window().toTick() != adaptive.window().toTick()) {
            problems.add("unterschiedliche Messfenster [" + fixed.window().fromTick() + ", " + fixed.window().toTick() + ") / ["
                    + adaptive.window().fromTick() + ", " + adaptive.window().toTick() + ")");
        }
        if (fixed.run().seed() != adaptive.run().seed()) {
            problems.add("unterschiedliche Startwerte " + fixed.run().seed() + " / " + adaptive.run().seed());
        }
        if (!"FIXED".equals(fixed.run().uniformSignalMode())) {
            problems.add("erster Lauf ist nicht durchgehend fest gesteuert (" + fixed.run().uniformSignalMode() + ")");
        }
        if (!"ADAPTIVE".equals(adaptive.run().uniformSignalMode())) {
            problems.add("zweiter Lauf ist nicht durchgehend adaptiv gesteuert (" + adaptive.run().uniformSignalMode() + ")");
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Nicht vergleichbar: " + String.join("; ", problems) + ".");
        }
        List<Difference> diffs = new ArrayList<>();
        for (RunResult.Metric mf : fixed.metrics()) {
            RunResult.Metric ma = adaptive.metric(mf.id());
            if (ma != null) {
                diffs.add(difference(mf, ma));
            }
        }
        return new Pair(fixed.run().seed(), fpF, fixed, adaptive, diffs);
    }

    static Difference difference(RunResult.Metric f, RunResult.Metric a) {
        double diff = Double.NaN;
        double pct = Double.NaN;
        List<String> notes = new ArrayList<>();
        if (Double.isNaN(f.value()) || Double.isNaN(a.value())) {
            notes.add("keine Differenz: " + (Double.isNaN(f.value()) ? "fester" : "adaptiver") + " Lauf ohne Stichprobe");
        } else {
            diff = a.value() - f.value();
            if (f.value() != 0.0) {
                pct = 100.0 * diff / f.value();
            } else {
                notes.add("Prozentwert nicht definiert (fester Ausgangswert 0)");
            }
        }
        String sample = sampleNote(f.id(), f.sampleSize(), a.sampleSize());
        if (f.sampleSize() != a.sampleSize() && !f.unit().equals("Anzahl") && sample != null) {
            notes.add(sample);
        }
        return new Difference(f.id(), f.label(), f.unit(), f.value(), a.value(), diff, pct, f.sampleSize(), a.sampleSize(),
                notes.isEmpty() ? null : String.join("; ", notes));
    }

    /**
     * Erklärt bei unterschiedlichen Stichproben, worüber der Wert gebildet ist (Abschnitt 9.3: „welche Fahrten den
     * Mittelwert bilden“). Höchstwerte nennen die Zahl der berücksichtigten Fälle, die streckengewichtete Geschwindigkeit
     * die aktiven Fahrzeugsekunden; Summen über das Fenster (Ruhezeit, Strecke) erhalten keinen Hinweis.
     */
    static String sampleNote(String metricId, long fixed, long adaptive) {
        String counts = fixed + " (fest) bzw. " + adaptive + " (adaptiv)";
        return switch (metricId) {
            case "averageTravelTime", "averageWaitingTime" -> "Mittel über " + counts + " Fahrten der Hauptstichprobe";
            case "maxWaitingTime" -> "Höchstwert über " + counts + " Fahrten der Hauptstichprobe";
            case "mainWait", "sideWait" -> "Mittel über " + counts + " Durchfahrten an der Vergleichskreuzung";
            case "mainMaxWait", "sideMaxWait", "mainQueue", "sideQueue" -> "Höchstwert über " + counts
                    + " Durchfahrten an der Vergleichskreuzung";
            case "averageSpeed" -> "gewichtet mit " + counts + " aktiven Fahrzeugsekunden";
            case "emergencyResponse" -> "Mittel über " + counts + " Einsatzankünfte";
            case "transitDelay" -> "Mittel über " + counts + " Linienfahrten";
            case "restSeconds", "distance" -> null;
            default -> "Mittel aus " + counts + " Fällen";
        };
    }

    /** Vergleich aus mehreren Paaren mit Mittelwert und Spannweite der Differenzen je Kennzahl. */
    public static Comparison of(String experiment, String label, String question, List<Pair> pairs, String note) {
        Map<String, List<Difference>> byMetric = new LinkedHashMap<>();
        for (Pair p : pairs) {
            for (Difference d : p.differences()) {
                byMetric.computeIfAbsent(d.metricId(), k -> new ArrayList<>()).add(d);
            }
        }
        List<Summary> summary = new ArrayList<>();
        for (Map.Entry<String, List<Difference>> e : byMetric.entrySet()) {
            double sum = 0;
            double min = Double.NaN;
            double max = Double.NaN;
            int n = 0;
            for (Difference d : e.getValue()) {
                if (!Double.isNaN(d.difference())) {
                    sum += d.difference();
                    min = Double.isNaN(min) ? d.difference() : Math.min(min, d.difference());
                    max = Double.isNaN(max) ? d.difference() : Math.max(max, d.difference());
                    n++;
                }
            }
            Difference first = e.getValue().get(0);
            summary.add(new Summary(e.getKey(), first.label(), first.unit(), n, n == 0 ? Double.NaN : sum / n, min, max));
        }
        return new Comparison(experiment, label, question, pairs, summary, note);
    }

    public Summary summary(String metricId) {
        for (Summary s : summary) {
            if (s.metricId().equals(metricId)) {
                return s;
            }
        }
        return null;
    }

    private static String shortFp(String fp) {
        return fp == null ? "fehlt" : fp.substring(0, Math.min(12, fp.length()));
    }
}
