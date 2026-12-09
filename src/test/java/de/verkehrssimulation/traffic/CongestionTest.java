package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.ArrayList;
import java.util.List;

/** S08: Stauerkennung nach der 3/30/5-Regel an ihren Grenzen (Prüfkatalog „Stau und Umleitung“). */
public final class CongestionTest {

    private CongestionTest() {
    }

    static final double DT = 0.1;
    static final double CAR = 4.5;
    static final double GAP = 2.0;

    /** {@code count} stehende Pkw hintereinander auf Straße R (200 m), Front des ersten bei 190 m. */
    static List<CongestionDetector.Observation> queue(int count, double speed, double gap) {
        List<CongestionDetector.Observation> list = new ArrayList<>();
        double front = 190.0;
        for (int i = 0; i < count; i++) {
            list.add(new CongestionDetector.Observation(i + 1, "R", 200.0, front - CAR, front, speed));
            front -= CAR + gap;
        }
        return list;
    }

    /** Schreibt {@code seconds} Sekunden in Subschritten fort und wertet an jeder Tickgrenze aus. */
    static List<CongestionDetector.Jam> run(CongestionDetector d, List<CongestionDetector.Observation> obs, int seconds, long startTick) {
        List<CongestionDetector.Jam> started = new ArrayList<>();
        for (int s = 0; s < seconds; s++) {
            for (int k = 0; k < 10; k++) {
                d.accumulate(obs, DT);
            }
            started.addAll(d.evaluate(startTick + s + 1, obs));
        }
        return started;
    }

