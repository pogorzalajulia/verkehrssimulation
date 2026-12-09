package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.sensor.MeasurementSet;
import de.verkehrssimulation.traffic.sensor.PhaseDemand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** S09: adaptive Phasenwahl, Grenzen 15/50 s, Fairness 90 s, Ruhe, Rotzeit-Schätzung; Anlage mit Ausfällen. */
public final class AdaptiveSignalTest {

    private AdaptiveSignalTest() {
    }

    static final List<SignalPhase> PHASES = List.of(
            SignalPhase.of("P1", "Hauptrichtung", Set.of("haupt"), 40),
            SignalPhase.of("P2", "Nebenrichtung", Set.of("neben"), 20));

    /** Nachfrage: Q und A je Phase; {@code observed=false} für „unbekannt“. */
    static Map<String, PhaseDemand> demand(int q1, int a1, int q2, int a2) {
        Map<String, PhaseDemand> m = new LinkedHashMap<>();
        m.put("P1", new PhaseDemand("P1", "Hauptrichtung", q1, a1, true, false, false, List.of(), ""));
        m.put("P2", new PhaseDemand("P2", "Nebenrichtung", q2, a2, true, false, false, List.of(), ""));
        return m;
    }

    static MeasurementSet set(long tick, Map<String, PhaseDemand> demand, List<String> unobservable) {
        return new MeasurementSet("X", tick, List.of(), demand, unobservable);
    }

    /**
     * Prüft die Signalfolge einer Fahrbeziehung: Auf Grün folgt Gelb für genau 3 s, danach Rot; Grün
     * einer anderen Phase beginnt frühestens 2 s nach Gelbende.
     */
    static final class TransitionChecker {
        private final List<String> movements = List.of("haupt", "neben");
        private final Map<String, SignalColor> last = new LinkedHashMap<>();
        private final Map<String, Integer> yellowRun = new LinkedHashMap<>();
        private long lastYellowEnd = Long.MIN_VALUE / 2;
        int greenStarts;

        void check(long tick, SignalController c) {
            for (String m : movements) {
                SignalColor now = c.colorOf(m);
                SignalColor before = last.getOrDefault(m, SignalColor.RED);
                if (before == SignalColor.GREEN && now != SignalColor.GREEN) {
                    Check.equal(SignalColor.YELLOW, now, "t=" + tick + ": " + m + " Grün → Gelb");
                }
                if (now == SignalColor.YELLOW) {
                    yellowRun.merge(m, 1, Integer::sum);
                } else if (before == SignalColor.YELLOW) {
                    Check.equal(3, yellowRun.get(m), "t=" + tick + ": " + m + " Gelb 3 s");
                    yellowRun.remove(m);
                    lastYellowEnd = tick;
                }
                if (now == SignalColor.GREEN && before != SignalColor.GREEN) {
                    Check.isTrue(tick - lastYellowEnd >= 2, "t=" + tick + ": " + m + " Grün erst nach 2 s Alles-Rot");
                    greenStarts++;
                }
                last.put(m, now);
            }
            long greens = movements.stream().filter(m -> c.colorOf(m) == SignalColor.GREEN || c.colorOf(m) == SignalColor.YELLOW).count();
            Check.isTrue(greens <= 1, "t=" + tick + ": höchstens eine Phase frei");
        }
    }

    private static AdaptiveSignalController controller() {
        return new AdaptiveSignalController("X", PHASES, SignalTiming.DEFAULT);
    }

