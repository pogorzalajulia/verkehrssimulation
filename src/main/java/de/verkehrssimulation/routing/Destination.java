package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.map.Place;

/**
 * Fahrtziel mit einem im Netz erreichbaren Zugang. Im ersten Modell ist der Zugang ein Knoten;
 * die Fahrt endet am Ende der letzten Straße vor diesem Knoten (Ankunftspunkt).
 */
public record Destination(String id, String name, String accessIntersectionId) {

    public Destination {
        Require.id(id, "Ziel-ID");
        Require.id(accessIntersectionId, "Zugangsknoten");
        name = name == null || name.isBlank() ? id : name;
    }

    public static Destination of(Place place) {
        return new Destination(place.id(), place.name(), place.accessIntersectionId());
    }
}
