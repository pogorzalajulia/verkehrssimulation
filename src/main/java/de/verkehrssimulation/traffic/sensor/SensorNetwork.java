package de.verkehrssimulation.traffic.sensor;

import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.traffic.IntersectionLayout;
import de.verkehrssimulation.traffic.SignalPhase;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Alle virtuellen Messstellen und ihre Auswertung (Abschnitt 6.3.1).
 *
 * <p><b>Ausstattung der Referenzkarte:</b> Jede Zufahrtsspur eines Ampelknotens erhält eine
 * Induktionsschleife; Zufahrten der Hauptachse zusätzlich ein Radar, alle übrigen eine Kamera. So
 * sind alle drei Sensorarten im Einsatz und Nebel wirkt auf Neben- und Hauptrichtung verschieden.</p>
 *
 * <p><b>Messung:</b> Schleifenimpulse werden in jedem Subschritt erfasst (die Front überquert die
 * vordere Feldkante – auch wenn das ganze Feld in einem Subschritt durchfahren wird). Einmal je
 * Modellsekunde entsteht ein unveränderlicher {@link MeasurementSet}. Fahrzeuge werden nach Spur
 * und beabsichtigter Bewegung einer Phase zugeordnet; ein Fahrzeug zählt je Phase höchstens einmal,
 * auch wenn mehrere Sensoren es erfassen. Liefert eine Spur nur noch Schleifendaten, ergibt eine
 * anhaltende Belegung (≥ 1 s) eine geschätzte Anforderung. Hat eine Spur gar keine verlässliche
 * Messstelle, während andere Spuren derselben Phase messen, erhält die Phase eine Ersatzanforderung,
 * damit die unbeobachtete Spur nicht vergessen wird.</p>
 */
public final class SensorNetwork {

    /** Abstand der vorderen (dem Verkehr zugewandten) Feldkante der Schleife zur Haltelinie (m). */
    public static final double LOOP_FAR_EDGE_M = 5.0;
    /** Länge des Schleifenmessfelds (m); es reicht von 5 m bis 3 m vor der Linie. */
    public static final double LOOP_LENGTH_M = 2.0;
    /** Unter diesem Tempo gilt ein erkanntes Fahrzeug als wartend (Q). */
    public static final double WAITING_SPEED_MPS = 2.0;
    /** Ankömmlinge (A) mit voraussichtlicher Ankunft innerhalb dieser Zeit. */
    public static final double ARRIVAL_HORIZON_S = 8.0;
    /** Anhaltende Schleifenbelegung, ab der eine Anforderung geschätzt wird (s). */
    public static final int LOOP_PRESENCE_FOR_REQUEST_S = 1;

    private final RoadNetwork network;
    private final Map<String, List<Sensor>> byIntersection = new TreeMap<>();
    private final Map<String, Sensor> byId = new TreeMap<>();
    private final Map<String, Sensor> loopByLane = new HashMap<>();
    private final Set<String> failed = new TreeSet<>();
    private final Map<String, Integer> impulses = new HashMap<>();
    private final Map<String, Integer> occupiedSeconds = new HashMap<>();

    private SensorNetwork(RoadNetwork network) {
        this.network = network;
    }

    /** Standardausstattung für die angegebenen Ampelknoten. */
    public static SensorNetwork standard(RoadNetwork network, Collection<String> signalizedIntersections) {
        SensorNetwork s = new SensorNetwork(network);
        for (String node : new TreeSet<>(signalizedIntersections)) {
            List<Road> incoming = new ArrayList<>();
            for (Road r : network.incomingRoads(node)) {
                if (r.kind() == EdgeKind.ROAD) {
                    incoming.add(r);
                }
            }
            Set<String> main = new HashSet<>(IntersectionLayout.mainAxis(incoming));
            for (Road r : incoming) {
                for (Lane lane : r.lanes()) {
                    s.add(Sensor.of(node, lane.id(), SensorType.LOOP));
                    s.add(Sensor.of(node, lane.id(), main.contains(r.id()) ? SensorType.RADAR : SensorType.CAMERA));
                }
            }
        }
        return s;
    }

