package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.WaitReason;

/**
 * Ortsfeste Haltepunkte auf einer Spur, die nicht aus der Belegung stammen (S12): Haltestellen für Bus
 * und Straßenbahn sowie Haltelinien vor markierten Übergängen. Der {@link DrivingController} behandelt
 * einen Haltepunkt wie eine Haltelinie: Die Front kommt bei {@code frontM} zum Stehen.
 */
@FunctionalInterface
interface StopPoints {

    /** Haltepunkt auf der Spur mit Grund für die Detailansicht. */
    record Point(double frontM, WaitReason reason, String detail) {
    }

    /**
     * Erster Haltepunkt auf {@code lane} ab {@code fromM} für dieses Fahrzeug oder {@code null}.
     *
     * @param routeIndex     Index der Straße von {@code lane} in der Route des Fahrzeugs
     * @param startDistanceM Abstand der Fahrzeugfront zum Spuranfang (auf der aktuellen Spur negativ)
     */
    Point next(Vehicle v, Lane lane, int routeIndex, double fromM, double startDistanceM, OccupancyIndex occupancy);

    StopPoints NONE = (v, lane, routeIndex, fromM, startDistanceM, occupancy) -> null;

    /** Näherer von zwei Haltepunkten. */
    static StopPoints both(StopPoints a, StopPoints b) {
        return (v, lane, routeIndex, fromM, startDistanceM, occupancy) -> {
            Point p = a.next(v, lane, routeIndex, fromM, startDistanceM, occupancy);
            Point q = b.next(v, lane, routeIndex, fromM, startDistanceM, occupancy);
            if (p == null) {
                return q;
            }
            return q == null || p.frontM() <= q.frontM() ? p : q;
        };
    }
}
