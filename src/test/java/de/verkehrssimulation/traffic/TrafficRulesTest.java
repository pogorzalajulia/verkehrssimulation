package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

public final class TrafficRulesTest {

    private TrafficRulesTest() {
    }

    private static TrafficRules.SpaceProbe space(double free, double pending) {
        return new TrafficRules.SpaceProbe() {
            @Override
            public double freeSpaceAtStartM(String laneId) {
                return free;
            }

            @Override
            public double pendingDemandM(String laneId) {
                return pending;
            }
        };
    }

    public static void register(TestRegistry r) {
        RoadNetwork n = SampleMaps.starterCrossing();
        BasicTrafficRules rules = new BasicTrafficRules(n);
        Movement wo = n.movementsBetween("W-K", "K-O").get(0);
        Movement sn = n.movementsBetween("S-K", "K-N").get(0);
        Movement ow = n.movementsBetween("O-K", "K-W").get(0);

        r.add("Freie Kreuzung mit Platz: Freigabe", () -> {
            TrafficRules.EntryDecision d = rules.evaluate(new TrafficRules.EntryRequest(1, wo, 4.5, 2, 10, 5),
                    new IntersectionReservations(), space(100, 0));
            Check.isTrue(d.granted(), d.detail());
        });
        r.add("Konfligierende Freigabe sperrt; verträgliche Gegenrichtung nicht", () -> {
            IntersectionReservations res = new IntersectionReservations();
            res.reserve(sn.id(), 7);
            TrafficRules.EntryDecision d = rules.evaluate(new TrafficRules.EntryRequest(1, wo, 4.5, 2, 10, 5), res, space(100, 0));
            Check.isFalse(d.granted(), "Querverkehr");
            Check.equal(TrafficRules.EntryDecision.Kind.CONFLICT, d.kind(), "Art");
            Check.contains(d.detail(), "V7", "Verursacher genannt");
            IntersectionReservations res2 = new IntersectionReservations();
            res2.reserve(ow.id(), 7);
            Check.isTrue(rules.evaluate(new TrafficRules.EntryRequest(1, wo, 4.5, 2, 10, 5), res2, space(100, 0)).granted(),
                    "Gegenverkehr geradeaus ist verträglich");
        });
        r.add("Volles Anschlussstück verhindert die Einfahrt", () -> {
            TrafficRules.EntryDecision d = rules.evaluate(new TrafficRules.EntryRequest(1, wo, 4.5, 2, 10, 5),
                    new IntersectionReservations(), space(6.0, 0));
            Check.isFalse(d.granted(), "6 m < 6,5 m");
            Check.equal(TrafficRules.EntryDecision.Kind.EXIT_BLOCKED, d.kind(), "Art");
            TrafficRules.EntryDecision pending = rules.evaluate(new TrafficRules.EntryRequest(1, wo, 4.5, 2, 10, 5),
                    new IntersectionReservations(), space(10.0, 6.5));
            Check.isFalse(pending.granted(), "bereits zugesagter Platz zählt");
            Check.isTrue(rules.evaluate(new TrafficRules.EntryRequest(1, wo, 4.5, 2, 10, 5),
                    new IntersectionReservations(), space(6.5, 0)).granted(), "genau 6,5 m reichen");
        });
        r.add("Freigaben: mehrere je Fahrzeug, Freigabe einzeln aufhebbar", () -> {
            IntersectionReservations res = new IntersectionReservations();
            res.reserve("a", 3);
            res.reserve("b", 3);
            res.reserve("a", 1);
            Check.equal(java.util.List.of(1, 3), java.util.List.copyOf(res.holders("a")), "sortiert");
            res.release(3, "a");
            Check.isTrue(res.holds(3, "b") && !res.holds(3, "a"), "einzeln");
            res.releaseAll(3);
            Check.isTrue(res.holders("b").isEmpty(), "alle");
        });
    }
}