    /** Eigene Ausstattung (Editor, Tests); Sensoren müssen an Zufahrtsspuren ihres Knotens liegen. */
    public static SensorNetwork of(RoadNetwork network, Collection<Sensor> sensors) {
        SensorNetwork s = new SensorNetwork(network);
        for (Sensor sensor : sensors) {
            if (!network.lane(sensor.laneId()).road().toId().equals(sensor.intersectionId())) {
                throw new IllegalArgumentException("Sensor " + sensor.id() + ": Spur endet nicht an " + sensor.intersectionId());
            }
            s.add(sensor);
        }
        return s;
    }

    private void add(Sensor sensor) {
        byIntersection.computeIfAbsent(sensor.intersectionId(), k -> new ArrayList<>()).add(sensor);
        byId.put(sensor.id(), sensor);
        if (sensor.type() == SensorType.LOOP) {
            loopByLane.put(sensor.laneId(), sensor);
        }
    }

    public List<Sensor> sensorsAt(String intersectionId) {
        return Collections.unmodifiableList(byIntersection.getOrDefault(intersectionId, List.of()));
    }

    public Collection<Sensor> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    public Sensor sensor(String id) {
        Sensor s = byId.get(id);
        if (s == null) {
            throw new IllegalArgumentException("Unbekannter Sensor: " + id);
        }
        return s;
    }

    public boolean isFailed(String sensorId) {
        return failed.contains(sensorId);
    }

    /** Setzt den Ausfallzustand eines Sensors; liefert {@code true}, wenn sich etwas geändert hat. */
    public boolean setFailed(String sensorId, boolean value) {
        sensor(sensorId);
        boolean changed = value ? failed.add(sensorId) : failed.remove(sensorId);
        if (value) {
            occupiedSeconds.remove(sensorId);
            impulses.remove(sensorId);
        }
        return changed;
    }

    /** Lage der vorderen Feldkante der Schleife einer Spur in Spurkoordinaten. */
    public static double loopFieldStartM(double laneLengthM) {
        return Math.max(0.0, laneLengthM - LOOP_FAR_EDGE_M);
    }

    /**
     * Erfasst Einfahrtsimpulse eines Subschritts: Die Front überquert die vordere Feldkante zwischen
     * {@code previousFrontM} und {@code newFrontM} (Spurkoordinaten). Wer die Spur im selben Subschritt
     * verlassen hat, übergibt {@link Double#POSITIVE_INFINITY}.
     */
    public void observeSubStep(String laneId, double previousFrontM, double newFrontM) {
        Sensor loop = loopByLane.get(laneId);
        if (loop == null || failed.contains(loop.id())) {
            return;
        }
        double edge = loopFieldStartM(network.lane(laneId).lengthM());
        if (previousFrontM < edge && newFrontM >= edge) {
            impulses.merge(loop.id(), 1, Integer::sum);
        }
    }

    /**
     * Bildet den Messsatz eines Knotens für die Modellsekunde {@code tick}.
     *
     * @param observations Fahrzeuge, deren Front auf einer Zufahrtsspur dieses Knotens steht
     * @param phases       Phasen der Anlage (anfordernde Gruppen)
     * @param fog          Nebel verkürzt die Reichweite von Radar und Kamera
     */
    public MeasurementSet measure(String intersectionId, long tick, List<VehicleObservation> observations,
                                  List<SignalPhase> phases, boolean fog) {
        Map<String, List<VehicleObservation>> byLane = new HashMap<>();
        Map<Integer, VehicleObservation> byVehicle = new HashMap<>();
        for (VehicleObservation o : observations) {
            byLane.computeIfAbsent(o.laneId(), k -> new ArrayList<>()).add(o);
            byVehicle.put(o.vehicleId(), o);
        }
        List<SensorReading> readings = new ArrayList<>();
        Map<String, List<SensorReading>> readingsByLane = new HashMap<>();
        for (Sensor s : sensorsAt(intersectionId)) {
            SensorReading r = read(s, byLane.getOrDefault(s.laneId(), List.of()), fog);
            readings.add(r);
            readingsByLane.computeIfAbsent(s.laneId(), k -> new ArrayList<>()).add(r);
        }
        Map<String, PhaseDemand> demand = new LinkedHashMap<>();
        List<String> unobservable = new ArrayList<>();
        for (SignalPhase phase : phases) {
            PhaseDemand d = demandOf(phase, readingsByLane, byVehicle);
            demand.put(phase.id(), d);
            if (!d.observed()) {
                unobservable.add(phase.id());
            }
        }
        return new MeasurementSet(intersectionId, tick, readings, demand, unobservable);
    }

