package de.verkehrssimulation.traffic.sensor;

import java.util.List;
import java.util.Map;

/**
 * Unveränderlicher Messsatz eines Ampelknotens für eine Modellsekunde (Abschnitt 6.3.1).
 *
 * @param demand            Nachfrage je Phasen-ID in Phasenreihenfolge
 * @param unobservableGroups Phasen ohne eine einzige verlässliche Messung
 */
public record MeasurementSet(String intersectionId, long tick, List<SensorReading> readings,
                             Map<String, PhaseDemand> demand, List<String> unobservableGroups) {

    public MeasurementSet {
        readings = List.copyOf(readings);
        demand = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(demand));
        unobservableGroups = List.copyOf(unobservableGroups);
    }

    public boolean allGroupsObservable() {
        return unobservableGroups.isEmpty();
    }

    /** Leerer Satz ohne Sensoren (z. B. vor der ersten Messung). */
    public static MeasurementSet empty(String intersectionId) {
        return new MeasurementSet(intersectionId, -1, List.of(), Map.of(), List.of());
    }
}
