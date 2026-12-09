package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;

import java.util.List;

/**
 * Prüft eine fest vorgegebene Teststrecke (Interviewpunkt 06) und liefert bei Fehlern eine konkrete
 * Meldung: unbekannte Kante, falscher Start, nicht verbundene Folge, fehlende Fahrbeziehung,
 * unzulässige Fahrzeugklasse oder falsches Ende.
 */
public final class FixedRouteValidator {

    private final TravelTimeEstimator estimator;

    public FixedRouteValidator(TravelTimeEstimator estimator) {
        this.estimator = estimator;
    }

    public RouteResult validate(RoadNetwork network, String start, String destination,
                                List<String> roadIds, TravelerProfile profile) {
        if (roadIds == null || roadIds.isEmpty()) {
            return new RouteResult.InvalidRoute("Die vorgegebene Strecke ist leer.");
        }
        double seconds = 0.0;
        Road previous = null;
        for (int i = 0; i < roadIds.size(); i++) {
            String id = roadIds.get(i);
            if (!network.hasRoad(id)) {
                return new RouteResult.InvalidRoute("Kante '" + id + "' (Position " + (i + 1) + ") existiert nicht.");
            }
            Road road = network.road(id);
            if (!road.allows(profile.access())) {
                return new RouteResult.InvalidRoute("Kante '" + id + "' ist für " + profile.access() + " nicht zugelassen.");
            }
            if (i == 0 && !road.fromId().equals(start)) {
                String hint = road.toId().equals(start) && road.oppositeRoadId().isPresent()
                        ? " Die Gegenrichtung hat die eigene ID '" + road.oppositeRoadId().get() + "'; eine gerichtete Kante darf nicht rückwärts befahren werden."
                        : "";
                return new RouteResult.InvalidRoute("Kante '" + id + "' beginnt bei '" + road.fromId()
                        + "', die Fahrt startet aber bei '" + start + "'." + hint);
            }
            if (previous != null) {
                if (!previous.toId().equals(road.fromId())) {
                    return new RouteResult.InvalidRoute("Nicht zusammenhängend: '" + previous.id() + "' endet bei '"
                            + previous.toId() + "', '" + id + "' beginnt bei '" + road.fromId() + "'.");
                }
                boolean linked = DijkstraRoutePlanner.successors(network, previous, profile).contains(road);
                if (!linked) {
                    return new RouteResult.InvalidRoute("Am Knoten '" + road.fromId() + "' gibt es keine zulässige Fahrbeziehung von '"
                            + previous.id() + "' nach '" + id + "' für " + profile.access() + ".");
                }
                seconds += estimator.transitionSeconds(previous, road, profile);
            }
            seconds += estimator.roadSeconds(road, profile);
            previous = road;
        }
        if (!previous.toId().equals(destination)) {
            return new RouteResult.InvalidRoute("Die Strecke endet bei '" + previous.toId() + "', das Ziel liegt aber an '" + destination + "'.");
        }
        return new RouteResult.Found(new Route(roadIds, seconds, true));
    }
}
