package de.verkehrssimulation.traffic;

import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Eine Signalphase: Menge gleichzeitig freigegebener Fahrbeziehungen mit fester Grünzeit.
 * Innerhalb einer Phase können sich Bewegungen räumlich schneiden (Linksabbieger gegen
 * Gegenverkehr); dort gelten die Vorfahrtsregeln der {@link PriorityTrafficRules}.
 */
public record SignalPhase(String id, String label, SortedSet<String> movementIds, int greenSeconds) {

    public SignalPhase {
        movementIds = java.util.Collections.unmodifiableSortedSet(new TreeSet<>(movementIds));
        if (greenSeconds <= 0) {
            throw new IllegalArgumentException("Grünzeit muss positiv sein.");
        }
    }

    public boolean contains(String movementId) {
        return movementIds.contains(movementId);
    }

    public static SignalPhase of(String id, String label, Set<String> movements, int green) {
        return new SignalPhase(id, label, new TreeSet<>(movements), green);
    }
}