    private SensorReading read(Sensor s, List<VehicleObservation> onLane, boolean fog) {
        if (failed.contains(s.id())) {
            return new SensorReading(s, false, List.of(), false, 0, 0.0);
        }
        if (s.type() == SensorType.LOOP) {
            double near = LOOP_FAR_EDGE_M - LOOP_LENGTH_M;
            boolean occupied = false;
            for (VehicleObservation o : onLane) {
                occupied |= o.frontToLineM() < LOOP_FAR_EDGE_M && o.rearToLineM() > near;
            }
            occupiedSeconds.put(s.id(), occupied ? occupiedSeconds.getOrDefault(s.id(), 0) + 1 : 0);
            int count = impulses.getOrDefault(s.id(), 0);
            impulses.put(s.id(), 0);
            return new SensorReading(s, true, List.of(), occupied, count, 0.0);
        }
        double range = s.type().rangeM(fog);
        List<Integer> ids = new ArrayList<>();
        for (VehicleObservation o : onLane) {
            if (o.frontToLineM() >= -1e-9 && o.frontToLineM() <= range + 1e-9) {
                ids.add(o.vehicleId());
            }
        }
        Collections.sort(ids);
        return new SensorReading(s, true, ids, false, 0, range);
    }

    private PhaseDemand demandOf(SignalPhase phase, Map<String, List<SensorReading>> readingsByLane,
                                 Map<Integer, VehicleObservation> byVehicle) {
        int queued = 0;
        int arriving = 0;
        boolean observed = false;
        boolean limited = false;
        boolean estimated = false;
        Set<Integer> counted = new TreeSet<>();
        List<String> notes = new ArrayList<>();
        for (String laneId : lanesOf(phase)) {
            List<SensorReading> lane = readingsByLane.getOrDefault(laneId, List.of());
            List<SensorReading> wide = lane.stream().filter(r -> r.healthy() && r.sensor().type().identifiesVehicles()).toList();
            SensorReading loop = lane.stream().filter(r -> r.healthy() && r.sensor().type() == SensorType.LOOP).findFirst().orElse(null);
            if (!wide.isEmpty()) {
                observed = true;
                for (SensorReading r : wide) {
                    for (int id : r.vehicleIds()) {
                        VehicleObservation o = byVehicle.get(id);
                        if (o == null || !belongs(o, laneId, phase) || !counted.add(id)) {
                            continue; // je Phase höchstens einmal
                        }
                        if (o.speedMps() < WAITING_SPEED_MPS) {
                            queued++;
                        } else if (o.frontToLineM() / o.speedMps() <= ARRIVAL_HORIZON_S) {
                            arriving++;
                        } else {
                            counted.remove(id);
                        }
                    }
                }
            } else if (loop != null) {
                observed = true;
                limited = true;
                notes.add(laneId + " nur Schleife");
                if (occupiedSeconds.getOrDefault(loop.sensor().id(), 0) >= LOOP_PRESENCE_FOR_REQUEST_S) {
                    queued++;
                    estimated = true;
                }
            } else {
                limited = true;
                notes.add(laneId + " ohne Messung");
            }
        }
        if (observed && notes.stream().anyMatch(n -> n.endsWith("ohne Messung")) && queued == 0) {
            queued = 1; // Ersatzanforderung: die unbeobachtete Spur wird nicht vergessen
            estimated = true;
            notes.add("Ersatzanforderung");
        }
        return new PhaseDemand(phase.id(), phase.label(), queued, arriving, observed, limited, estimated,
                new ArrayList<>(counted), String.join(", ", notes));
    }

    /** Zufahrtsspuren, von denen eine Fahrbeziehung dieser Phase ausgeht. */
    private List<String> lanesOf(SignalPhase phase) {
        Set<String> lanes = new TreeSet<>();
        for (String movementId : phase.movementIds()) {
            lanes.add(network.movement(movementId).fromLane().id());
        }
        return new ArrayList<>(lanes);
    }

    private boolean belongs(VehicleObservation o, String laneId, SignalPhase phase) {
        if (o.intendedMovementId() != null) {
            return phase.contains(o.intendedMovementId());
        }
        for (Movement m : network.movementsFromLane(laneId)) {
            if (phase.contains(m.id())) {
                return true;
            }
        }
        return false;
    }
}
