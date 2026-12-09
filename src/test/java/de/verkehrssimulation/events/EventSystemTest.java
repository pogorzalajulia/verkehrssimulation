package de.verkehrssimulation.events;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;

/** S10: Schwere, Aufgabenplan, Kombination von Wirkungen, Zufallsunfall und Kontaktschlüssel. */
public final class EventSystemTest {

    private EventSystemTest() {
    }

    private static EventManager.Spec spec(EventType type, Severity severity) {
        return new EventManager.Spec(type, EventCause.SCHEDULED, severity, "Test", null, null, null,
                type == EventType.CONSTRUCTION ? 1000 : -1,
                type == EventType.CONSTRUCTION ? EndCondition.AT_TIME : EndCondition.TASKS_COMPLETE, "", List.of());
    }

    /** Baustelle auf W-A-0 [100, 200] mit 20 km/h nebenan und Unfall auf W-A-0 [140, 160] in wählbarer Reihenfolge. */
    private static TrafficEvent[] constructionAndAccident(EventManager m, boolean constructionFirst) {
        TrafficEvent construction = null;
        TrafficEvent accident = null;
        for (int i = 0; i < 2; i++) {
            if ((i == 0) == constructionFirst) {
                construction = m.open(spec(EventType.CONSTRUCTION, null), 10);
                m.restrict(construction, LaneRestriction.block(construction.id(), "W-A-0", 100, 200));
                m.restrict(construction, LaneRestriction.limit(construction.id(), "W-A-1", 100, 200, Units.kmhToMps(20)));
            } else {
                accident = m.open(spec(EventType.ACCIDENT, Severity.LIGHT), 10);
                m.restrict(accident, LaneRestriction.block(accident.id(), "W-A-0", 140, 160));
                m.restrict(accident, LaneRestriction.limit(accident.id(), "W-A-1", 130, 170, Units.kmhToMps(30)));
            }
        }
        return new TrafficEvent[] {construction, accident};
    }

