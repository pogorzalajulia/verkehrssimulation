package de.verkehrssimulation.routing;

import java.util.List;

/**
 * Validierte, geordnete Folge gerichteter Straßen-IDs. Eine Route ist nie leer; ein bereits
 * erreichtes Ziel wird nicht als leere Route, sondern als {@link RouteResult.AlreadyAtDestination}
 * gemeldet.
 *
 * @param roadIds          gerichtete Kanten in Fahrtreihenfolge
 * @param estimatedSeconds geschätzte Fahrzeit nach dem verwendeten Schätzer (Freifahrt in S04)
 * @param fixed            {@code true} für eine vorgegebene Teststrecke
 * @param note             Hinweis zur Wegwahl (z. B. Radweglücke über die Fahrbahn, S12) oder leer
 */
public record Route(List<String> roadIds, double estimatedSeconds, boolean fixed, String note) {

    public Route {
        if (roadIds == null || roadIds.isEmpty()) {
            throw new IllegalArgumentException("Eine Route enthält mindestens eine Straße.");
        }
        roadIds = List.copyOf(roadIds);
        note = note == null ? "" : note;
    }

    public Route(List<String> roadIds, double estimatedSeconds, boolean fixed) {
        this(roadIds, estimatedSeconds, fixed, "");
    }

    public int size() {
        return roadIds.size();
    }

    public String roadId(int index) {
        return roadIds.get(index);
    }

    public boolean isLastIndex(int index) {
        return index == roadIds.size() - 1;
    }

    @Override
    public String toString() {
        return String.join(" → ", roadIds);
    }
}
