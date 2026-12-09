package de.verkehrssimulation.events;

/**
 * Wirkung eines Ereignisses auf ein Längsintervall einer Spur: Sperre und/oder Geschwindigkeitsauflage.
 *
 * @param speedLimitMps Auflage in m/s oder {@link Double#NaN} ohne Auflage
 */
public record LaneRestriction(String eventId, String laneId, double fromM, double toM, boolean blocked,
                              double speedLimitMps) {

    public LaneRestriction {
        if (!(toM >= fromM) || fromM < 0) {
            throw new IllegalArgumentException("Ungültiges Intervall " + fromM + "–" + toM + " auf " + laneId);
        }
        if (!blocked && !(speedLimitMps > 0)) {
            throw new IllegalArgumentException("Wirkung ohne Sperre braucht eine positive Geschwindigkeitsauflage.");
        }
    }

    public static LaneRestriction block(String eventId, String laneId, double fromM, double toM) {
        return new LaneRestriction(eventId, laneId, fromM, toM, true, Double.NaN);
    }

    public static LaneRestriction limit(String eventId, String laneId, double fromM, double toM, double limitMps) {
        return new LaneRestriction(eventId, laneId, fromM, toM, false, limitMps);
    }
}