    public static void register(TestRegistry r) {
        r.add("Ruhe ohne Anforderung, eine Anforderung startet sofort aus der Alles-Rot-Ruhe", () -> {
            AdaptiveSignalController c = controller();
            c.setDemand(demand(0, 0, 0, 0));
            c.update(0);
            Check.equal(SignalController.Stage.REST, c.stage(), "Ruhe");
            Check.equal(SignalColor.RED, c.colorOf("haupt"), "alle rot");
            c.setDemand(demand(0, 0, 1, 0));
            c.update(1);
            Check.equal(SignalColor.GREEN, c.colorOf("neben"), "Nebenrichtung sofort grün");
            Check.contains(c.decision(), "Nebenrichtung (Q=1", "Begründung nennt Q");
        });
        r.add("Mindestgrün 15 s: stärkere Nachfrage wartet; danach Wechsel mit Gelb 3 s und Alles-Rot 2 s", () -> {
            AdaptiveSignalController c = controller();
            c.setDemand(demand(0, 1, 0, 0));
            c.update(0);
            c.setDemand(demand(0, 0, 6, 0));
            long yellowAt = -1;
            for (long t = 1; t < 30; t++) {
                c.update(t);
                if (yellowAt < 0 && c.colorOf("haupt") == SignalColor.YELLOW) {
                    yellowAt = t;
                }
                if (t < 15) {
                    Check.equal(SignalColor.GREEN, c.colorOf("haupt"), "t=" + t + " Mindestgrün");
                    Check.contains(c.decision(), "Mindestgrün", "Text vor 15 s");
                }
            }
            Check.equal(15L, yellowAt, "Wechsel genau nach 15 s Grün");
            AdaptiveSignalController d = controller();
            d.setDemand(demand(0, 1, 0, 0));
            d.update(0);
            d.setDemand(demand(0, 0, 6, 0));
            for (long t = 1; t <= 20; t++) {
                d.update(t);
            }
            Check.equal(SignalColor.GREEN, d.colorOf("neben"), "Nebengrün bei t = 20 (15 + 3 + 2)");
        });
        r.add("Höchstgrün 50 s: auch bei alleiniger fortbestehender Nachfrage beginnt dann der Übergang", () -> {
            AdaptiveSignalController c = controller();
            c.setDemand(demand(3, 2, 0, 0));
            long yellowAt = -1;
            for (long t = 0; t < 60; t++) {
                c.update(t);
                if (yellowAt < 0 && c.colorOf("haupt") == SignalColor.YELLOW) {
                    yellowAt = t;
                }
            }
            Check.equal(50L, yellowAt, "Grün [0, 50)");
            Check.equal(SignalColor.GREEN, c.colorOf("haupt"), "danach erneut Hauptgrün (einzige Anforderung)");
        });
        r.add("Höchstgrün mit konkurrierender Anforderung: danach erhält die vorgemerkte andere Phase Grün", () -> {
            AdaptiveSignalController c = controller();
            TransitionChecker checker = new TransitionChecker();
            c.setDemand(demand(10, 3, 1, 0)); // Hauptrang 23 bleibt über dem Nebenrang
            long sideGreen = -1;
            for (long t = 0; t < 120 && sideGreen < 0; t++) {
                c.update(t);
                checker.check(t, c);
                if (c.colorOf("neben") == SignalColor.GREEN) {
                    sideGreen = t;
                }
            }
            Check.equal(55L, sideGreen, "Haupt [0, 50), Gelb, Alles-Rot, dann Neben");
        });
        r.add("Fairness: Wartet eine Anforderung 90 s, erhält sie unter anhaltender Last die nächste sichere Phase (drei Phasen)", () -> {
            List<SignalPhase> three = List.of(SignalPhase.of("P1", "Nord-Süd", Set.of("haupt"), 40),
                    SignalPhase.of("P2", "Ost-West", Set.of("neben"), 20), SignalPhase.of("P3", "Linksabbieger", Set.of("links"), 10));
            AdaptiveSignalController c = new AdaptiveSignalController("X", three, SignalTiming.DEFAULT);
            Map<String, PhaseDemand> d = demand(10, 0, 8, 0);
            d.put("P3", new PhaseDemand("P3", "Linksabbieger", 1, 0, true, false, false, List.of(), ""));
            c.setDemand(d);
            long leftGreen = -1;
            List<String> order = new ArrayList<>();
            for (long t = 0; t < 200 && leftGreen < 0; t++) {
                c.update(t);
                for (String m : List.of("haupt", "neben", "links")) {
                    if (c.colorOf(m) == SignalColor.GREEN && (order.isEmpty() || !order.get(order.size() - 1).equals(m))) {
                        order.add(m);
                    }
                }
                if (c.colorOf("links") == SignalColor.GREEN) {
                    leftGreen = t;
                }
            }
            Check.equal(List.of("haupt", "neben", "haupt", "links"), order, "ohne Fairness gewönnen stets die stark belasteten");
            Check.equal(95L, leftGreen, "Anforderung seit t = 0; bei t = 90 überfällig, nach Gelb und Alles-Rot grün");
            Check.contains(c.decision(), "Fairness", "Begründung");
        });
        r.add("Gleichstand: älteste Anforderung gewinnt, danach die feste Phasen-ID", () -> {
            AdaptiveSignalController c = controller();
            c.setDemand(demand(0, 0, 1, 0));
            c.update(0); // Nebengrün sofort, Anforderung P2 bedient
            c.setDemand(demand(0, 0, 0, 0));
            for (long t = 1; t <= 20; t++) {
                c.update(t); // nach 15 s: Ruhe
            }
            Check.equal(SignalController.Stage.REST, c.stage(), "Ruhe");
            c.setDemand(demand(1, 0, 1, 0));
            c.update(21);
            Check.equal(SignalColor.GREEN, c.colorOf("haupt"), "gleicher Rang, gleiche Anforderungszeit → P1");
            AdaptiveSignalController d = controller();
            d.setDemand(demand(0, 0, 0, 0));
            d.update(0);
            Check.near(2.0, rankWith(d, demand(1, 0, 0, 0), 0), 1e-12, "Rang 2·Q");
            Check.near(1.0 + 120 / 15.0, waitRank(), 1e-12, "W wird bei 120 s begrenzt");
        });
        r.add("Anforderung endet mit der Bedienung oder einer gesunden Nullmeldung, nicht mit „unbekannt“", () -> {
            AdaptiveSignalController c = controller();
            c.setDemand(demand(5, 0, 0, 0));
            c.update(0); // P1 grün
            c.setDemand(demand(5, 0, 1, 0));
            c.update(1); // Anforderung P2 seit 1
            Map<String, PhaseDemand> unknown = demand(5, 0, 0, 0);
            unknown.put("P2", new PhaseDemand("P2", "Nebenrichtung", 0, 0, false, true, false, List.of(), "ohne Messung"));
            c.setDemand(unknown);
            c.update(5);
            Check.near(4.0 / 15.0, c.rank(1, 5), 1e-12, "Messlücke: W läuft weiter (4 s)");
            c.setDemand(demand(5, 0, 0, 0));
            c.update(6);
            Check.near(0.0, c.rank(1, 6), 1e-12, "gesunde Null: Anforderung entfällt");
        });
        r.add("Fahrzeitschätzung adaptiv: ohne Vorgeschichte 20 s, danach Mittel der letzten fünf Rotzeiten minus verstrichener Rotzeit", () -> {
            AdaptiveSignalController c = controller();
            c.setDemand(demand(0, 0, 0, 0));
            c.update(0);
            Check.near(20.0, c.secondsUntilGreen("neben"), 1e-12, "ohne Vorgeschichte");
            c.update(8);
            Check.near(12.0, c.secondsUntilGreen("neben"), 1e-12, "20 − 8 s verstrichen");
            c.update(30);
            Check.near(0.0, c.secondsUntilGreen("neben"), 1e-12, "nicht negativ");
            // Abwechselnde Nachfrage erzeugt vollständig beobachtete Rotzeiten der Nebenrichtung.
            AdaptiveSignalController d = controller();
            long t = 0;
            for (int cycle = 0; cycle < 7; cycle++) {
                d.setDemand(demand(0, 0, 1, 0));
                for (int k = 0; k < 20; k++) {
                    d.update(t++);
                }
                d.setDemand(demand(1, 0, 0, 0));
                for (int k = 0; k < 20; k++) {
                    d.update(t++);
                }
            }
            List<Integer> history = d.redHistory(1);
            Check.equal(5, history.size(), "höchstens fünf Rotzeiten");
            double mean = history.stream().mapToInt(Integer::intValue).average().orElseThrow();
            if (d.colorOf("neben") == SignalColor.GREEN) {
                Check.near(0.0, d.secondsUntilGreen("neben"), 0.0, "bei Grün 0 s");
            } else {
                Check.isTrue(d.secondsUntilGreen("neben") <= mean, "Mittel " + mean + " vermindert um verstrichene Rotzeit");
            }
            Check.isTrue(history.stream().allMatch(x -> x >= 20), "Rotzeit ≥ 15 s Grün + 5 s Übergang: " + history);
        });
        r.add("Zustandsfolge bei wechselnder Nachfrage: Grün 15–50 s, immer Gelb 3 s und Alles-Rot 2 s", () -> {
            AdaptiveSignalController c = controller();
            TransitionChecker checker = new TransitionChecker();
            RandomStream random = RandomStream.create(42, RandomStream.Stream.values()[0]);
            long greenStart = -1;
            String greenPhase = null;
            for (long t = 0; t < 3000; t++) {
                if (t % 7 == 0) {
                    c.setDemand(demand(random.nextIntInclusive(0, 3), random.nextIntInclusive(0, 2), random.nextIntInclusive(0, 2),
                            random.nextIntInclusive(0, 1)));
                }
                c.update(t);
                checker.check(t, c);
                String now = c.colorOf("haupt") == SignalColor.GREEN ? "P1" : c.colorOf("neben") == SignalColor.GREEN ? "P2" : null;
                if (now != null && greenPhase == null) {
                    greenStart = t;
                }
                if (now == null && greenPhase != null) {
                    long length = t - greenStart;
                    Check.isTrue(length >= 15 && length <= 50, "Grünlänge " + length + " s bei t=" + t);
                }
                greenPhase = now;
            }
            Check.isTrue(checker.greenStarts > 40, "viele Wechsel geprüft: " + checker.greenStarts);
        });
        r.add("Anlage: Sensorausfall → nach 3 s Ersatzprogramm an sicherer Grenze; nach 5 s Beobachtbarkeit zurück", () -> {
            SignalPlant plant = new SignalPlant("X", PHASES, SignalTiming.DEFAULT, SignalMode.ADAPTIVE);
            TransitionChecker checker = new TransitionChecker();
            List<SignalPlant.Event> events = new ArrayList<>();
            long fallbackAt = -1;
            long fixedAt = -1;
            long backAt = -1;
            for (long t = 0; t < 400; t++) {
                boolean broken = t >= 30 && t < 200;
                plant.observe(set(t, demand(2, 1, 1, 0), broken ? List.of("P2") : List.of()), true);
                plant.update(t);
                checker.check(t, plant);
                events.addAll(plant.drainEvents());
                if (fallbackAt < 0 && plant.sensorFallback()) {
                    fallbackAt = t;
                }
                if (fixedAt < 0 && plant.activeMode() == SignalMode.FIXED) {
                    fixedAt = t;
                }
                if (fixedAt >= 0 && backAt < 0 && plant.activeMode() == SignalMode.ADAPTIVE) {
                    backAt = t;
                }
            }
            Check.equal(32L, fallbackAt, "dritte Sekunde ohne Messung (t = 30, 31, 32)");
            Check.isTrue(fixedAt >= fallbackAt, "Wechsel erst an der sicheren Grenze (t=" + fixedAt + ")");
            Check.isTrue(backAt >= 204, "Rückkehr frühestens nach 5 s Beobachtbarkeit (t=" + backAt + ")");
            Check.isTrue(events.stream().anyMatch(e -> e.kind() == SignalPlant.EventKind.SENSOR_FAILURE), "Sensorausfall protokolliert");
            Check.isTrue(events.stream().anyMatch(e -> e.kind() == SignalPlant.EventKind.SENSOR_RECOVERY), "Rückkehr protokolliert");
            Check.equal(2L, events.stream().filter(e -> e.kind() == SignalPlant.EventKind.MODE_SWITCH).count(), "zwei Moduswechsel");
            Check.isTrue(events.stream().noneMatch(e -> e.kind() == SignalPlant.EventKind.SIGNAL_FAILURE), "kein Ampelausfall");
        });
        r.add("Anlage: Moduswechsel fest → adaptiv erst zu Beginn eines Grüns des festen Umlaufs", () -> {
            SignalPlant plant = new SignalPlant("X", PHASES, SignalTiming.DEFAULT, SignalMode.FIXED);
            TransitionChecker checker = new TransitionChecker();
            long switched = -1;
            for (long t = 0; t < 120; t++) {
                if (t == 10) {
                    plant.select(SignalMode.ADAPTIVE);
                }
                plant.observe(set(t, demand(1, 0, 1, 0), List.of()), true);
                plant.update(t);
                checker.check(t, plant);
                if (switched < 0 && plant.activeMode() == SignalMode.ADAPTIVE) {
                    switched = t;
                }
                if (t >= 10 && switched < 0) {
                    Check.contains(plant.modeText(), "Wechsel zu adaptiv", "angekündigt bei t=" + t);
                }
            }
            Check.equal(45L, switched, "erste sichere Grenze nach t = 10 ist der Beginn des Nebengrüns (45)");
            SignalPlant again = new SignalPlant("X", PHASES, SignalTiming.DEFAULT, SignalMode.FIXED);
            for (long t = 0; t <= 45; t++) {
                if (t == 10) {
                    again.select(SignalMode.ADAPTIVE);
                }
                again.observe(set(t, demand(1, 0, 1, 0), List.of()), true);
                again.update(t);
            }
            Check.equal(SignalColor.GREEN, again.colorOf("neben"),
                    "bei der Übernahme kennt die adaptive Steuerung das Alter der Nebenanforderung (seit t = 0)");
        });
        r.add("Ampelausfall: warten bis geräumt, dann Vorfahrtsschilder; Einschalten mit Gelb 3 s und Räumzeit", () -> {
            SignalPlant plant = new SignalPlant("X", PHASES, SignalTiming.DEFAULT, SignalMode.FIXED);
            List<SignalPlant.Event> events = new ArrayList<>();
            for (long t = 0; t < 10; t++) {
                plant.observe(set(t, demand(0, 0, 0, 0), List.of()), true);
                plant.update(t);
            }
            plant.setFailed(true);
            plant.observe(set(10, demand(0, 0, 0, 0), List.of()), false); // Fläche noch belegt
            plant.update(10);
            events.addAll(plant.drainEvents());
            Check.equal(SignalPlant.Operation.FAILED_CLEARING, plant.operation(), "räumen");
            Check.isTrue(plant.holdsEntries(), "neue Einfahrten warten");
            Check.equal(SignalColor.OFF, plant.colorOf("haupt"), "dunkel");
            plant.observe(set(11, demand(0, 0, 0, 0), List.of()), true);
            plant.update(11);
            events.addAll(plant.drainEvents());
            Check.equal(SignalPlant.Operation.FAILED, plant.operation(), "Vorfahrtsschilder");
            Check.isFalse(plant.holdsEntries(), "Einfahrt nach Vorfahrtsregeln");
            plant.setFailed(false);
            List<SignalColor> sequence = new ArrayList<>();
            for (long t = 20; t < 30; t++) {
                plant.observe(set(t, demand(0, 0, 0, 0), List.of()), t >= 25);
                plant.update(t);
                sequence.add(plant.colorOf("haupt"));
            }
            events.addAll(plant.drainEvents());
            Check.equal(List.of(SignalColor.YELLOW, SignalColor.YELLOW, SignalColor.YELLOW, SignalColor.RED, SignalColor.RED,
                    SignalColor.GREEN), sequence.subList(0, 6), "3 s Gelb, Alles-Rot bis Fläche frei (t=25), dann Programm");
            Check.equal(SignalPlant.Operation.NORMAL, plant.operation(), "in Betrieb");
            Check.equal(1L, events.stream().filter(e -> e.kind() == SignalPlant.EventKind.SIGNAL_FAILURE).count(), "Ausfall einmal");
            Check.isTrue(events.stream().anyMatch(e -> e.text().contains("Vorfahrtsschilder")), "Übergang protokolliert");
            Check.isTrue(events.stream().noneMatch(e -> e.kind() == SignalPlant.EventKind.SENSOR_FAILURE), "getrennt vom Sensorausfall");
        });
    }

    private static double rankWith(AdaptiveSignalController c, Map<String, PhaseDemand> d, long now) {
        c.setDemand(d);
        return c.rank(0, now);
    }

    /** Rang einer Phase mit A = 1, deren Anforderung 200 s alt ist (W auf 120 s begrenzt). */
    private static double waitRank() {
        AdaptiveSignalController c = controller();
        c.setDemand(demand(5, 0, 0, 1));
        c.update(0); // P1 grün, P2 fordert seit t = 0 an
        return c.rank(1, 200);
    }
}
