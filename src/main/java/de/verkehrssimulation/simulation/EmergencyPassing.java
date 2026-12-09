package de.verkehrssimulation.simulation;

import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.vehicle.Vehicle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Seitliches Vorbeifahren eines Einsatzfahrzeugs mit Sondersignal (S11). Querlagen werden hier in
 * <b>Straßenkoordinaten</b> gerechnet: Abstand zur Mittellinie der Straße, positiv nach rechts; die
 * Spurmitte liegt bei {@link Lane#lateralOffsetM()}, ein Fahrzeug zusätzlich um seinen Versatz
 * verschoben. Längspositionen werden über den Längenanteil auf die Spur des Einsatzfahrzeugs übertragen.
 *
 * <ul>
 *   <li><b>Ziel-Querlage:</b> Spurmitte, wenn sie im Fenster vom Heck − 2 m bis zur Front + 40 m frei ist;
 *       sonst die Mitte der nächstgelegenen freien Lücke über alle Spuren derselben Richtung (Rettungsgasse
 *       bzw. linker Spurteil). Der Gegenverkehr und der Seitenraum gehören nicht zur nutzbaren Fläche.</li>
 *   <li><b>Hindernis:</b> das erste Fahrzeug voraus, das den Bereich zwischen aktueller und Ziel-Querlage
 *       (Breite + 0,3 m Abstand je Seite) berührt.</li>
 *   <li><b>Seitliche Bewegung</b> nur, wenn neben dem Fahrzeug nichts im überstrichenen Bereich steht.</li>
 * </ul>
 * Normale Fahrzeuge beachten umgekehrt ein Einsatzfahrzeug, das von der Nachbarspur in ihre Spur ragt.
 */
final class EmergencyPassing {

    /** Vorausschau für die Wahl der Querlage (m). */
    static final double LOOKAHEAD_M = 40.0;
    /** Rückwärtiger Teil des Fensters (m). */
    static final double BEHIND_M = 2.0;
    /** Versatz gilt als erreicht (m). */
    static final double SETTLED_M = 0.05;
    /** Seitlicher Mindestabstand normaler Fahrzeuge zu hineinragenden Einsatzfahrzeugen (m). */
    static final double INTRUSION_CLEARANCE_M = 0.1;

    /** Ein Fahrzeug einer Spur derselben Straße, auf die Spur des Betrachters übertragen. */
    record Neighbor(Vehicle vehicle, double rearM, double frontM, double leftM, double rightM) {
    }

    private EmergencyPassing() {
    }

    /** Alle Fahrzeuge auf den Spuren der Straße von {@code pathLane} außer {@code self}. */
    static List<Neighbor> neighbors(Lane pathLane, OccupancyIndex occupancy, Vehicle self) {
        List<Neighbor> list = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Lane l : pathLane.road().lanes()) {
            for (OccupancyIndex.Occupant o : occupancy.on(l.id())) {
                Vehicle v = o.vehicle();
                if (v == self || o.laneChangeGhost()) {
                    continue;
                }
                double rear = OccupancyIndex.mapPosition(o.rearM(), l.lengthM(), pathLane.lengthM());
                double front = OccupancyIndex.mapPosition(o.frontM(), l.lengthM(), pathLane.lengthM());
                double center = l.lateralOffsetM() + v.lateralOffsetM();
                double left = center - v.type().widthM() / 2.0;
                double right = center + v.type().widthM() / 2.0;
                Vehicle.LaneChange change = v.laneChange();
                if (change != null && o.frontOnThisSegment()) {
                    // Während eines Spurwechsels belegt das Fahrzeug den ganzen Bereich zwischen beiden Spurmitten.
                    double source = occupancy.network().lane(change.sourceLaneId()).lateralOffsetM();
                    left = Math.min(left, source - v.type().widthM() / 2.0);
                    right = Math.max(right, source + v.type().widthM() / 2.0);
                }
                if (seen.add(v.id()) || !o.frontOnThisSegment()) {
                    list.add(new Neighbor(v, rear, front, left, right));
                }
            }
        }
        list.sort(Comparator.comparingDouble(Neighbor::rearM).thenComparingInt(n -> n.vehicle().id()));
        return list;
    }

    /** Erlaubter Bereich für die Mitte des Einsatzfahrzeugs: Spuren derselben Richtung, 0,2 m Randabstand. */
    static double[] bounds(Road road, double widthM) {
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        for (Lane l : road.lanes()) {
            lo = Math.min(lo, l.lateralOffsetM() - l.widthM() / 2.0);
            hi = Math.max(hi, l.lateralOffsetM() + l.widthM() / 2.0);
        }
        return new double[]{lo + EmergencyGeometry.EDGE_CLEARANCE_M + widthM / 2.0,
                hi - EmergencyGeometry.EDGE_CLEARANCE_M - widthM / 2.0};
    }

    /** Berührt der Nachbar das Einsatzfahrzeug, wenn dessen Mitte irgendwo in [lo, hi] liegt? */
    static boolean blocks(Neighbor n, double lo, double hi, double widthM) {
        double reach = widthM / 2.0 + EmergencyGeometry.PASS_CLEARANCE_M;
        return n.rightM() > lo - reach + 1e-9 && n.leftM() < hi + reach - 1e-9;
    }

    /** Freie Bereiche für die Mitte des Einsatzfahrzeugs im Längsfenster [fromM, toM]. */
    static List<double[]> freeCenters(List<Neighbor> neighbors, double fromM, double toM, double[] bounds, double widthM) {
        List<double[]> forbidden = new ArrayList<>();
        double reach = widthM / 2.0 + EmergencyGeometry.PASS_CLEARANCE_M;
        for (Neighbor n : neighbors) {
            if (n.frontM() > fromM && n.rearM() < toM) {
                forbidden.add(new double[]{n.leftM() - reach, n.rightM() + reach});
            }
        }
        forbidden.sort(Comparator.comparingDouble(a -> a[0]));
        List<double[]> free = new ArrayList<>();
        double lo = bounds[0];
        for (double[] f : forbidden) {
            if (f[0] > lo + 1e-9 && lo <= bounds[1]) {
                free.add(new double[]{lo, Math.min(f[0], bounds[1])});
            }
            lo = Math.max(lo, f[1]);
        }
        if (lo <= bounds[1] + 1e-9) {
            free.add(new double[]{lo, bounds[1]});
        }
        return free;
    }

    /** Ziel-Querlage (relativ zur Spurmitte) eines Einsatzfahrzeugs auf {@code lane}. */
    static double laneTarget(Vehicle e, Lane lane, OccupancyIndex occupancy) {
        double w = e.type().widthM();
        double front = e.frontPositionM();
        List<Neighbor> ns = neighbors(lane, occupancy, e);
        List<double[]> free = freeCenters(ns, front - e.type().lengthM() - BEHIND_M, front + LOOKAHEAD_M, bounds(lane.road(), w), w);
        double center = lane.lateralOffsetM();
        double current = center + e.lateralOffsetM();
        double[] best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (double[] f : free) {
            if (f[0] - 1e-9 <= center && center <= f[1] + 1e-9) {
                return 0.0;
            }
            double d = current < f[0] ? f[0] - current : current > f[1] ? current - f[1] : 0.0;
            if (d < bestDistance - 1e-9) {
                bestDistance = d;
                best = f;
            }
        }
        if (best == null) {
            return 0.0;
        }
        return (best[0] + best[1]) / 2.0 - center;
    }

    /** Erstes Fahrzeug voraus, das den Bereich zwischen aktueller und Ziel-Querlage berührt. */
    static Neighbor currentObstacle(Vehicle e, Lane lane, OccupancyIndex occupancy) {
        double center = lane.lateralOffsetM();
        double lo = center + Math.min(e.lateralOffsetM(), e.lateralTargetM());
        double hi = center + Math.max(e.lateralOffsetM(), e.lateralTargetM());
        for (Neighbor n : neighbors(lane, occupancy, e)) {
            if (n.rearM() >= e.frontPositionM() - 1e-9 && blocks(n, lo, hi, e.type().widthM())) {
                return n;
            }
        }
        return null;
    }

    /**
     * Hindernis auf einer vorausliegenden Spur ab {@code fromM}: Fahrzeuge in der Spurmitte, außer
     * ausweichenden Fahrzeugen, deren Versatz erreicht ist und neben denen eine freie Lücke bleibt.
     */
    static Neighbor futureObstacle(Vehicle e, Lane lane, double fromM, OccupancyIndex occupancy) {
        double center = lane.lateralOffsetM();
        double w = e.type().widthM();
        List<Neighbor> ns = neighbors(lane, occupancy, e);
        for (Neighbor n : ns) {
            if (n.rearM() < fromM - 1e-9 || !blocks(n, center, center, w)) {
                continue;
            }
            if (!passable(n, ns, lane, w)) {
                return n;
            }
        }
        return null;
    }

    /** Ausweichendes Fahrzeug mit erreichtem Versatz und freier Lücke daneben. */
    static boolean passable(Neighbor n, List<Neighbor> all, Lane lane, double widthM) {
        Vehicle v = n.vehicle();
        if (!v.isYielding() || v.lateralTargetM() == 0.0 || Math.abs(v.lateralOffsetM() - v.lateralTargetM()) > SETTLED_M) {
            return false;
        }
        return !freeCenters(all, n.rearM() - BEHIND_M, n.frontM() + BEHIND_M, bounds(lane.road(), widthM), widthM).isEmpty();
    }

    /** Darf das Einsatzfahrzeug seitlich von {@code from} nach {@code to} (Versatz relativ zur Spur) rücken? */
    static boolean shiftAllowed(Vehicle e, Lane lane, double from, double to, OccupancyIndex occupancy) {
        double center = lane.lateralOffsetM();
        double lo = center + Math.min(from, to);
        double hi = center + Math.max(from, to);
        double front = e.frontPositionM();
        double rear = front - e.type().lengthM();
        for (Neighbor n : neighbors(lane, occupancy, e)) {
            if (n.frontM() > rear - 0.5 && n.rearM() < front + 0.5 && blocks(n, lo, hi, e.type().widthM())
                    && !blocks(n, center + from, center + from, e.type().widthM())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Für normale Fahrzeuge: erstes Einsatzfahrzeug einer Nachbarspur voraus, das in die eigene
     * Fahrzeugbreite hineinragt, oder {@code null}.
     */
    static Neighbor intruder(Vehicle v, Lane lane, double fromM, OccupancyIndex occupancy) {
        if (lane.road().lanes().size() < 2) {
            return null;
        }
        double center = lane.lateralOffsetM() + v.lateralOffsetM();
        double half = v.type().widthM() / 2.0 + INTRUSION_CLEARANCE_M;
        Neighbor best = null;
        for (Lane l : lane.road().lanes()) {
            if (l == lane) {
                continue;
            }
            for (OccupancyIndex.Occupant o : occupancy.on(l.id())) {
                Vehicle other = o.vehicle();
                if (other == v || o.laneChangeGhost() || Math.abs(other.lateralOffsetM()) < SETTLED_M) {
                    continue;
                }
                double rear = OccupancyIndex.mapPosition(o.rearM(), l.lengthM(), lane.lengthM());
                double c = l.lateralOffsetM() + other.lateralOffsetM();
                double w = other.type().widthM() / 2.0;
                if (rear >= fromM - 1e-9 && c + w > center - half && c - w < center + half
                        && (best == null || rear < best.rearM())) {
                    double front = OccupancyIndex.mapPosition(o.frontM(), l.lengthM(), lane.lengthM());
                    best = new Neighbor(other, rear, front, c - w, c + w);
                }
            }
        }
        return best;
    }

    /**
     * Freie Länge am Anfang einer Zielspur für ein Einsatzfahrzeug: ausweichende Fahrzeuge mit Lücke
     * daneben zählen nicht; Sperrflächen der Spur schon.
     */
    static double freeSpaceAtStart(Vehicle e, Lane lane, OccupancyIndex occupancy) {
        double free = lane.lengthM();
        Neighbor obstacle = futureObstacle(e, lane, 0.0, occupancy);
        if (obstacle != null) {
            free = obstacle.rearM();
        }
        LaneRestriction barrier = occupancy.firstBarrierAhead(lane.id(), 0.0);
        return barrier == null ? free : Math.min(free, barrier.fromM());
    }
}
