package de.verkehrssimulation.traffic;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Freigaben für Fahrbeziehungen über Kreuzungsflächen. Eine Freigabe gilt von der Erteilung bis
 * das Fahrzeug die Fahrbeziehung mit dem Heck geräumt hat. Ein Fahrzeug kann kurzzeitig zwei
 * Freigaben halten (Heck räumt noch die letzte Kreuzung, Front fragt die nächste an).
 * Alle Sammlungen sind sortiert, damit Auswertung und Speicherung deterministisch sind.
 */
public final class IntersectionReservations {

    private final Map<String, SortedSet<Integer>> holdersByMovement = new TreeMap<>();
    private final Map<Integer, SortedSet<String>> movementsByVehicle = new HashMap<>();

    public void reserve(String movementId, int vehicleId) {
        holdersByMovement.computeIfAbsent(movementId, k -> new TreeSet<>()).add(vehicleId);
        movementsByVehicle.computeIfAbsent(vehicleId, k -> new TreeSet<>()).add(movementId);
    }

    public void release(int vehicleId, String movementId) {
        SortedSet<String> own = movementsByVehicle.get(vehicleId);
        if (own == null || !own.remove(movementId)) {
            return;
        }
        if (own.isEmpty()) {
            movementsByVehicle.remove(vehicleId);
        }
        SortedSet<Integer> holders = holdersByMovement.get(movementId);
        holders.remove(vehicleId);
        if (holders.isEmpty()) {
            holdersByMovement.remove(movementId);
        }
    }

    public void releaseAll(int vehicleId) {
        for (String movementId : movementsOf(vehicleId)) {
            release(vehicleId, movementId);
        }
    }

    public SortedSet<Integer> holders(String movementId) {
        SortedSet<Integer> holders = holdersByMovement.get(movementId);
        return holders == null ? Collections.emptySortedSet() : Collections.unmodifiableSortedSet(holders);
    }

    /** Kopie der Freigaben eines Fahrzeugs (darf während der Iteration verändert werden). */
    public SortedSet<String> movementsOf(int vehicleId) {
        SortedSet<String> own = movementsByVehicle.get(vehicleId);
        return own == null ? Collections.emptySortedSet() : new TreeSet<>(own);
    }

    public boolean holds(int vehicleId, String movementId) {
        SortedSet<String> own = movementsByVehicle.get(vehicleId);
        return own != null && own.contains(movementId);
    }

    /** Unveränderliche Kopie: Fahrbeziehung → Fahrzeug-IDs (für Snapshot und Ansicht). */
    public Map<String, SortedSet<Integer>> copy() {
        Map<String, SortedSet<Integer>> copy = new TreeMap<>();
        holdersByMovement.forEach((k, v) -> copy.put(k, Collections.unmodifiableSortedSet(new TreeSet<>(v))));
        return Collections.unmodifiableMap(copy);
    }

    public void clear() {
        holdersByMovement.clear();
        movementsByVehicle.clear();
    }
}
