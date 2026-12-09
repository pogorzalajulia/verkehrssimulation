package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.util.List;

/**
 * Unveränderlicher Auszug eines Fahrzeugs am Ende eines Ticks. {@code poses} enthält die
 * Körperlage zu Beginn des Ticks und nach jedem Subschritt (Länge Teilung + 1, solange das Fahrzeug
 * den ganzen Tick fuhr). Die Ansicht interpoliert ausschließlich zwischen diesen konsistenten
 * Bewegungsständen und verändert kein Modell.
 *
 * @param laneChangeText laufender Spurwechsel oder Grund, warum ein nötiger Wechsel wartet; sonst {@code null}
 * @param rerouteText    letzte Routenprüfung wegen Stau oder Sperrung dieser Fahrt; sonst {@code null}
 * @param incidentText   Unfall/Panne des Fahrzeugs oder Warten vor einer Sperrung; sonst {@code null}
 */
public record VehicleSnapshot(
        int id,
        VehicleType type,
        VehicleState state,
        String profileLabel,
        String segmentId,
        String roadId,
        int laneIndex,
        double frontPositionM,
        double speedMps,
        double accelerationMps2,
        boolean braking,
        boolean emergencyBraking,
        String originId,
        String destinationId,
        String destinationName,
        List<String> routeRoadIds,
        int routeIndex,
        boolean fixedRoute,
        WaitReason waitReason,
        String waitDetail,
        double tripSeconds,
        double tripWaitingSeconds,
        double tripDistanceM,
        int completedTrips,
        String locationIntersectionId,
        String currentPlaceId,
        String homePlaceId,
        String workPlaceId,
        boolean awaitingParking,
        long nextDepartureTick,
        List<PlannedTripView> plan,
        String laneChangeText,
        String rerouteText,
        String incidentText,
        String emergencyText,
        String serviceText,
        boolean signalActive,
        List<BodyPose> poses) {

    /**
     * Offener Eintrag des Fahrtenplans zur Anzeige.
     *
     * @param earliestTick frühester Abfahrtstick oder −1 („nach dem vorherigen Aufenthalt“)
     */
    public record PlannedTripView(String id, String purpose, String destinationPlaceId, String destinationName,
                                  String parkingPlaceName, long earliestTick, long stayS, boolean manual,
                                  String status, String note) {
    }

    /** Lage des Fahrzeugkörpers: Front- und Heckpunkt auf dem befahrenen Weg (Meter). */
    public record BodyPose(Vec2 front, Vec2 rear) {
        public Vec2 center() {
            return front.lerp(rear, 0.5);
        }

        public double heading() {
            Vec2 d = front.minus(rear);
            return d.length() < 1e-9 ? 0.0 : d.heading();
        }
    }

    public String label() {
        return "V" + id;
    }

    public boolean onRoad() {
        return state.isOnRoad() && !poses.isEmpty();
    }

    /** {@code true}, wenn für diesen Tick Bewegungsstände vorliegen (auch bei Ankunft im Tick). */
    public boolean hasMotion() {
        return !poses.isEmpty();
    }

    /** Lage am Ende des Ticks. */
    public BodyPose finalPose() {
        return poses.get(poses.size() - 1);
    }
}
