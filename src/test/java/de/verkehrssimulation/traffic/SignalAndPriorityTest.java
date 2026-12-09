package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.ReferenceCityMap;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/** S07: feste Ampeln als Zustandsmaschine und Vorfahrtsregeln der Beispielkarten. */
public final class SignalAndPriorityTest {

    private SignalAndPriorityTest() {
    }

    /** Sonde mit freiem Anschlussraum und genau einem vordersten Fahrzeug auf einer Spur. */
    private static TrafficRules.SpaceProbe probe(String laneId, TrafficRules.Approacher approacher) {
        return new TrafficRules.SpaceProbe() {
            @Override
            public double freeSpaceAtStartM(String id) {
                return 100;
            }

            @Override
            public double pendingDemandM(String id) {
                return 0;
            }

            @Override
            public Optional<TrafficRules.Approacher> firstApproacher(String id) {
                return id.equals(laneId) ? Optional.ofNullable(approacher) : Optional.empty();
            }
        };
    }

    private static Movement between(RoadNetwork n, String from, String to) {
        return n.movementsBetween(from, to).get(0);
    }

    private static TrafficRules.EntryRequest atLine(Movement m, double standstill) {
        return new TrafficRules.EntryRequest(1, m, 4.5, 2.0, 0.5, 0.0, standstill, false);
    }