    public static void register(TestRegistry r) {
        r.add("Zwei stehende Fahrzeuge bilden auch nach 60 s keinen Stau, drei nach genau 30 s", () -> {
            CongestionDetector two = new CongestionDetector();
            Check.isTrue(run(two, queue(2, 0.0, GAP), 60, 0).isEmpty(), "zwei Fahrzeuge: kein Stau");
            CongestionDetector three = new CongestionDetector();
            List<CongestionDetector.Jam> started = run(three, queue(3, 0.0, GAP), 30, 0);
            Check.equal(1, started.size(), "ein Stauereignis");
            Check.equal(30L, started.get(0).startTick(), "Eintritt genau bei 30 s");
            Check.equal(3, started.get(0).vehicles(), "drei qualifizierte Fahrzeuge");
        });
        r.add("29 s reichen nicht, 30 s schon (Subschritte zu 0,1 s)", () -> {
            CongestionDetector d = new CongestionDetector();
            Check.isTrue(run(d, queue(3, 0.0, GAP), 29, 0).isEmpty(), "nach 29 s noch kein Stau");
            Check.near(29.0, d.slowSeconds(1), 1e-9, "Langsamzeit 29 s");
            Check.equal(1, run(d, queue(3, 0.0, GAP), 1, 29).size(), "mit der 30. Sekunde Stau");
        });
        r.add("Genau 5 km/h zählt nicht als langsam, knapp darunter schon (gleiche Umrechnung)", () -> {
            double exact = Units.kmhToMps(5.0);
            Check.near(CongestionDetector.SLOW_SPEED_MPS, exact, 0.0, "Schwelle = 5/3,6 m/s");
            CongestionDetector atLimit = new CongestionDetector();
            Check.isTrue(run(atLimit, queue(3, exact, GAP), 40, 0).isEmpty(), "5 km/h: kein Stau");
            CongestionDetector below = new CongestionDetector();
            Check.equal(1, run(below, queue(3, Math.nextDown(exact), GAP), 40, 0).size(), "unter 5 km/h: Stau");
        });
        r.add("Drei stehende Pkw (4,5 m) mit 2-m-Lücken ergeben 17,5 m Staulänge", () -> {
            CongestionDetector d = new CongestionDetector();
            List<CongestionDetector.Jam> started = run(d, queue(3, 0.0, GAP), 30, 0);
            Check.near(17.5, started.get(0).lengthM(), 1e-9, "Länge");
            Check.near(172.5, started.get(0).fromM(), 1e-9, "hinteres Ende");
            Check.near(190.0, started.get(0).toM(), 1e-9, "vorderes Ende");
        });
        r.add("Lücke über 12 m trennt die Gruppe; genau 12 m verbindet", () -> {
            CongestionDetector joined = new CongestionDetector();
            Check.equal(1, run(joined, queue(3, 0.0, 12.0), 30, 0).size(), "12 m: eine Gruppe");
            CongestionDetector split = new CongestionDetector();
            Check.isTrue(run(split, queue(3, 0.0, 12.1), 30, 0).isEmpty(), "12,1 m: zwei Gruppen zu 2 und 1");
        });
        r.add("Unterbrechung setzt die Serie zurück; Ende und neuer Eintritt zählen je einmal", () -> {
            CongestionDetector d = new CongestionDetector();
            List<CongestionDetector.Observation> standing = queue(3, 0.0, GAP);
            Check.equal(1, run(d, standing, 35, 0).size(), "erster Stau");
            // Das vorderste Fahrzeug fährt kurz mit 6 km/h an: seine Serie beginnt neu, der Stau endet.
            List<CongestionDetector.Observation> moving = new ArrayList<>(standing);
            CongestionDetector.Observation first = standing.get(0);
            moving.set(0, new CongestionDetector.Observation(first.vehicleId(), "R", 200.0, first.rearM(), first.frontM(),
                    Units.kmhToMps(6.0)));
            d.accumulate(moving, DT);
            Check.isTrue(d.evaluate(36, moving).isEmpty(), "kein neuer Stau");
            Check.isTrue(d.activeJams().isEmpty(), "Stau beendet");
            Check.equal(1, d.finishedJams().size(), "Ende protokolliert");
            Check.equal(36L, d.finishedJams().get(0).endTick(), "Endzeit");
            Check.equal(1, run(d, standing, 30, 36).size(), "nach erneuten 30 s ein zweites Ereignis");
            Check.equal(2, d.totalStarted(), "jeder Eintritt zählt genau einmal");
            Check.equal("J2", d.activeJams().get(0).id(), "fortlaufende Kennung");
        });
        r.add("Straßenwechsel beendet die Serie; je Straße und Richtung höchstens ein aktiver Stau", () -> {
            CongestionDetector d = new CongestionDetector();
            List<CongestionDetector.Observation> standing = queue(3, 0.0, GAP);
            run(d, standing, 20, 0);
            List<CongestionDetector.Observation> otherRoad = new ArrayList<>();
            for (CongestionDetector.Observation o : standing) {
                otherRoad.add(new CongestionDetector.Observation(o.vehicleId(), "R2", 200.0, o.rearM(), o.frontM(), 0.0));
            }
            d.accumulate(otherRoad, DT);
            Check.near(DT, d.slowSeconds(1), 1e-9, "neue Serie auf R2");
            List<CongestionDetector.Observation> both = new ArrayList<>(otherRoad);
            both.addAll(queue(6, 0.0, GAP).subList(3, 6).stream()
                    .map(o -> new CongestionDetector.Observation(o.vehicleId() + 10, "R2", 200.0, o.rearM(), o.frontM(), 0.0)).toList());
            List<CongestionDetector.Jam> started = run(d, both, 30, 20);
            Check.equal(1, started.size(), "eine Gruppe aus sechs Fahrzeugen, ein Ereignis");
            Check.equal(6, started.get(0).vehicles(), "sechs qualifiziert");
            Check.near(6 * CAR + 5 * GAP, started.get(0).lengthM(), 1e-9, "Länge der ganzen Schlange");
        });
        r.add("Spuren derselben Richtung: überlappende Intervalle werden vereinigt und an der Straße begrenzt", () -> {
            CongestionDetector d = new CongestionDetector();
            List<CongestionDetector.Observation> obs = List.of(
                    new CongestionDetector.Observation(1, "R", 100.0, 95.0, 101.0, 0.0), // Front ragt über das Ende
                    new CongestionDetector.Observation(2, "R", 100.0, 94.0, 98.5, 0.0),  // Nachbarspur, überlappend
                    new CongestionDetector.Observation(3, "R", 100.0, 88.0, 92.5, 0.0));
            List<CongestionDetector.Jam> started = run(d, obs, 30, 0);
            Check.near(12.0, started.get(0).lengthM(), 1e-9, "von 88 m bis zum Straßenende bei 100 m");
        });
    }
}
