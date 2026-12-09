package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;

/**
 * Eintrag des Ereignisprotokolls. {@code tick} ist die Sekunde seit Laufbeginn, {@code sequence}
 * eine laufende Nummer für die stabile Reihenfolge gleichzeitiger Einträge.
 */
public record LogEntry(long tick, long sequence, int secondOfDay, Category category, String message) {

    /** Kategorien zur Filterung in der Ereignisanzeige. */
    public enum Category { DEPARTURE, ARRIVAL, ROUTING, JUNCTION, TRAFFIC, EVENT, COMMAND, WARNING, SYSTEM }

    public String format() {
        return Units.formatTimeOfDay(secondOfDay) + "  " + message;
    }
}
