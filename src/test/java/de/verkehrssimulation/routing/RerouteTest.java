package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.FixedSignalController;
import de.verkehrssimulation.traffic.SignalPhase;
import de.verkehrssimulation.traffic.SignalTiming;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** S08: Fahrzeitschätzung mit Stau- und Signalanteil, Umleitungsschwelle 45 s (189/190 gegen 145 s). */
public final class RerouteTest {

    private static final TravelerProfile CAR = new TravelerProfile(AccessClass.CAR, 130 / 3.6, true);

    private RerouteTest() {
    }

    /**
     * Prüfnetz: Zufahrt A → B, danach alter Weg B → X → Z (2 × 300 m) und Alternative B → Y → Z
     * (2 × 500 m), alle mit 36 km/h = 10 m/s. Freie Restzeiten ab B: alt 60 s, neu 100 s.
     */
    static RoadNetwork network() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("umleitungstest", null);
        b.intersection("A", null, 0, 0, IntersectionControl.NONE);
        b.intersection("B", null, 100, 0, IntersectionControl.NONE);
        b.intersection("X", null, 400, 0, IntersectionControl.NONE);
        b.intersection("Z", null, 700, 0, IntersectionControl.NONE);
        b.intersection("Y", null, 400, 400, IntersectionControl.NONE);
        String[][] roads = {{"zufahrt", "A", "B"}, {"alt1", "B", "X"}, {"alt2", "X", "Z"}, {"neu1", "B", "Y"}, {"neu2", "Y", "Z"}};
        for (String[] r : roads) {
            b.road(new RoadNetwork.RoadSpec(r[0], null, r[1], r[2], RoadClass.COLLECTOR, null, 36,
                    List.of(new RoadNetwork.LaneSpec(3.0, null))));
        }
        return b.build();
    }

    /** Vorgegebene Verkehrslage: Warteschlangen je Straße und Signalwartezeit je Übergang. */
    static LiveTravelTimeEstimator.TrafficState state(Map<String, Integer> queues, Map<String, Double> delays) {
        return new LiveTravelTimeEstimator.TrafficState() {
            @Override
            public int queuedVehicles(String roadId) {
                return queues.getOrDefault(roadId, 0);
            }

            @Override
            public double signalDelaySeconds(Road from, Road to, AccessClass access) {
                return delays.getOrDefault(from.id() + ">" + to.id(), 0.0);
            }

            @Override
            public String describe() {
                return "Prüfstand";
            }
        };
    }

    /** Alter Rest = 60 s frei + 2 s × 50 wartende + {@code oldSignal}; neuer Rest = 100 s + 45 s Signal = 145 s. */
    static RerouteEvaluator.Evaluation evaluate(double oldSignal, double commonS, int threshold) throws Exception {
        RoadNetwork n = network();
        LiveTravelTimeEstimator estimator = new LiveTravelTimeEstimator(state(Map.of("alt2", 50),
                Map.of("alt1>alt2", oldSignal, "neu1>neu2", 45.0)));
        return RerouteEvaluator.evaluate(n, new DijkstraRoutePlanner(estimator), List.of("zufahrt", "alt1", "alt2"), "Z",
                CAR, commonS, threshold).orElseThrow();
    }

    public static void register(TestRegistry r) {
        r.add("Schwelle 45 s: 189 s gegen 145 s bleibt, 190 s gegen 145 s wechselt", () -> {
            RerouteDecision stay = RerouteDecision.decide(189, 145, 45);
            RerouteDecision go = RerouteDecision.decide(190, 145, 45);
            Check.isFalse(stay.switchRoute(), "44 s Ersparnis reichen nicht");
            Check.isTrue(go.switchRoute(), "45 s Ersparnis reichen");
            Check.near(45.0, go.savingsS(), 1e-12, "Ersparnis");
            Check.contains(stay.describe(), "bleibt", "Text");
            Check.contains(go.describe(), "Umleitung", "Text");
        });
        r.add("Schwelle ist ganzzahlig 30–60 s und gilt beidseitig", () -> {
            Check.isTrue(RerouteDecision.decide(189, 145, 30).switchRoute(), "30 s: 44 s Ersparnis genügt");
            Check.isFalse(RerouteDecision.decide(190, 145, 60).switchRoute(), "60 s: 45 s Ersparnis genügt nicht");
            Check.throwsException(IllegalArgumentException.class, () -> RerouteDecision.decide(190, 145, 29), "29 s");
            Check.throwsException(IllegalArgumentException.class, () -> RerouteDecision.decide(190, 145, 61), "61 s");
            Check.throwsException(IllegalArgumentException.class, () -> RerouteDecision.decide(-1, 145, 45), "negativ");
        });
        r.add("Prüfszenario: Restfahrzeit ab demselben Verzweigungspunkt, Stau 2 s je Fahrzeug, Ampel je Übergang", () -> {
            RerouteEvaluator.Evaluation stay = evaluate(29.0, 0.0, 45);
            Check.near(189.0, stay.decision().oldRemainingS(), 1e-9, "alter Rest 60 + 100 + 29");
            Check.near(145.0, stay.decision().newRemainingS(), 1e-9, "neuer Rest 100 + 45");
            Check.equal(List.of("zufahrt", "neu1", "neu2"), stay.alternativeRoadIds(), "Alternative ab B");
            Check.isFalse(stay.switchRoute(), "bleibt bei 189 s");
            RerouteEvaluator.Evaluation go = evaluate(30.0, 0.0, 45);
            Check.near(190.0, go.decision().oldRemainingS(), 1e-9, "alter Rest 190 s");
            Check.isTrue(go.switchRoute(), "wechselt bei 190 s");
            Check.equal("B", go.switchNodeId(), "Wechselknoten");
            Check.contains(go.costModel(), "2 s je wartendem Fahrzeug", "Kostenstand im Routentest sichtbar");
        });
        r.add("Unvermeidlicher Rest der Zufahrt zählt zu beiden Prognosen und ändert die Entscheidung nicht", () -> {
            RerouteEvaluator.Evaluation stay = evaluate(29.0, 25.0, 45);
            Check.near(214.0, stay.decision().oldRemainingS(), 1e-9, "25 + 189");
            Check.near(170.0, stay.decision().newRemainingS(), 1e-9, "25 + 145");
            Check.isFalse(stay.switchRoute(), "weiterhin 44 s Ersparnis");
            Check.isTrue(evaluate(30.0, 25.0, 45).switchRoute(), "weiterhin 45 s Ersparnis");
        });
        r.add("Ohne Verkehrslage wählt der Schätzer die freie Fahrzeit; Stau verschiebt die Wahl", () -> {
            RoadNetwork n = network();
            DijkstraRoutePlanner free = new DijkstraRoutePlanner(new LiveTravelTimeEstimator(LiveTravelTimeEstimator.FREE_FLOW));
            RouteResult a = free.plan(n, "B", "Z", CAR);
            Check.equal(List.of("alt1", "alt2"), ((RouteResult.Found) a).route().roadIds(), "frei: kurzer Weg");
            Check.near(60.0, ((RouteResult.Found) a).route().estimatedSeconds(), 1e-9, "60 s");
            DijkstraRoutePlanner jammed = new DijkstraRoutePlanner(new LiveTravelTimeEstimator(state(Map.of("alt1", 21), Map.of())));
            RouteResult b = jammed.plan(n, "B", "Z", CAR);
            Check.equal(List.of("neu1", "neu2"), ((RouteResult.Found) b).route().roadIds(), "21 Wartende = 42 s: Alternative");
            Check.throwsException(IllegalStateException.class, () -> new LiveTravelTimeEstimator(state(Map.of("alt1", -1), Map.of()))
                    .roadSeconds(n.road("alt1"), CAR), "negative Warteschlange");
        });
        r.add("Zeit bis Grün aus festem Umlauf: 0 s bei Grün, sonst bis zum nächsten passenden Grün", () -> {
            FixedSignalController c = new FixedSignalController("K", List.of(
                    SignalPhase.of("P1", "Hauptrichtung", Set.of("haupt"), 40),
                    SignalPhase.of("P2", "Nebenrichtung", Set.of("neben"), 20)), SignalTiming.DEFAULT, 0);
            long[] ticks = {0, 39, 40, 44, 45, 64, 65, 69};
            double[] main = {0, 0, 30, 26, 25, 6, 5, 1};
            double[] side = {45, 6, 5, 1, 0, 0, 50, 46};
            for (int i = 0; i < ticks.length; i++) {
                c.update(ticks[i]);
                Check.near(main[i], c.secondsUntilGreen("haupt"), 1e-12, "Haupt bei t=" + ticks[i]);
                Check.near(side[i], c.secondsUntilGreen("neben"), 1e-12, "Neben bei t=" + ticks[i]);
            }
        });
    }
}