    public static void register(TestRegistry r) {
        RoadNetwork city = ReferenceCityMap.build();

        r.add("Feste Ampel A3: Zustände bei t = 39, 40, 43, 45, 65, 68 und 70 s", () -> {
            Map<String, SignalController> signals = SignalPlans.fixedControllers(city, SignalTiming.DEFAULT);
            Check.equal(new TreeSet<>(List.of("A3", "A4")), new TreeSet<>(signals.keySet()), "Ampelknoten");
            SignalController a3 = signals.get("A3");
            String main = between(city, "A2-A3", "A3-A4").id();
            String side = between(city, "B2-A3", "A3-C1").id();
            Object[][] expected = {
                {39, SignalController.Stage.GREEN, "Hauptrichtung", SignalColor.GREEN, SignalColor.RED},
                {40, SignalController.Stage.YELLOW, "Hauptrichtung", SignalColor.YELLOW, SignalColor.RED},
                {43, SignalController.Stage.ALL_RED, "Hauptrichtung", SignalColor.RED, SignalColor.RED},
                {45, SignalController.Stage.GREEN, "Nebenrichtung", SignalColor.RED, SignalColor.GREEN},
                {65, SignalController.Stage.YELLOW, "Nebenrichtung", SignalColor.RED, SignalColor.YELLOW},
                {68, SignalController.Stage.ALL_RED, "Nebenrichtung", SignalColor.RED, SignalColor.RED},
                {70, SignalController.Stage.GREEN, "Hauptrichtung", SignalColor.GREEN, SignalColor.RED},
            };
            for (Object[] row : expected) {
                int t = (Integer) row[0];
                a3.update(t);
                Check.equal(row[1], a3.status().stage(), "Stufe bei t=" + t);
                Check.equal(row[2], a3.status().phaseLabel(), "Phase bei t=" + t);
                Check.equal(row[3], a3.colorOf(main), "Hauptrichtung bei t=" + t);
                Check.equal(row[4], a3.colorOf(side), "Nebenrichtung bei t=" + t);
            }
            Check.equal(70, ((FixedSignalController) a3).cycleLengthSeconds(), "Umlauf 40+5+20+5");
        });
        r.add("Gelb und Alles-Rot sind feste Vorgaben; Grünzeiten werden geprüft", () -> {
            Check.throwsException(IllegalArgumentException.class, () -> new SignalTiming(40, 20, 2, 2, 15, 50), "Gelb 2 s");
            Check.throwsException(IllegalArgumentException.class, () -> new SignalTiming(40, 20, 3, 0, 15, 50), "kein Alles-Rot");
            Check.throwsException(IllegalArgumentException.class, () -> new SignalTiming(0, 20, 3, 2, 15, 50), "Grün 0");
        });
        r.add("Vorfahrtsachse: Hauptstraße an A2/A3, gegenüberliegende Sammelstraßen an B2", () -> {
            Check.equal(new TreeSet<>(List.of("A1-A2", "A3-A2")), new TreeSet<>(IntersectionLayout.buildAll(city).get("A2").priorityApproaches()), "T-Kreuzung A2");
            Check.equal(new TreeSet<>(List.of("A2-A3", "A4-A3")), new TreeSet<>(IntersectionLayout.buildAll(city).get("A3").priorityApproaches()), "Ampel A3");
            Check.equal(new TreeSet<>(List.of("B1-B2", "B3-B2")), new TreeSet<>(IntersectionLayout.buildAll(city).get("B2").priorityApproaches()), "Stopp B2");
        });
        r.add("Rot: keine Einfahrt, Grund nennt Ampel und Richtung als Text", () -> {
            Map<String, SignalController> signals = SignalPlans.fixedControllers(city, SignalTiming.DEFAULT);
            PriorityTrafficRules rules = new PriorityTrafficRules(city, signals);
            Movement side = between(city, "B2-A3", "A3-C1");
            TrafficRules.EntryDecision d = rules.evaluate(atLine(side, 5), new IntersectionReservations(), probe("x", null));
            Check.equal(TrafficRules.EntryDecision.Kind.RED, d.kind(), "rot bei t=0");
            Check.contains(d.detail(), "wartet vor Ampel A3, Nebenrichtung rot", "Text");
            signals.get("A3").update(45);
            Check.isTrue(rules.evaluate(atLine(side, 5), new IntersectionReservations(), probe("x", null)).granted(), "grün bei t=45");
            signals.get("A3").update(65);
            Check.equal(TrafficRules.EntryDecision.Kind.RED, rules.evaluate(atLine(side, 5), new IntersectionReservations(),
                    probe("x", null)).kind(), "Gelb erlaubt keine neue Einfahrt");
        });
        r.add("Ampel: Linksabbieger wartet auf Gegenverkehr derselben Grünphase", () -> {
            Map<String, SignalController> signals = SignalPlans.fixedControllers(city, SignalTiming.DEFAULT);
            PriorityTrafficRules rules = new PriorityTrafficRules(city, signals);
            Movement left = city.movementsBetween("A2-A3", "A3-B2").get(0);
            Movement oncoming = city.movementsBetween("A4-A3", "A3-A2").get(0);
            Check.isTrue(city.conflictsOf(left.id()).contains(oncoming.id()), "Bahnen kreuzen sich");
            TrafficRules.Approacher car = new TrafficRules.Approacher(7, 20, 10, oncoming.id(), null);
            TrafficRules.EntryDecision d = rules.evaluate(atLine(left, 0), new IntersectionReservations(),
                    probe(oncoming.fromLane().id(), car));
            Check.equal(TrafficRules.EntryDecision.Kind.YIELD, d.kind(), "wartet");
            Check.equal(7, d.blockingVehicleId(), "auf V7");
            TrafficRules.Approacher far = new TrafficRules.Approacher(7, 150, 10, oncoming.id(), null);
            Check.isTrue(rules.evaluate(atLine(left, 0), new IntersectionReservations(),
                    probe(oncoming.fromLane().id(), far)).granted(), "Gegenverkehr 15 s entfernt: Lücke reicht");
        });
        r.add("T-Kreuzung A2: Nebenzufahrt wartet auf die Hauptstraße, Hauptstraße nicht auf die Nebenzufahrt", () -> {
            PriorityTrafficRules rules = new PriorityTrafficRules(city, Map.of());
            Movement fromSide = between(city, "B1-A2", "A2-A3");
            Movement mainStraight = between(city, "A1-A2", "A2-A3");
            TrafficRules.Approacher mainCar = new TrafficRules.Approacher(9, 30, 13, mainStraight.id(), null);
            TrafficRules.EntryDecision d = rules.evaluate(atLine(fromSide, 0), new IntersectionReservations(),
                    probe(mainStraight.fromLane().id(), mainCar));
            Check.equal(TrafficRules.EntryDecision.Kind.YIELD, d.kind(), "Neben wartet");
            Check.contains(d.detail(), "Vorfahrtstraße", "Grund");
            TrafficRules.Approacher sideCar = new TrafficRules.Approacher(4, 0.5, 0, fromSide.id(), null);
            Check.isTrue(rules.evaluate(atLine(mainStraight, 0), new IntersectionReservations(),
                    probe(fromSide.fromLane().id(), sideCar)).granted(), "Haupt fährt");
            TrafficRules.EntryDecision early = rules.evaluate(new TrafficRules.EntryRequest(1, fromSide, 4.5, 2, 60, 11, 0, false),
                    new IntersectionReservations(), probe("x", null));
            Check.equal(TrafficRules.EntryDecision.Kind.YIELD, early.kind(), "Wartepflichtige erhalten keine frühe Freigabe");
        });
        r.add("Rechts vor links an B1 (unbeschildert)", () -> {
            PriorityTrafficRules rules = new PriorityTrafficRules(city, Map.of());
            Movement fromWest = between(city, "W1-B1", "B1-B2");
            Movement fromSouth = between(city, "A2-B1", "B1-W3");
            IntersectionLayout b1 = rules.layout("B1");
            Check.isTrue(b1.fromRight(fromWest, fromSouth), "Süden liegt rechts von der Ostfahrt");
            TrafficRules.Approacher right = new TrafficRules.Approacher(5, 2, 0, fromSouth.id(), null);
            Check.equal(TrafficRules.EntryDecision.Kind.YIELD, rules.evaluate(atLine(fromWest, 0), new IntersectionReservations(),
                    probe(fromSouth.fromLane().id(), right)).kind(), "West wartet auf Süd");
            TrafficRules.Approacher left = new TrafficRules.Approacher(6, 2, 0, fromWest.id(), null);
            Check.isTrue(rules.evaluate(atLine(fromSouth, 0), new IntersectionReservations(),
                    probe(fromWest.fromLane().id(), left)).granted(), "Süd fährt");
        });
        r.add("Stoppschild an B2: erst nach mindestens 1 s Stillstand", () -> {
            PriorityTrafficRules rules = new PriorityTrafficRules(city, Map.of());
            Movement fromSouth = between(city, "A3-B2", "B2-W2");
            TrafficRules.EntryDecision d = rules.evaluate(atLine(fromSouth, 0.9), new IntersectionReservations(), probe("x", null));
            Check.equal(TrafficRules.EntryDecision.Kind.STOP_REQUIRED, d.kind(), "0,9 s reichen nicht");
            Check.isTrue(rules.evaluate(atLine(fromSouth, 1.0), new IntersectionReservations(), probe("x", null)).granted(), "1,0 s");
            Movement onAxis = between(city, "B1-B2", "B2-B3");
            Check.isTrue(rules.evaluate(atLine(onAxis, 0), new IntersectionReservations(), probe("x", null)).granted(),
                    "Vorfahrtsachse ohne Stopp");
        });
        r.add("Kreisverkehr: Einfahrt wartet auf Fahrzeuge im Ring", () -> {
            PriorityTrafficRules rules = new PriorityTrafficRules(city, Map.of());
            Movement entry = between(city, "A4-RW", "RW-RS");
            Movement ring = between(city, "RN-RW", "RW-RS");
            Check.isTrue(city.conflictsOf(entry.id()).contains(ring.id()), "Zusammenführung");
            TrafficRules.Approacher inRing = new TrafficRules.Approacher(3, 8, 6, ring.id(), null);
            TrafficRules.EntryDecision d = rules.evaluate(atLine(entry, 0), new IntersectionReservations(),
                    probe(ring.fromLane().id(), inRing));
            Check.equal(TrafficRules.EntryDecision.Kind.YIELD, d.kind(), "Einfahrt wartet");
            Check.contains(d.detail(), "Kreisverkehr hat Vorfahrt", "Grund");
            TrafficRules.Approacher atEntry = new TrafficRules.Approacher(4, 0.5, 0, entry.id(), null);
            Check.isTrue(rules.evaluate(atLine(ring, 0), new IntersectionReservations(),
                    probe(entry.fromLane().id(), atEntry)).granted(), "Ring fährt");
        });
        r.add("Vorrang zählt nur, wenn der Bevorrechtigte selbst fahren kann", () -> {
            PriorityTrafficRules rules = new PriorityTrafficRules(city, Map.of());
            Movement fromSide = between(city, "B1-A2", "A2-A3");
            Movement mainStraight = between(city, "A1-A2", "A2-A3");
            TrafficRules.Approacher blocked = new TrafficRules.Approacher(9, 1, 0, mainStraight.id(),
                    TrafficRules.EntryDecision.Kind.EXIT_BLOCKED);
            Check.equal(TrafficRules.EntryDecision.Kind.GRANTED, rules.evaluate(atLine(fromSide, 0), new IntersectionReservations(),
                    probe(mainStraight.fromLane().id(), blocked)).kind(), "Hauptstraßenfahrzeug steht vor voller Ausfahrt");
            for (Road road : city.incomingRoads("A2")) {
                Check.isTrue(road.kind() == de.verkehrssimulation.map.EdgeKind.ROAD, "nur Straßen");
            }
        });
    }
}