    public static void register(TestRegistry r) {
        r.add("Schwere aus |Δv|: unter 3 m/s leicht, 3 bis unter 8 mittel, ab 8 schwer; Zufallswert 60/30/10 %", () -> {
            Check.equal(Severity.LIGHT, Severity.fromRelativeSpeed(2.999), "2,999 m/s");
            Check.equal(Severity.MEDIUM, Severity.fromRelativeSpeed(3.0), "3 m/s");
            Check.equal(Severity.MEDIUM, Severity.fromRelativeSpeed(7.999), "7,999 m/s");
            Check.equal(Severity.SEVERE, Severity.fromRelativeSpeed(8.0), "8 m/s");
            Check.equal(Severity.LIGHT, Severity.fromUnit(0.5999), "u < 0,6");
            Check.equal(Severity.MEDIUM, Severity.fromUnit(0.6), "0,6 ≤ u < 0,9");
            Check.equal(Severity.SEVERE, Severity.fromUnit(0.9), "u ≥ 0,9");
            Check.throwsException(IllegalArgumentException.class, () -> Severity.fromRelativeSpeed(-0.1), "negativ");
        });
        r.add("Aufgabenplan schwerer Unfall: alle ab t = 100 vor Ort → Absichern 145, Versorgen 235, Bergen 265, Räumen 325", () -> {
            TaskPlan p = TaskPlan.forEvent(EventType.ACCIDENT, Severity.SEVERE);
            Check.equal(List.of(ServiceRole.POLICE, ServiceRole.FIRE, ServiceRole.AMBULANCE, ServiceRole.TOW), p.requiredRoles(),
                    "vier Einsatzarten");
            for (ServiceRole role : p.requiredRoles()) {
                p.markPresent(role, 100);
            }
            p.advance(324);
            Check.isFalse(p.isComplete(), "vor t = 325 bleibt die Stelle gesperrt");
            p.advance(325);
            Check.equal(145L, p.endOf(TaskKind.SECURE), "Absichern");
            Check.equal(235L, p.endOf(TaskKind.TREAT), "Versorgen");
            Check.equal(265L, p.endOf(TaskKind.RESCUE), "Bergen");
            Check.equal(325L, p.endOf(TaskKind.CLEAR), "Räumen");
            Check.isTrue(p.isComplete(), "abgeschlossen");
            Check.equal(325L, p.completionTick(), "Freigabe nach der letzten Aufgabe");
        });
        r.add("Fehlt der Rettungswagen, beendet die Feuerwehr ihre Aufgabe; Räumen wartet sichtbar und setzt danach fort", () -> {
            TaskPlan p = TaskPlan.forEvent(EventType.ACCIDENT, Severity.SEVERE);
            p.markPresent(ServiceRole.POLICE, 100);
            p.markPresent(ServiceRole.FIRE, 100);
            p.markPresent(ServiceRole.TOW, 100);
            p.advance(400);
            Check.equal(265L, p.endOf(TaskKind.RESCUE), "Bergen fertig");
            Check.isTrue(p.startOf(TaskKind.TREAT) == null && p.startOf(TaskKind.CLEAR) == null, "Versorgen und Räumen offen");
            Check.contains(p.describe(), "Räumen wartet auf Versorgen", "Grund sichtbar");
            Check.contains(p.describe(), "Rettungswagen noch nicht vor Ort", "fehlende Einsatzart benannt");
            p.markPresent(ServiceRole.AMBULANCE, 410);
            p.advance(560);
            Check.equal(500L, p.endOf(TaskKind.TREAT), "Versorgen 410–500");
            Check.equal(560L, p.endOf(TaskKind.CLEAR), "Räumen 500–560 am vorhandenen Aufgabenstand");
            Check.isTrue(p.isComplete(), "abgeschlossen");
        });
        r.add("Aufgaben je Ereignis: Panne nur Räumen, leicht Absichern → Räumen, mittel mit Versorgen", () -> {
            Check.equal(List.of(TaskKind.CLEAR), TaskPlan.forEvent(EventType.BREAKDOWN, null).tasks(), "Panne");
            Check.equal(List.of(TaskKind.SECURE, TaskKind.CLEAR), TaskPlan.forEvent(EventType.ACCIDENT, Severity.LIGHT).tasks(), "leicht");
            TaskPlan medium = TaskPlan.forEvent(EventType.ACCIDENT, Severity.MEDIUM);
            Check.equal(List.of(TaskKind.SECURE, TaskKind.TREAT, TaskKind.CLEAR), medium.tasks(), "mittel");
            for (ServiceRole role : medium.requiredRoles()) {
                medium.markPresent(role, 0);
            }
            medium.advance(1000);
            Check.equal(195L, medium.completionTick(), "45 + 90 + 60 s");
        });
        r.add("Ende einer Baustelle hebt die überlagerte Unfallsperre nicht auf – in beiden Einfügereihenfolgen", () -> {
            for (boolean constructionFirst : new boolean[] {true, false}) {
                EventManager m = new EventManager();
                TrafficEvent[] ev = constructionAndAccident(m, constructionFirst);
                String order = constructionFirst ? " (Baustelle zuerst)" : " (Unfall zuerst)";
                Check.isTrue(m.blockedAt("W-A-0", 120), "Baustelle sperrt" + order);
                Check.near(20.0, Units.mpsToKmh(m.speedLimitAt("W-A-1", 150)), 1e-9, "kleinstes Limit gilt" + order);
                Check.equal(2, m.blockingEventsAt("W-A-0", 150).size(), "zwei Gründe bei 150 m" + order);
                m.end(ev[0], 900, "Endtermin");
                Check.isFalse(m.blockedAt("W-A-0", 120), "Baustellenbereich ohne Unfall frei" + order);
                Check.isTrue(m.blockedAt("W-A-0", 150), "Unfallsperre bleibt" + order);
                Check.equal(List.of(ev[1].id()), m.blockingEventsAt("W-A-0", 150), "nur noch der Unfall" + order);
                Check.near(30.0, Units.mpsToKmh(m.speedLimitAt("W-A-1", 150)), 1e-9, "verbleibendes Limit" + order);
                Check.isTrue(Double.isNaN(m.speedLimitAt("W-A-1", 110)), "ohne Auflage außerhalb" + order);
                m.end(ev[1], 950, "Aufgaben erledigt");
                Check.isFalse(m.hasRestrictions("W-A-0"), "frei geworden" + order);
                Check.throwsException(IllegalStateException.class, () -> m.end(ev[1], 960, "doppelt"), "kein zweites Ende" + order);
            }
        });
        r.add("Vollsperrung hat Vorrang; eine offene Spur bleibt nutzbar (auch versetzt); Übergänge an gesperrten Enden entfallen", () -> {
            RoadNetwork n = SampleMaps.incidentCorridor();
            EventManager m = new EventManager();
            TrafficEvent a = m.open(spec(EventType.CONSTRUCTION, null), 0);
            m.restrict(a, LaneRestriction.block(a.id(), "W-A-0", 50, 70));
            Check.isTrue(m.roadUsable(n.road("W-A"), AccessClass.CAR), "eine Spur gesperrt");
            m.restrict(a, LaneRestriction.block(a.id(), "W-A-1", 100, 120));
            Check.isTrue(m.roadUsable(n.road("W-A"), AccessClass.CAR), "versetzt gesperrt: Wechsel möglich");
            TrafficEvent b = m.open(spec(EventType.CONSTRUCTION, null), 0);
            m.restrict(b, LaneRestriction.block(b.id(), "W-A-1", 60, 65));
            Check.isFalse(m.roadUsable(n.road("W-A"), AccessClass.CAR), "bei 60–65 m beide Spuren gesperrt");
            m.end(b, 1, "Ende");
            Check.isTrue(m.roadUsable(n.road("W-A"), AccessClass.CAR), "wieder offen");
            TrafficEvent c = m.open(spec(EventType.CONSTRUCTION, null), 0);
            m.restrict(c, LaneRestriction.block(c.id(), "A-O-0", 5, 20));
            Check.isFalse(m.movementUsable(n.movementsBetween("W-A", "A-O").get(0), AccessClass.CAR), "Zielspur am Anfang gesperrt");
            Check.isFalse(m.roadUsable(n.road("A-O"), AccessClass.CAR), "einspurige Straße gesperrt");
        });
        r.add("Mehrere Geschwindigkeitsauflagen: das kleinste verbleibende Limit gilt, unabhängig von der Reihenfolge", () -> {
            for (boolean reversed : new boolean[] {false, true}) {
                EventManager m = new EventManager();
                double[] kmh = reversed ? new double[] {20, 30, 50} : new double[] {50, 30, 20};
                TrafficEvent[] ev = new TrafficEvent[3];
                for (int i = 0; i < 3; i++) {
                    ev[i] = m.open(spec(EventType.CONSTRUCTION, null), 0);
                    m.restrict(ev[i], LaneRestriction.limit(ev[i].id(), "W-A-1", 0, 300, Units.kmhToMps(kmh[i])));
                }
                Check.near(20.0, Units.mpsToKmh(m.speedLimitAt("W-A-1", 10)), 1e-9, "Minimum");
                m.end(ev[reversed ? 0 : 2], 5, "Ende 20 km/h");
                Check.near(30.0, Units.mpsToKmh(m.speedLimitAt("W-A-1", 10)), 1e-9, "nächstkleineres Limit");
                Check.equal(2, m.reasonsOn("W-A-1").size(), "zwei verbleibende Gründe");
            }
        });
        r.add("Zufallsunfall: D = 0,5 und Regen ergibt p = 0,0028; u knapp darunter löst aus, u = p nicht", () -> {
            double p = RandomAccidentModel.probability(0.5, Weather.RAIN.accidentFactor());
            Check.near(0.0028, p, 1e-15, "p = 0,004 × 0,5 × 1,4");
            Check.isTrue(RandomAccidentModel.triggers(Math.nextDown(p), p), "u knapp unter p");
            Check.isFalse(RandomAccidentModel.triggers(p, p), "u = p");
            Check.near(0.02, RandomAccidentModel.probability(1.0, 9.0), 0.0, "Obergrenze 0,02");
            Check.near(0.0, RandomAccidentModel.density(0, 100), 0.0, "leerer Abschnitt");
            Check.near(0.0, RandomAccidentModel.density(10, 0), 0.0, "keine Spurlänge");
            Check.near(1.0, RandomAccidentModel.density(150, 100), 0.0, "auf 1 begrenzt");
            Check.isTrue(RandomAccidentModel.isCheckTick(60) && !RandomAccidentModel.isCheckTick(0)
                    && !RandomAccidentModel.isCheckTick(90), "alle 60 s ab t = 60");
        });
        r.add("Zufallsversuch zieht genau drei vorbereitete Werte; ohne Fahrzeug oder Dichte wird nichts gezogen", () -> {
            ArrayDeque<Double> values = new ArrayDeque<>(List.of(0.001, 0.75, 0.95, 0.5, 0.1, 0.1));
            Optional<RandomAccidentModel.Attempt> none = RandomAccidentModel.attempt("X", 60, 0.4, Weather.CLEAR, List.of(),
                    values::pollFirst);
            Check.isTrue(none.isEmpty() && values.size() == 6, "kein geeignetes Fahrzeug: kein Versuch, nichts gezogen");
            Check.isTrue(RandomAccidentModel.attempt("X", 60, 0.0, Weather.CLEAR, List.of(3), values::pollFirst).isEmpty()
                    && values.size() == 6, "D = 0: kein Versuch");
            RandomAccidentModel.Attempt hit = RandomAccidentModel.attempt("X", 60, 0.5, Weather.SNOW, List.of(3, 8, 11, 20),
                    values::pollFirst).orElseThrow();
            Check.equal(3, values.size(), "genau drei Werte");
            Check.isTrue(hit.triggered(), "u = 0,001 < p = 0,0038");
            Check.equal(20, hit.vehicleId(), "Wahl ⌊0,75 × 4⌋ = Index 3");
            Check.equal(Severity.SEVERE, hit.severity(), "0,95 → schwer");
            Check.contains(hit.describe(), "Unfall V20", "Protokolltext");
            RandomAccidentModel.Attempt miss = RandomAccidentModel.attempt("X", 120, 0.5, Weather.SNOW, List.of(3),
                    values::pollFirst).orElseThrow();
            Check.isFalse(miss.triggered(), "u = 0,5 ≥ p");
            Check.isTrue(values.isEmpty(), "wieder drei Werte gezogen");
        });
        r.add("Kontaktschlüssel: kleinere ID zuerst, Paar ohne Zeit für wiederholte Erkennungen", () -> {
            CollisionKey a = CollisionKey.of(9, 4, 25);
            Check.equal(new CollisionKey(4, 9, 25), a, "sortiert");
            Check.equal("4/9", a.pair(), "Paarschlüssel");
            Check.equal(a.pair(), CollisionKey.of(4, 9, 26).pair(), "dasselbe Paar später");
            Check.throwsException(IllegalArgumentException.class, () -> CollisionKey.of(5, 5, 1), "gleiches Fahrzeug");
        });
    }
}
