package de.verkehrssimulation.simulation;

import de.verkehrssimulation.vehicle.VehicleType;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Vor dem Lauf wählbare Flottenvorgabe (Abschnitt „Standardkonfiguration“, Interviewpunkte 32, 74–77).
 *
 * @param totalVehicles   Gesamtflotte einschließlich Einsatzfahrzeugen (normal 15–50)
 * @param randomSize      {@code true}: Größe wird mit dem Flottenstrom aus 15–50 gezogen
 * @param emergencyCounts Anzahl je Einsatzart (Polizei, Feuerwehr, Rettungswagen, Abschleppdienst)
 * @param pedestrians     Grundmenge gehender Personen (zählt nicht zur Flotte; ab S12 verwendet)
 */
public record FleetConfig(int totalVehicles, boolean randomSize, Map<VehicleType, Integer> emergencyCounts, int pedestrians) {

    public static final int MIN_NORMAL_FLEET = 15;
    public static final int MAX_NORMAL_FLEET = 50;
    public static final int DEFAULT_FLEET = 30;
    public static final int DEFAULT_PEDESTRIANS = 12;

    public FleetConfig {
        EnumMap<VehicleType, Integer> copy = new EnumMap<>(VehicleType.class);
        for (VehicleType t : VehicleType.values()) {
            if (t.isEmergencyType()) {
                copy.put(t, 0);
            }
        }
        if (emergencyCounts != null) {
            emergencyCounts.forEach((type, count) -> {
                if (!type.isEmergencyType()) {
                    throw new IllegalArgumentException(type.label() + " ist kein Einsatzfahrzeug.");
                }
                if (count == null || count < 0) {
                    throw new IllegalArgumentException("Anzahl " + type.label() + " darf nicht negativ sein.");
                }
                copy.put(type, count);
            });
        }
        emergencyCounts = Collections.unmodifiableMap(copy);
        if (pedestrians < 0) {
            throw new IllegalArgumentException("Fußgängergrundmenge darf nicht negativ sein.");
        }
    }

    /** Referenzstadt: 30 Fahrzeuge, je ein Einsatzfahrzeug der vier Arten, 12 Fußgänger. */
    public static FleetConfig reference() {
        return new FleetConfig(DEFAULT_FLEET, false, Map.of(VehicleType.POLICE, 1, VehicleType.FIRE_ENGINE, 1,
                VehicleType.AMBULANCE, 1, VehicleType.TOW_TRUCK, 1), DEFAULT_PEDESTRIANS);
    }

    public FleetConfig withTotal(int total) {
        return new FleetConfig(total, false, emergencyCounts, pedestrians);
    }

    public FleetConfig withRandomSize() {
        return new FleetConfig(totalVehicles, true, emergencyCounts, pedestrians);
    }

    public int emergencyTotal() {
        int sum = 0;
        for (int c : emergencyCounts.values()) {
            sum += c;
        }
        return sum;
    }

    /** Prüfung für normale Szenarien (Testfälle dürfen kleinere Flotten direkt aufbauen). */
    public void validateNormal(int effectiveTotal) {
        if (effectiveTotal < MIN_NORMAL_FLEET || effectiveTotal > MAX_NORMAL_FLEET) {
            throw new IllegalArgumentException("Flottengröße " + effectiveTotal + " liegt außerhalb von "
                    + MIN_NORMAL_FLEET + "–" + MAX_NORMAL_FLEET + ".");
        }
        if (emergencyTotal() > effectiveTotal) {
            throw new IllegalArgumentException("Es sind " + emergencyTotal() + " Einsatzfahrzeuge verlangt, aber nur "
                    + effectiveTotal + " Flottenplätze vorhanden.");
        }
    }
}
