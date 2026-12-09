package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Require;

import java.util.List;

/**
 * Fahrtauftrag: Zweck, Start, Ziel, geplante Abfahrt und optional eine fest vorgegebene
 * Straßenfolge (Teststrecke). Die Route selbst berechnet der {@link RoutePlanner}; ein Trip
 * enthält bewusst nur die Vorgabe (Abschnitt 5.3 „Ziel und Route getrennt“).
 *
 * @param plannedDepartureSecond geplante Abfahrt in Sekunden seit Laufbeginn
 * @param fixedRoadIds           vorgegebene Kantenfolge oder leere Liste für automatische Routen
 * @param manual                 {@code true}, wenn die Fahrt manuell zugewiesen wurde
 */
public record Trip(String id, String purpose, String originIntersectionId, Destination destination,
                   long plannedDepartureSecond, List<String> fixedRoadIds, boolean manual) {

    public Trip {
        Require.id(id, "Fahrt-ID");
        Require.id(originIntersectionId, "Startknoten");
        Require.notNull(destination, "Ziel");
        if (plannedDepartureSecond < 0) {
            throw new IllegalArgumentException("Abfahrtszeit darf nicht negativ sein.");
        }
        fixedRoadIds = fixedRoadIds == null ? List.of() : List.copyOf(fixedRoadIds);
        purpose = purpose == null || purpose.isBlank() ? "Fahrt" : purpose;
    }

    public boolean hasFixedRoute() {
        return !fixedRoadIds.isEmpty();
    }
}
