package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.RoadNetwork;

/**
 * Findet zu Start und Ziel eine zulässige Straßenfolge. Das Fahrzeug plant nicht selbst; der
 * Simulationskern fragt den Planer und weist die Route zu.
 */
public interface RoutePlanner {

    /**
     * @param network                konsistenter Stand von Topologie (unveränderlich)
     * @param startIntersectionId    Startknoten
     * @param destinationIntersectionId Zugangsknoten des Ziels
     * @param profile                Verkehrsmittel und Geschwindigkeitsannahmen
     */
    RouteResult plan(RoadNetwork network, String startIntersectionId, String destinationIntersectionId,
                     TravelerProfile profile);

    /**
     * Plant ab einer Straße, auf der sich das Fahrzeug bereits befindet. Die Route beginnt mit dieser
     * Straße; Wenden ist nur über zulässige Fahrbeziehungen möglich (für Umleitungen und Ersatzparkplätze).
     */
    RouteResult planFromRoad(RoadNetwork network, String currentRoadId, String destinationIntersectionId,
                             TravelerProfile profile);
}
