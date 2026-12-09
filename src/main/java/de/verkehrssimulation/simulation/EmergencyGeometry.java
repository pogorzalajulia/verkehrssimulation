package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.vehicle.Vehicle;

import java.util.List;

/**
 * Seitliche Geometrie des Platzmachens (Abschnitt 6.7 Nr. 4–6). Alle Querlagen sind spurlokal in
 * Metern, positiv nach rechts in Fahrtrichtung; 0 ist die Spurmitte.
 *
 * <ul>
 *   <li><b>Rettungsgasse</b> (mindestens zwei Spuren derselben Richtung): Die Gasse entsteht zwischen dem
 *       linken und dem unmittelbar rechts danebenliegenden Fahrstreifen. Fahrzeuge auf der linken Spur
 *       rücken nach links, alle übrigen nach rechts; die rechte Spur darf dabei den Seitenraum nutzen.</li>
 *   <li><b>Eine Spur je Richtung:</b> Platz am rechten Rand einschließlich Seitenraum. Reicht er nicht,
 *       fährt das Fahrzeug zur nächsten Ausweichstelle weiter (es hält nicht an).</li>
 *   <li>Der Gegenverkehr wird nie als Ausweichfläche benutzt.</li>
 * </ul>
 * Der befahrbare <b>Seitenraum</b> je Straßenklasse ist eine Modellannahme (überfahrbarer Bord,
 * Parkstreifen) und kennzeichnet im einfachen Modell die geeigneten Ausweichabschnitte.
 */
final class EmergencyGeometry {

    /** Abstand zum äußeren Rand der nutzbaren Fläche (m). */
    static final double EDGE_CLEARANCE_M = 0.2;
    /** Seitlicher Sicherheitsabstand zwischen Einsatzfahrzeug und ausweichendem Fahrzeug (m). */
    static final double PASS_CLEARANCE_M = 0.3;

    private EmergencyGeometry() {
    }

    /** Befahrbarer Seitenraum rechts neben der rechten Spur je Straßenklasse (m), siehe {@link RoadClass#shoulderM()}. */
    static double shoulderM(RoadClass roadClass) {
        return roadClass.shoulderM();
    }

    /** Querlage, auf die ein Fahrzeug auf {@code lane} zum Platzmachen rückt. */
    static double yieldTarget(Lane lane, Vehicle v) {
        Road road = lane.road();
        int n = road.lanes().size();
        double free = Math.max(0.0, (lane.widthM() - v.type().widthM()) / 2.0 - EDGE_CLEARANCE_M);
        if (n >= 2 && lane.index() == n - 1) {
            return -free; // linke Spur: nach links
        }
        double shoulder = lane.index() == 0 ? shoulderM(road.roadClass()) : 0.0;
        return free + shoulder;
    }

    /**
     * Auf einer Straße mit einer Spur je Richtung: Reicht der Platz links neben dem ausweichenden
     * Fahrzeug für das Einsatzfahrzeug (Breite + 0,3 m Abstand + 0,2 m zum Rand)?
     */
    static boolean singleLaneRoom(Lane lane, Vehicle yielding, double offset, double emergencyWidthM) {
        return freeLeft(lane, yielding.type().widthM(), offset) + 1e-9
                >= emergencyWidthM + PASS_CLEARANCE_M + EDGE_CLEARANCE_M;
    }

    /** Freie Breite vom linken Spurrand bis zur linken Seite des Fahrzeugs. */
    static double freeLeft(Lane lane, double widthM, double offset) {
        return lane.widthM() / 2.0 + offset - widthM / 2.0;
    }

    /** Spur, mit der {@code lane} eine Rettungsgasse bildet, oder {@code null}. */
    static Lane gapPartner(Lane lane) {
        List<Lane> lanes = lane.road().lanes();
        int n = lanes.size();
        if (n < 2) {
            return null;
        }
        if (lane.index() == n - 1) {
            return byIndex(lanes, n - 2);
        }
        if (lane.index() == n - 2) {
            return byIndex(lanes, n - 1);
        }
        return null;
    }

    private static Lane byIndex(List<Lane> lanes, int index) {
        for (Lane l : lanes) {
            if (l.index() == index) {
                return l;
            }
        }
        return null;
    }

    /** Querlage des Einsatzfahrzeugs beim Durchfahren: Gassenmitte bzw. linker Spurbereich. */
    static double passingOffset(Lane lane, double emergencyWidthM) {
        int n = lane.road().lanes().size();
        if (n >= 2 && lane.index() == n - 1) {
            return lane.widthM() / 2.0; // Grenze zur rechten Nachbarspur
        }
        if (n >= 2 && lane.index() == n - 2) {
            return -lane.widthM() / 2.0;
        }
        return -lane.widthM() / 2.0 + EDGE_CLEARANCE_M + emergencyWidthM / 2.0;
    }

    /**
     * Breite der Rettungsgasse zwischen linker Spur L und ihrer rechten Nachbarspur R an einer Stelle,
     * an der auf L die rechte Fahrzeugkante bei {@code rightEdgeOnLeftLane} (gemessen ab der Grenze, negativ
     * = links davon) und auf R die linke Kante bei {@code leftEdgeOnRightLane} liegt.
     */
    static double gapWidth(double rightEdgeOnLeftLane, double leftEdgeOnRightLane) {
        return leftEdgeOnRightLane - rightEdgeOnLeftLane;
    }

    /** Rechte Kante eines Fahrzeugs auf der linken Spur relativ zur Grenze L/R. */
    static double rightEdgeOnLeftLane(Lane left, double widthM, double offset) {
        return -left.widthM() / 2.0 + offset + widthM / 2.0;
    }

    /** Linke Kante eines Fahrzeugs auf der rechten Spur relativ zur Grenze L/R. */
    static double leftEdgeOnRightLane(Lane right, double widthM, double offset) {
        return right.widthM() / 2.0 + offset - widthM / 2.0;
    }

    /** Benötigte Gassenbreite: Fahrzeugbreite + 2 × 0,3 m. */
    static double neededGap(double emergencyWidthM) {
        return emergencyWidthM + 2.0 * PASS_CLEARANCE_M;
    }

    /** Zwei Fahrzeuge derselben Spur liegen seitlich getrennt (keine Berührung trotz Längsüberdeckung). */
    static boolean laterallySeparated(Vehicle a, Vehicle b) {
        return Math.abs(a.lateralOffsetM() - b.lateralOffsetM()) + 1e-6 >= (a.type().widthM() + b.type().widthM()) / 2.0;
    }
}
