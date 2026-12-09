package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Require;

/**
 * Haltestelle einer Bus- oder Straßenbahnlinie (S12, Abschnitt 6.8): ein Haltepunkt auf einer
 * gerichteten Straße bzw. einem Gleis. {@code positionM} ist die Position, an der die Fahrzeugfront zum
 * Stehen kommt (gemessen auf der rechten Spur). Bus und Straßenbahn halten in ihrer Spur.
 *
 * @param mode {@link AccessClass#BUS} oder {@link AccessClass#TRAM}
 */
public record Stop(String id, String name, String roadId, double positionM, AccessClass mode) {

    public Stop {
        Require.id(id, "Haltestellen-ID");
        Require.id(roadId, "Straße der Haltestelle " + id);
        Require.notNull(mode, "Verkehrsmittel");
        if (mode != AccessClass.BUS && mode != AccessClass.TRAM) {
            throw new IllegalArgumentException("Haltestelle " + id + ": nur Bus oder Straßenbahn.");
        }
        if (!Double.isFinite(positionM) || positionM <= 0) {
            throw new IllegalArgumentException("Haltestelle " + id + ": Position muss positiv sein.");
        }
        name = name == null || name.isBlank() ? id : name;
    }
}
