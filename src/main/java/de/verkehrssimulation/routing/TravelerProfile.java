package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.map.AccessClass;

/**
 * Was das Routing über einen Verkehrsteilnehmer wissen muss. Bewusst ohne Abhängigkeit vom
 * Fahrzeugpaket: Zulassungsklasse, Typhöchstgeschwindigkeit und der Tempolimit-Schalter.
 */
public record TravelerProfile(AccessClass access, double maxSpeedMps, boolean respectRoadLimits) {

    public TravelerProfile {
        Require.notNull(access, "Zulassungsklasse");
        Require.positiveFinite(maxSpeedMps, "Fahrzeuglimit");
    }
}
