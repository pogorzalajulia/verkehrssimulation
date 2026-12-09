package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;

import java.util.List;
import java.util.Optional;

/**
 * Vergleicht die verbleibende Fahrzeit der geplanten Route mit der besten Alternative vom selben,
 * realistisch erreichbaren Verzweigungspunkt (Abschnitt 5.4, Punkt 5).
 *
 * <p>Der Verzweigungspunkt ist das Ende der Straße {@code plannedFromBranch.get(0)}: Bis dorthin
 * fährt das Fahrzeug in jedem Fall weiter. Dieser unvermeidliche Rest ({@code commonS}) gehört zu
 * beiden Prognosen. Danach werden Übergangs- und Straßenzeiten mit demselben Schätzer summiert,
 * sodass beide Seiten denselben Fahrzeugtyp, dieselbe Wetterlage und denselben Signalstand nutzen.</p>
 */
public final class RerouteEvaluator {

    /** Ergebnis einer Auswertung. */
    public record Evaluation(String branchRoadId, String switchNodeId, List<String> plannedRoadIds,
                             List<String> alternativeRoadIds, RerouteDecision decision, String costModel) {

        public boolean sameRoute() {
            return plannedRoadIds.equals(alternativeRoadIds);
        }

        public boolean switchRoute() {
            return decision.switchRoute() && !sameRoute();
        }
    }

    private RerouteEvaluator() {
    }

    /**
     * @param plannedFromBranch bisherige Straßenfolge ab der Verzweigungsstraße (mindestens zwei Straßen)
     * @param commonS           unvermeidliche Restzeit bis zum Verzweigungspunkt (für beide Seiten gleich)
     * @return leer, wenn vom Verzweigungspunkt aus keine Route zum Ziel existiert
     */
    public static Optional<Evaluation> evaluate(RoadNetwork network, DijkstraRoutePlanner planner,
                                                List<String> plannedFromBranch, String destinationIntersectionId,
                                                TravelerProfile profile, double commonS, int thresholdS) {
        if (plannedFromBranch.size() < 2) {
            throw new IllegalArgumentException("Nach dem Verzweigungspunkt muss noch mindestens eine Straße folgen.");
        }
        TravelTimeEstimator estimator = planner.estimator();
        Road branch = network.road(plannedFromBranch.get(0));
        double oldRest = remainingAfterFirst(network, estimator, plannedFromBranch, profile);
        RouteResult result = planner.planFromRoad(network, branch.id(), destinationIntersectionId, profile);
        if (!(result instanceof RouteResult.Found found)) {
            return Optional.empty();
        }
        double newRest = found.route().estimatedSeconds() - estimator.roadSeconds(branch, profile);
        RerouteDecision decision = RerouteDecision.decide(commonS + oldRest, commonS + Math.max(0.0, newRest), thresholdS);
        return Optional.of(new Evaluation(branch.id(), branch.toId(), List.copyOf(plannedFromBranch),
                found.route().roadIds(), decision, estimator.describe()));
    }

    /** Summe aus Übergangs- und Straßenzeiten nach der ersten Straße der Folge. */
    public static double remainingAfterFirst(RoadNetwork network, TravelTimeEstimator estimator, List<String> roadIds,
                                             TravelerProfile profile) {
        double sum = 0.0;
        for (int i = 1; i < roadIds.size(); i++) {
            Road previous = network.road(roadIds.get(i - 1));
            Road road = network.road(roadIds.get(i));
            sum += estimator.transitionSeconds(previous, road, profile) + estimator.roadSeconds(road, profile);
        }
        return sum;
    }
}
