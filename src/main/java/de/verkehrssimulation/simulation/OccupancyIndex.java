package de.verkehrssimulation.simulation;

import de.verkehrssimulation.events.EventManager;
import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.Vehicle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Belegung aller Stücke (Spuren und Fahrbeziehungen) aus dem gemeinsamen Vorzustand eines
 * Subschritts. Ein Fahrzeug belegt vom Heck bis zur Front; ragt das Heck auf vorherige Stücke,
 * entsteht dort je ein weiteres Intervall – aber keine zweite Fahrzeuginstanz.
 *
 * <p>Während eines Spurwechsels belegt ein Fahrzeug zusätzlich das entsprechende Intervall der
 * Ausgangsspur ({@code laneChangeGhost}). Folgen, Einfahrten, Spurwechsel und Stauerkennung lesen
 * dieselben Belegungsdaten.</p>
 *
 * <p>Ab S10 liefert der Index zusätzlich die Sperrflächen und Geschwindigkeitsauflagen der Ereignisse.
 * Sperrflächen sind ortsfeste Hindernisse: Wer vor ihrem Anfang fährt, hält davor; wer sich bei
 * Beginn der Sperre bereits darin befindet, darf sie verlassen.</p>
 */
final class OccupancyIndex {

    /** Ein belegtes Längsintervall [rearM, frontM] eines Fahrzeugs auf einem Stück. */
    record Occupant(Vehicle vehicle, double rearM, double frontM, boolean frontOnThisSegment, boolean laneChangeGhost) {
    }

    private static final Comparator<Occupant> BY_REAR = Comparator
            .comparingDouble(Occupant::rearM)
            .thenComparingInt(o -> o.vehicle().id());

    private final Map<String, List<Occupant>> bySegment = new HashMap<>();
    private final RoadNetwork network;
    private final EventManager events;

    private OccupancyIndex(RoadNetwork network, EventManager events) {
        this.network = network;
        this.events = events;
    }

    static OccupancyIndex build(Collection<Vehicle> drivingVehicles, RoadNetwork network) {
        return build(drivingVehicles, network, null);
    }

    /** Belegung samt Sperrflächen und Auflagen der aktiven Ereignisse ({@code events} darf fehlen). */
    static OccupancyIndex build(Collection<Vehicle> drivingVehicles, RoadNetwork network, EventManager events) {
        OccupancyIndex index = new OccupancyIndex(network, events);
        for (Vehicle v : drivingVehicles) {
            double length = v.type().lengthM();
            double front = v.frontPositionM();
            index.add(v.segmentId(), new Occupant(v, Math.max(0.0, front - length), front, true, false));
            Vehicle.LaneChange change = v.laneChange();
            if (change != null) {
                double sourceFront = mapPosition(front, network.segment(v.segmentId()).lengthM(),
                        network.segment(change.sourceLaneId()).lengthM());
                index.add(change.sourceLaneId(), new Occupant(v, Math.max(0.0, sourceFront - length), sourceFront, true, true));
            }
            double remaining = length - front;
            for (Vehicle.TrailEntry entry : v.trail()) {
                if (remaining <= 0.0) {
                    break;
                }
                double rear = Math.max(0.0, entry.lengthM() - remaining);
                index.add(entry.segmentId(), new Occupant(v, rear, entry.lengthM(), false, false));
                remaining -= entry.lengthM();
            }
        }
        for (List<Occupant> list : index.bySegment.values()) {
            list.sort(BY_REAR);
        }
        return index;
    }

    /** Überträgt eine Längsposition zwischen parallelen Spuren über den Längenanteil. */
    static double mapPosition(double position, double fromLengthM, double toLengthM) {
        return Math.min(toLengthM, Math.max(0.0, position * toLengthM / fromLengthM));
    }

    private void add(String segmentId, Occupant occupant) {
        bySegment.computeIfAbsent(segmentId, k -> new ArrayList<>()).add(occupant);
    }

    List<Occupant> on(String segmentId) {
        return bySegment.getOrDefault(segmentId, List.of());
    }

    /** Freie Länge vom Anfang des Stücks bis zum hintersten Heck bzw. zur ersten Sperrfläche. */
    double freeSpaceAtStart(String segmentId) {
        List<Occupant> list = on(segmentId);
        double free = list.isEmpty() ? network.segment(segmentId).lengthM() : list.get(0).rearM();
        LaneRestriction barrier = firstBarrierAhead(segmentId, 0.0);
        return barrier == null ? free : Math.min(free, barrier.fromM());
    }

    /**
     * Nächste Sperrfläche, deren Anfang bei oder vor {@code fromPosition} liegt, oder {@code null}.
     * Eine Sperre, in der sich die Position bereits befindet, zählt nicht (Verlassen erlaubt).
     */
    LaneRestriction firstBarrierAhead(String segmentId, double fromPosition) {
        if (events == null || !events.hasRestrictions(segmentId)) {
            return null;
        }
        LaneRestriction best = null;
        for (LaneRestriction r : events.restrictionsOn(segmentId)) {
            if (r.blocked() && r.fromM() >= fromPosition - 1e-9 && (best == null || r.fromM() < best.fromM())) {
                best = r;
            }
        }
        return best;
    }

    /** Sperrfläche, die das Intervall [fromM, toM] auf der Spur überschneidet, oder {@code null}. */
    LaneRestriction barrierWithin(String segmentId, double fromM, double toM) {
        if (events == null || !events.hasRestrictions(segmentId)) {
            return null;
        }
        for (LaneRestriction r : events.restrictionsOn(segmentId)) {
            if (r.blocked() && r.fromM() <= toM + 1e-9 && r.toM() >= fromM - 1e-9) {
                return r;
            }
        }
        return null;
    }

    /** Geschwindigkeitsauflagen der Ereignisse auf diesem Stück. */
    List<LaneRestriction> limitsOn(String segmentId) {
        if (events == null || !events.hasRestrictions(segmentId)) {
            return List.of();
        }
        List<LaneRestriction> list = new ArrayList<>();
        for (LaneRestriction r : events.restrictionsOn(segmentId)) {
            if (!r.blocked()) {
                list.add(r);
            }
        }
        return list;
    }

    EventManager events() {
        return events;
    }

    RoadNetwork network() {
        return network;
    }

    /**
     * Nächstes Hindernis vor {@code fromPosition} auf diesem Stück (Heck eines anderen Fahrzeugs),
     * oder {@code null}.
     */
    Occupant firstAhead(String segmentId, double fromPosition, Vehicle self) {
        for (Occupant o : on(segmentId)) {
            if (o.vehicle() != self && o.rearM() >= fromPosition - 1e-9) {
                return o;
            }
        }
        return null;
    }

    /** Fahrzeuge, deren belegtes Intervall auf diesem Stück sich mit dem eigenen überschneidet. */
    List<Occupant> overlapping(String segmentId, Occupant self) {
        List<Occupant> result = new ArrayList<>();
        for (Occupant o : on(segmentId)) {
            if (o.vehicle() != self.vehicle() && o.rearM() < self.frontM() - 1e-6 && o.frontM() > self.rearM() + 1e-6) {
                result.add(o);
            }
        }
        return result;
    }

    Map<String, List<Occupant>> all() {
        return bySegment;
    }
}
