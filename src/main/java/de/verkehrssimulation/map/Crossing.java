package de.verkehrssimulation.map;

import java.util.List;

/**
 * Markierter Übergang (S12): ein Gehweg-Abschnitt, der Fahrbahnspuren quert. Die gekreuzten Spuren und
 * die Querungsstelle auf jeder von ihnen werden beim Bau der Karte geometrisch bestimmt.
 *
 * @param footRoadIds beide Richtungen des querenden Gehwegs
 * @param lanes       gekreuzte Fahrbahnspuren mit Position der Gehwegmitte auf der Spur
 * @param lengthM     Länge der Querung (Gehweglänge)
 * @param halfWidthM  halbe Breite des Übergangs (Gehwegbreite), für Haltepunkt und Räumbereich
 */
public record Crossing(String id, String name, CrossingType type, List<String> footRoadIds, List<CrossedLane> lanes,
                       double lengthM, double halfWidthM, Vec2 center) {

    /** Eine gekreuzte Spur und die Position der Querungsmitte darauf. */
    public record CrossedLane(String laneId, double positionM) {
    }

    public Crossing {
        footRoadIds = List.copyOf(footRoadIds);
        lanes = List.copyOf(lanes);
    }

    /** Querungsstelle auf der Spur oder {@code NaN}. */
    public double positionOn(String laneId) {
        for (CrossedLane l : lanes) {
            if (l.laneId().equals(laneId)) {
                return l.positionM();
            }
        }
        return Double.NaN;
    }
}
