package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.Crossing;
import de.verkehrssimulation.map.CrossingType;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Pose;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.WaitReason;
import de.verkehrssimulation.walking.CrossingSignal;
import de.verkehrssimulation.walking.FootRouter;
import de.verkehrssimulation.walking.Pedestrian;
import de.verkehrssimulation.walking.PedestrianState;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fußverkehr (S12, Abschnitt 6.9 und 6.9.1).
 *
 * <ul>
 *   <li><b>Personen</b> gehen mit 1,4 m/s auf Gehwegen zwischen Gehweg-Endpunkten. Ein Ziel wird aus den von
 *       der Position aus erreichbaren Endpunkten mit dem Zufallsstrom „Fußgänger“ gewählt (ein Wert je Wahl,
 *       einer für die Aufenthaltsdauer 30–120 s). Ohne erreichbares Ziel bleibt die Person stehen.</li>
 *   <li><b>Start</b> nur an einer freien Position (keine andere Person näher als {@value #START_CLEARANCE_M} m am
 *       Startpunkt); sonst bleibt die Startanforderung erhalten und wird im nächsten Tick erneut geprüft.</li>
 *   <li><b>Querung</b> nur über markierte Übergänge. Am Bordstein prüft die Person Zebrastreifen bzw. Signal und
 *       betritt die Querung erst, wenn kein Fahrzeug darauf steht oder sie nicht mehr anhalten kann.</li>
 *   <li><b>Fahrzeuge</b> halten {@value #STOP_LINE_GAP_M} m vor dem Übergang: am Zebrastreifen für querende und
 *       erkennbar querungswillige Personen (wartend oder höchstens {@value #CURB_REQUEST_M} m vor dem Bordstein),
 *       an der Fußgängerampel bei Gelb (wenn ein Anhalten mit Betriebsbremse möglich ist) und Rot. Sie halten
 *       auch vor dem Übergang, wenn dahinter kein Platz ist.</li>
 * </ul>
 * Fußgänger und Fahrgastzahlen des Linienbetriebs sind getrennte Populationen.
 */
final class WalkingService implements StopPoints {

    static final double START_CLEARANCE_M = 1.0;
    static final double CURB_REQUEST_M = 3.0;
    static final double STOP_LINE_GAP_M = 1.0;
    static final long MIN_STAY_S = 30;
    static final long MAX_STAY_S = 120;

    private record PendingStart(long tick, String nodeId, boolean visitor) {
    }

    private final Simulation sim;
    private RoadNetwork network;
    private FootRouter router;
    private List<String> endpoints;
    private final Map<String, Crossing> crossingByFootRoad = new HashMap<>();
    private final Map<String, CrossingSignal> signals = new TreeMap<>();
    private final Map<Integer, Pedestrian> pedestrians = new TreeMap<>();
    private final List<PendingStart> pending = new ArrayList<>();
    private final Map<String, List<String>> targetsCache = new HashMap<>();
    private final RandomStream random;
    private int nextId = 1;
    private int roundRobin;
    private long crossingsCompleted;
    private long blockedStarts;
    private double lastCrossingDurationS = Double.NaN;

    WalkingService(Simulation sim, RandomStream random) {
        this.sim = sim;
        this.network = sim.network();
        this.router = new FootRouter(network);
        this.endpoints = FootRouter.endpoints(network);
        this.random = random;
        for (Crossing c : network.crossings().values()) {
            for (String id : c.footRoadIds()) {
                crossingByFootRoad.put(id, c);
            }
            if (c.type() == CrossingType.SIGNAL) {
                signals.put(c.id(), new CrossingSignal());
            }
        }
    }

    /**
     * Nach einer Kartenänderung (S13): Gehwegsuche, Endpunkte und Übergänge neu; Fußgängerampeln bestehender
     * Übergänge behalten ihren Zustand. Personen, deren Weg einen entfallenen Abschnitt enthält, verlassen den
     * Bereich; Startanforderungen an entfallenen Endpunkten verfallen.
     */
    void rebind(RoadNetwork newNetwork) {
        this.network = newNetwork;
        this.router = new FootRouter(newNetwork);
        this.endpoints = FootRouter.endpoints(newNetwork);
        targetsCache.clear();
        crossingByFootRoad.clear();
        Map<String, CrossingSignal> old = new TreeMap<>(signals);
        signals.clear();
        for (Crossing c : newNetwork.crossings().values()) {
            for (String id : c.footRoadIds()) {
                crossingByFootRoad.put(id, c);
            }
            if (c.type() == CrossingType.SIGNAL) {
                signals.put(c.id(), old.getOrDefault(c.id(), new CrossingSignal()));
            }
        }
        for (Pedestrian p : new ArrayList<>(pedestrians.values())) {
            boolean broken = !newNetwork.hasIntersection(p.nodeId())
                    || p.path().stream().anyMatch(id -> !newNetwork.hasRoad(id));
            if (broken) {
                pedestrians.remove(p.id());
                sim.log(LogEntry.Category.TRAFFIC, p.label() + " verlässt den Bereich – Gehweg entfernt (Kartenänderung)");
            }
        }
        pending.removeIf(s -> !endpoints.contains(s.nodeId()));
    }

    /** Personen, deren Weg nach der Kartenänderung einen entfallenen Abschnitt enthielte (Vorschau). */
    List<String> removalEffects(RoadNetwork candidate) {
        List<String> out = new ArrayList<>();
        for (Pedestrian p : pedestrians.values()) {
            if (!candidate.hasIntersection(p.nodeId()) || p.path().stream().anyMatch(id -> !candidate.hasRoad(id))) {
                out.add(p.label() + " verlässt den Bereich (Gehweg entfällt)");
            }
        }
        return out;
    }

    /** Grundmenge und zusätzliche Starts eines Szenarios (bei Laufbeginn). */
    void configure(WalkingSetup setup, long now) {
        if (endpoints.isEmpty()) {
            if (setup.baseCount() > 0) {
                sim.log(LogEntry.Category.SYSTEM, "Karte " + network.name() + " hat kein Gehwegnetz – " + setup.baseCount()
                        + " Fußgänger nicht erzeugt");
            }
            return;
        }
        for (int i = 0; i < setup.baseCount(); i++) {
            pending.add(new PendingStart(now, endpoints.get(i % endpoints.size()), false));
        }
        for (WalkingSetup.ExtraStart e : setup.extra()) {
            String node = e.nodeId() != null ? e.nodeId() : endpoints.get(roundRobin++ % endpoints.size());
            pending.add(new PendingStart(now + e.atSecond(), node, true));
        }
        sim.log(LogEntry.Category.SYSTEM, "Fußverkehr: Grundmenge " + setup.baseCount() + ", zusätzliche Starts "
                + setup.extra().size() + ", " + endpoints.size() + " Gehweg-Endpunkte, " + network.crossings().size() + " Übergänge");
    }

    /**
     * Manuelle Platzierung (Sandbox): Person beginnt am Gehweg-Endpunkt, geht einen Weg zu einem zufällig
     * gewählten erreichbaren Ziel und verlässt danach den Bereich (wie ein zusätzlicher Start).
     */
    void place(String nodeId, long now) {
        if (!endpoints.contains(nodeId)) {
            throw new IllegalArgumentException("'" + nodeId + "' ist kein Gehweg-Endpunkt; zulässig: "
                    + (endpoints.isEmpty() ? "keine (Karte ohne Gehwegnetz)" : String.join(", ", endpoints)));
        }
        pending.add(new PendingStart(now, nodeId, true));
    }

    List<String> endpoints() {
        return endpoints;
    }

    // ===== Takt ======================================================================================

    void beginTick(long t) {
        startPending(t);
        for (Pedestrian p : new ArrayList<>(pedestrians.values())) {
            if (p.state() == PedestrianState.STAYING && p.stayUntil() <= t) {
                chooseWalk(p, t);
            }
        }
        for (Map.Entry<String, CrossingSignal> e : signals.entrySet()) {
            Crossing c = network.crossings().get(e.getKey());
            e.getValue().update(t, requested(c), onCrossing(c));
        }
    }

    private void startPending(long t) {
        List<PendingStart> due = new ArrayList<>();
        for (PendingStart s : pending) {
            if (s.tick() <= t) {
                due.add(s);
            }
        }
        for (PendingStart s : due) {
            if (!startFree(s.nodeId())) {
                blockedStarts++;
                continue; // Startplatz belegt: Anforderung bleibt erhalten
            }
            pending.remove(s);
            Pedestrian p = new Pedestrian(nextId++, s.nodeId(), s.visitor(), t);
            pedestrians.put(p.id(), p);
            chooseWalk(p, t);
        }
    }

    private boolean startFree(String nodeId) {
        for (Pedestrian other : pedestrians.values()) {
            String road = other.currentRoadId();
            if (road != null && network.road(road).fromId().equals(nodeId) && other.positionM() < START_CLEARANCE_M) {
                return false;
            }
        }
        return true;
    }

    private void chooseWalk(Pedestrian p, long t) {
        List<String> targets = targetsCache.computeIfAbsent(p.nodeId(), n -> router.reachableTargets(n, endpoints));
        if (targets.isEmpty()) {
            p.setDetail("kein erreichbares Ziel im Gehwegnetz");
            return;
        }
        if (!startFree(p.nodeId())) {
            p.setDetail("Startplatz belegt – wartet");
            return;
        }
        String target = targets.get(Math.min(targets.size() - 1, (int) (random.nextUnit() * targets.size())));
        p.startWalk(target, router.route(p.nodeId(), target));
    }

    // ===== Subschritt =================================================================================

    /** Bewegung der Personen nach der Fahrzeugbewegung desselben Subschritts. */
    void afterSubStep(long tick, int subStep, double dt, OccupancyIndex occupancy) {
        double now = tick + subStep * dt;
        for (Pedestrian p : new ArrayList<>(pedestrians.values())) {
            switch (p.state()) {
                case WAITING_AT_CROSSING -> tryEnter(p, now, dt, occupancy);
                case WALKING, CROSSING -> walk(p, now, dt, tick);
                default -> {
                    // steht am Ziel bzw. hat den Bereich verlassen
                }
            }
        }
    }

    private void walk(Pedestrian p, double now, double dt, long tick) {
        Road road = network.road(p.currentRoadId());
        double length = road.lane(0).lengthM();
        p.advance(Pedestrian.SPEED_MPS * dt);
        if (p.positionM() < length - 1e-9) {
            return;
        }
        if (p.state() == PedestrianState.CROSSING) {
            lastCrossingDurationS = now + dt - p.crossingStartedS();
            p.endCrossing();
            crossingsCompleted++;
        }
        if (p.index() + 1 >= p.path().size()) {
            long stay = MIN_STAY_S + (long) Math.floor(random.nextUnit() * (MAX_STAY_S - MIN_STAY_S + 1));
            p.arrive(tick + 1 + stay);
            if (p.state() == PedestrianState.LEFT) {
                pedestrians.remove(p.id());
                sim.log(LogEntry.Category.TRAFFIC, p.label() + " am Ziel " + network.intersection(p.nodeId()).name()
                        + " – verlässt den Bereich (" + p.crossings() + " Querung(en))");
            }
            return;
        }
        p.nextRoad();
        Crossing c = crossingByFootRoad.get(p.currentRoadId());
        if (c != null) {
            p.waitAtCrossing("prüft " + c.type().label() + " " + c.name());
        }
    }

    private void tryEnter(Pedestrian p, double now, double dt, OccupancyIndex occupancy) {
        Crossing c = crossingByFootRoad.get(p.currentRoadId());
        String blocker = entryBlocker(c, occupancy);
        if (blocker == null) {
            p.beginCrossing(now + dt); // betritt die Querung zum Ende dieses Subschritts
        } else {
            p.setDetail(blocker);
        }
    }

    /** Grund, warum eine Person den Übergang jetzt nicht betreten darf, oder {@code null}. */
    String entryBlocker(Crossing c, OccupancyIndex occupancy) {
        if (c.type() == CrossingType.SIGNAL && !signals.get(c.id()).pedestriansMayEnter()) {
            return "wartet auf Fußgängergrün an " + c.name() + " (" + signals.get(c.id()).phase().label() + ")";
        }
        for (Crossing.CrossedLane cl : c.lanes()) {
            double zoneFrom = cl.positionM() - c.halfWidthM();
            double zoneTo = cl.positionM() + c.halfWidthM();
            for (OccupancyIndex.Occupant o : occupancy.on(cl.laneId())) {
                Vehicle v = o.vehicle();
                if (o.frontM() > zoneFrom && o.rearM() < zoneTo) {
                    return "wartet an " + c.name() + ": " + v.label() + " steht bzw. fährt auf dem Übergang";
                }
                double stopLine = zoneFrom - STOP_LINE_GAP_M;
                double d = stopLine - o.frontM();
                if (o.frontOnThisSegment() && o.frontM() <= zoneFrom && v.speedMps() > 0.5 && !decidesToStop(v, c, d)) {
                    return "wartet an " + c.name() + ": " + v.label() + Units.format(" kann nicht mehr anhalten (%.0f km/h)",
                            Units.mpsToKmh(v.speedMps()));
                }
            }
        }
        return null;
    }

    private boolean canStop(Vehicle v, double distanceM) {
        double brake = sim.effectiveServiceBrake(v);
        return distanceM >= v.speedMps() * v.speedMps() / (2.0 * brake) - 0.3;
    }

    /**
     * Erste Haltentscheidung vor einem geschlossenen Übergang (S16): halten nur, wer mit Betriebsbremsung samt einem
     * Subschritt Weg vor der Haltelinie zum Stehen kommt; sonst fährt das Fahrzeug noch über den Übergang (wie bei Gelb an
     * Fahrzeugampeln). Wer schon für diesen Übergang bremst, bleibt bei der milderen Regel {@link #canStop} – sonst würde ein
     * fast stehendes Fahrzeug wieder losfahren. Vorher galt nur die mildere Regel; im Referenztag erzwang sie an der
     * Fußgängerampel Zentrum eine Bremsung über der Betriebsbremse.
     */
    private boolean decidesToStop(Vehicle v, Crossing c, double distanceM) {
        boolean committed = v.waitReason() == WaitReason.CROSSING && v.waitDetail() != null && v.waitDetail().contains(c.name());
        if (committed) {
            return canStop(v, distanceM);
        }
        double brake = sim.effectiveServiceBrake(v);
        return distanceM >= v.speedMps() * v.speedMps() / (2.0 * brake) + v.speedMps() / sim.config().subStepsPerSecond();
    }

    // ===== Haltepunkte für Fahrzeuge ==================================================================

    @Override
    public Point next(Vehicle v, Lane lane, int routeIndex, double fromM, double startDistanceM, OccupancyIndex occupancy) {
        List<Crossing> list = network.crossingsOnLane(lane.id());
        if (list.isEmpty()) {
            return null;
        }
        Point best = null;
        for (Crossing c : list) {
            double pos = c.positionOn(lane.id());
            double stopLine = pos - c.halfWidthM() - STOP_LINE_GAP_M;
            if (stopLine < fromM - 0.5 || (best != null && stopLine >= best.frontM())) {
                continue;
            }
            double distance = startDistanceM + stopLine;
            String closed = closedReason(c);
            if (closed != null) {
                if (v.speedMps() < 0.5 || decidesToStop(v, c, distance)) {
                    best = new Point(stopLine, WaitReason.CROSSING, closed);
                }
                continue; // kann nicht mehr anhalten: fährt über den Übergang (wie bei Gelb)
            }
            OccupancyIndex.Occupant leader = occupancy.firstAhead(lane.id(), stopLine, v);
            if (leader != null && leader.vehicle().speedMps() < 1.0
                    && leader.rearM() < pos + c.halfWidthM() + v.type().lengthM() + sim.config().standstillGapM()) {
                best = new Point(stopLine, WaitReason.CROSSING, "hält vor " + c.type().label() + " " + c.name()
                        + " – dahinter kein Platz (" + leader.vehicle().label() + ")");
            }
        }
        return best;
    }

    /** Warum Fahrzeuge am Übergang halten müssen, oder {@code null}, wenn sie passieren dürfen. */
    String closedReason(Crossing c) {
        if (c.type() == CrossingType.SIGNAL) {
            CrossingSignal s = signals.get(c.id());
            return s.vehiclesGreen() ? null : "Fußgängerampel " + c.name() + ": " + s.phase().label()
                    + (onCrossing(c) > 0 ? " (" + onCrossing(c) + " Person(en) räumen)" : "");
        }
        int crossing = onCrossing(c);
        if (crossing > 0) {
            return "Zebrastreifen " + c.name() + ": " + crossing + " Person(en) queren";
        }
        return requested(c) ? "Zebrastreifen " + c.name() + ": Person will queren (Vorrang)" : null;
    }

    /** Wartende oder höchstens 3 m vor dem Bordstein auf den Übergang zugehende Personen. */
    private boolean requested(Crossing c) {
        for (Pedestrian p : pedestrians.values()) {
            String road = p.currentRoadId();
            if (road == null) {
                continue;
            }
            if (p.state() == PedestrianState.WAITING_AT_CROSSING && c.footRoadIds().contains(road)) {
                return true;
            }
            if (p.state() == PedestrianState.WALKING && p.index() + 1 < p.path().size()
                    && c.footRoadIds().contains(p.path().get(p.index() + 1))
                    && network.road(road).lane(0).lengthM() - p.positionM() <= CURB_REQUEST_M) {
                return true;
            }
        }
        return false;
    }

    private int onCrossing(Crossing c) {
        int n = 0;
        for (Pedestrian p : pedestrians.values()) {
            if (p.state() == PedestrianState.CROSSING && c.footRoadIds().contains(p.currentRoadId())) {
                n++;
            }
        }
        return n;
    }

    private int waitingAt(Crossing c) {
        int n = 0;
        for (Pedestrian p : pedestrians.values()) {
            if (p.state() == PedestrianState.WAITING_AT_CROSSING && c.footRoadIds().contains(p.currentRoadId())) {
                n++;
            }
        }
        return n;
    }

    // ===== Lesezugriffe ================================================================================

    List<SimulationSnapshot.PedestrianView> pedestrianViews() {
        List<SimulationSnapshot.PedestrianView> list = new ArrayList<>();
        for (Pedestrian p : pedestrians.values()) {
            String road = p.currentRoadId();
            if (road == null) {
                continue;
            }
            Lane lane = network.road(road).lane(0);
            Pose pose = lane.poseAt(Math.max(0.0, Math.min(lane.lengthM(), p.positionM())));
            String detail = p.detail().isEmpty() ? p.state().label() + " nach " + network.intersection(p.destinationNodeId()).name()
                    : p.detail();
            list.add(new SimulationSnapshot.PedestrianView(p.id(), pose.position(), Math.atan2(pose.direction().y(), pose.direction().x()),
                    p.state().label(), detail, network.intersection(p.destinationNodeId()).name(), p.state() == PedestrianState.CROSSING));
        }
        return List.copyOf(list);
    }

    List<SimulationSnapshot.CrossingView> crossingViews() {
        List<SimulationSnapshot.CrossingView> list = new ArrayList<>();
        for (Crossing c : network.crossings().values()) {
            String closed = closedReason(c);
            String state = c.type() == CrossingType.SIGNAL ? signals.get(c.id()).phase().label()
                    : onCrossing(c) > 0 ? "Person quert" : closed != null ? "Person wartet (Vorrang)" : "frei";
            list.add(new SimulationSnapshot.CrossingView(c.id(), c.name(), c.type(), state, closed == null,
                    c.type() == CrossingType.ZEBRA || signals.get(c.id()).pedestriansMayEnter(), waitingAt(c), onCrossing(c), c.center()));
        }
        return List.copyOf(list);
    }

    int present() {
        return pedestrians.size();
    }

    int waitingTotal() {
        int n = 0;
        for (Pedestrian p : pedestrians.values()) {
            if (p.state() == PedestrianState.WAITING_AT_CROSSING) {
                n++;
            }
        }
        return n;
    }

    /** Bisher erzeugte Personen (stabile IDs 1 … n). */
    int created() {
        return nextId - 1;
    }

    long crossingsCompleted() {
        return crossingsCompleted;
    }

    long blockedStarts() {
        return blockedStarts;
    }

    int pendingStarts() {
        return pending.size();
    }

    double lastCrossingDurationS() {
        return lastCrossingDurationS;
    }

    Map<Integer, Pedestrian> pedestrians() {
        return pedestrians;
    }

    CrossingSignal signal(String crossingId) {
        return signals.get(crossingId);
    }

    long randomDraws() {
        return random.drawCount();
    }
}
