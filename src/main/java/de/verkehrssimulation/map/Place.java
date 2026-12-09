package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Require;

/**
 * Verorteter Ort der Stadt (Wohnung, Arbeitsplatz, Einkauf, Parkplatz, Depot …) mit einem
 * Zugangsknoten im Straßennetz. Fahrten enden am Zugangsknoten; ab S06 an einem Park- bzw. Ankunftspunkt.
 */
public record Place(String id, String name, PlaceKind kind, String accessIntersectionId, Vec2 position, int capacity) {

    public Place {
        Require.id(id, "Orts-ID");
        Require.notNull(kind, "Ortsart");
        Require.id(accessIntersectionId, "Zugangsknoten von " + id);
        Require.notNull(position, "Ortsposition");
        if (capacity < 0) {
            throw new IllegalArgumentException("Kapazität von " + id + " darf nicht negativ sein.");
        }
        name = name == null || name.isBlank() ? id : name;
    }

    /** Kapazität 0 bedeutet „ohne Kapazitätsgrenze“. */
    public boolean isUnlimited() {
        return capacity == 0;
    }
}
