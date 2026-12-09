package de.verkehrssimulation.statistics;

import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

/** S15: Differenzregeln mit ausgedachten Werten (Vorzeichen, Prozent, Hinweise). */
public final class DifferenceTest {

    private DifferenceTest() {
    }

    private static RunResult.Metric m(String unit, double value, long n) {
        return new RunResult.Metric("x", "Testkennzahl", unit, value, n, "Testdefinition");
    }

    public static void register(TestRegistry r) {
        r.add("Differenz adaptiv − fest: Vorzeichen, Prozent vom festen Wert, keine Hinweise bei gleicher Stichprobe", () -> {
            Comparison.Difference d = Comparison.difference(m("s", 12.0, 100), m("s", 9.0, 100));
            Check.near(-3.0, d.difference(), 1e-12, "adaptiv kürzer → negativ");
            Check.near(-25.0, d.percent(), 1e-12, "−3 / 12 = −25 %");
            Check.equal("Mittel über 191 (fest) bzw. 192 (adaptiv) Fahrten der Hauptstichprobe", Comparison.sampleNote("averageWaitingTime", 191, 192),
                    "welche Fahrten den Mittelwert bilden");
            Check.equal("Höchstwert über 134 (fest) bzw. 142 (adaptiv) Durchfahrten an der Vergleichskreuzung",
                    Comparison.sampleNote("mainMaxWait", 134, 142), "Höchstwert statt Mittel");
            Check.equal("gewichtet mit 22473 (fest) bzw. 20598 (adaptiv) aktiven Fahrzeugsekunden",
                    Comparison.sampleNote("averageSpeed", 22473, 20598), "Gewicht der Geschwindigkeit");
            Check.equal(null, Comparison.sampleNote("restSeconds", 0, 1166), "Summe ohne Hinweis");
            Check.equal(null, d.note(), "kein Hinweis");
            Comparison.Difference up = Comparison.difference(m("km/h", 20.0, 100), m("km/h", 25.0, 100));
            Check.near(5.0, up.difference(), 1e-12, "adaptiv schneller → positiv");
            Check.near(25.0, up.percent(), 1e-12, "+25 %");
        });

        r.add("Differenz: Nenner 0, fehlende Stichprobe und ungleiche Fallzahlen werden begründet", () -> {
            Comparison.Difference zero = Comparison.difference(m("Anzahl", 0.0, 0), m("Anzahl", 2.0, 2));
            Check.near(2.0, zero.difference(), 0.0, "absolute Differenz bleibt");
            Check.isTrue(Double.isNaN(zero.percent()), "kein Prozentwert");
            Check.equal("Prozentwert nicht definiert (fester Ausgangswert 0)", zero.note(), "Grund");
            Comparison.Difference none = Comparison.difference(m("s", 30.0, 4), m("s", Double.NaN, 0));
            Check.isTrue(Double.isNaN(none.difference()) && Double.isNaN(none.percent()), "keine Differenz");
            Check.contains(none.note(), "adaptiver Lauf ohne Stichprobe", "Grund");
            Check.contains(none.note(), "Mittel aus 4 (fest) bzw. 0 (adaptiv) Fällen", "Fallzahlen");
            Comparison.Difference sizes = Comparison.difference(m("s", 10.0, 180), m("s", 8.0, 176));
            Check.equal("Mittel aus 180 (fest) bzw. 176 (adaptiv) Fällen", sizes.note(), "unterschiedliche Stichproben");
            Check.equal(180L, sizes.samplesFixed(), "Fälle fest");
            Check.equal(176L, sizes.samplesAdaptive(), "Fälle adaptiv");
            Check.equal(null, Comparison.difference(m("Anzahl", 180, 180), m("Anzahl", 176, 176)).note(),
                    "Zählwerte: Fallzahl ist der Wert selbst, kein Hinweis");
        });
    }
}
