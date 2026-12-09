package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.environment.Daylight;
import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.environment.WeatherController;
import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.EventCause;
import de.verkehrssimulation.events.EventManager;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.PathSegment;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.routing.DijkstraRoutePlanner;
import de.verkehrssimulation.routing.Destination;
import de.verkehrssimulation.routing.FixedRouteValidator;
import de.verkehrssimulation.routing.FreeFlowTravelTimeEstimator;
import de.verkehrssimulation.routing.LiveTravelTimeEstimator;
import de.verkehrssimulation.routing.RerouteEvaluator;
import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.TravelerProfile;
import de.verkehrssimulation.routing.Trip;
import de.verkehrssimulation.statistics.MeasurementLog;
import de.verkehrssimulation.statistics.TimeSeries;
import de.verkehrssimulation.statistics.TripStatistics;
import de.verkehrssimulation.traffic.CongestionDetector;
import de.verkehrssimulation.traffic.IntersectionReservations;
import de.verkehrssimulation.traffic.LaneChangeArbiter;
import de.verkehrssimulation.traffic.PriorityTrafficRules;
import de.verkehrssimulation.traffic.SignalColor;
import de.verkehrssimulation.traffic.SignalController;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.traffic.SignalPlans;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.traffic.SignalTiming;
import de.verkehrssimulation.traffic.sensor.MeasurementSet;
import de.verkehrssimulation.traffic.sensor.Sensor;
import de.verkehrssimulation.traffic.sensor.SensorNetwork;
import de.verkehrssimulation.traffic.sensor.VehicleObservation;
import de.verkehrssimulation.traffic.TrafficRules;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.EmergencyStatus;
import de.verkehrssimulation.vehicle.IntelligentDriverModel;
import de.verkehrssimulation.vehicle.MotionModel;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Der Simulationskern. Er besitzt den gesamten veränderlichen Zustand eines Laufs und schreibt ihn
 * ausschließlich in {@link #step()} fort – also auf genau einem Ausführungspfad. Eingaben anderer
 * Threads kommen als {@link SimulationCommand} über {@link #submit} und werden an der nächsten
 * Tickgrenze angewendet. Ansicht und Messung lesen unveränderliche {@link SimulationSnapshot}s.
 *
 * <p>Ablauf eines Ticks [t, t + 1) nach Abschnitt 4.2:</p>
 * <ol>
 *   <li>fällige Befehle bei t anwenden (Zieltick, Sequenznummer); bei Tageswechsel neuen Tag planen,</li>
 *   <li>wartende Fahrzeuge vor vollen Parkplätzen erneut prüfen (bei Freigabe, sonst alle 15 s),</li>
 *   <li>fällige Abfahrten in Reihenfolge (Anforderungszeit, ID) vorbereiten und einfädeln,</li>
 *   <li>Sensoren messen, Ampelanlagen einmal je Sekunde auswerten (fest/adaptiv, Ersatzprogramm, Ausfall),</li>
 *   <li>für jeden Subschritt: Belegung aus dem Vorzustand bestimmen → Spurwechsel entscheiden →
 *       Einfahrten freigeben → Absichten aller Fahrzeuge berechnen → Bewegungen übernehmen →
 *       Ankünfte/Einparken, Freigaben, Prüfung, Langsamfahrzeiten fortschreiben,</li>
 *   <li>Uhr auf t + 1 setzen, Stauzustand je Straße auswerten und bei neuem Stau die betroffenen
 *       Routen einmal mit dem geänderten Kostenstand prüfen,</li>
 *   <li>einen konsistenten Snapshot veröffentlichen.</li>
 * </ol>
 */
public final class Simulation {

    public static final int LOG_CAPACITY = 500;
    public static final int SNAPSHOT_LOG_ENTRIES = 80;
    /** Ankunft, sobald die Front höchstens so weit vor dem Straßenende steht (m) … */
    public static final double ARRIVAL_DISTANCE_M = 1.5;
    /** … und das Fahrzeug höchstens so schnell ist (m/s). */
    public static final double ARRIVAL_SPEED_MPS = 2.0;
    /** Geschwindigkeit, unter der ein Fahrzeug als wartend gilt (m/s, Abschnitt 9.3). */
    public static final double WAITING_SPEED_MPS = 0.5;
    /** Suchradius für Ersatzparkplätze, Luftlinie zum Zielzugang (m). */
    public static final double PARKING_SEARCH_RADIUS_M = 300.0;
    /** Prüfintervall für Fahrzeuge, die vor einem vollen Parkplatz warten (s). */
    public static final long PARKING_RETRY_INTERVAL_S = 15;
    /** Höchste Flottengröße für Sandbox-Hinzufügen (Grenze normaler Szenarien). */
    public static final int MAX_FLEET = FleetConfig.MAX_NORMAL_FLEET;
    /** Schutz gegen Endlosschleifen bei sehr kurzen Stücken innerhalb eines Subschritts. */
    static final int MAX_TRANSITIONS_PER_SUBSTEP = 32;

    private record ScheduledCommand(long targetTick, long sequence, SimulationCommand command) {
    }

    private RoadNetwork network;
    private final SimulationConfig config;
    private final DayProfile dayProfile;
    private final SimulationClock clock;
    private final TreeMap<Integer, Vehicle> vehicles = new TreeMap<>();
    private int nextVehicleId = 1;

    private final LiveTravelTimeEstimator estimator;
    private final DijkstraRoutePlanner planner;
    private final FixedRouteValidator fixedRouteValidator;
    private Map<String, SignalController> signals;
    private Map<String, SignalPlant> plants;
    private SensorNetwork sensors;
    private final Map<String, List<String>> movementsByNode = new HashMap<>();
    private SignalMode citySignalMode;
    private final Map<String, SignalMode> signalOverrides = new TreeMap<>();
    private long sensorFailureCount;
    private long signalFailureCount;
    /** Nebel ab S10 (Wetter); bis dahin klare Sicht für die Sensorreichweiten. */
    private boolean fog;
    private final EventManager events = new EventManager();
    private final IncidentEngine incidents;
    private final EmergencyService emergency;
    private final TransitService transit;
    private final WalkingService walking;
    private PriorityTrafficRules rules;
    private PathNavigator navigator;
    private final DrivingController driver;
    private final LaneChangeController laneChanger;
    private final IntersectionReservations reservations = new IntersectionReservations();
    private final Map<Integer, TrafficRules.EntryDecision> lastDenials = new HashMap<>();
    private Map<Integer, String> laneChangeNotes = Map.of();
    private long laneChangeCount;

    private final CongestionDetector congestion = new CongestionDetector();
    /** Stau-ID → Fahrzeug → Warteschlange auf der Staustraße bei der letzten Routenprüfung. */
    private final Map<String, Map<Integer, Integer>> evaluatedJams = new HashMap<>();
    private final List<RerouteRecord> rerouteRecords = new ArrayList<>();
    private final Map<Integer, RerouteRecord> lastReroute = new HashMap<>();
    private long rerouteCount;
    private Map<String, Integer> queueCache;
    private long queueCacheStamp = -1;

    private final TripSchedule schedule = new TripSchedule();
    private final ParkingManager parking;
    private final RandomStream fleetStream;
    private final RandomStream tripStream;
    private TripGenerator tripGenerator;
    private int lastPlannedDay;

    private final TripStatistics tripStatistics = new TripStatistics();
    private final ArrayDeque<LogEntry> log = new ArrayDeque<>();
    private long logSequence;
    private final Set<String> delayedDepartures = new HashSet<>();
    private long overlapCount;

    private final ConcurrentLinkedQueue<ScheduledCommand> incoming = new ConcurrentLinkedQueue<>();
    private final PriorityQueue<ScheduledCommand> scheduled = new PriorityQueue<>(
            Comparator.comparingLong(ScheduledCommand::targetTick).thenComparingLong(ScheduledCommand::sequence));
    private final AtomicLong commandSequence = new AtomicLong();

    private long subStepCounter;
    private final Map<Integer, List<VehicleSnapshot.BodyPose>> poseBuffer = new HashMap<>();
    /** Eingabejournal (S14): angewendete Befehle und Kartenänderungen in ihrer Reihenfolge. */
    private final List<Journal.Entry> journal = new ArrayList<>();
    /** Szenario samt wirksamer Konfiguration, aus dem dieser Lauf entstand (Voraussetzung zum Speichern). */
    private Scenario origin;
    private final RandomStream weatherStream;
    private final RandomStream eventStream;
    private final RandomStream walkingStream;
    private final TimeSeries timeSeries = new TimeSeries();
    /** Ereignisbasierte Messwerte (S15): Kreuzungsdurchfahrten, Straßeneinfahrten, Grün- und Ruhezeiten. */
    private final MeasurementLog measurements = new MeasurementLog();
    /** Straße, auf der die Front zuletzt gezählt wurde (Einfahrten), und Wartezeitstand bei dieser Einfahrt. */
    private final Map<Integer, String> countedRoad = new HashMap<>();
    private final Map<Integer, Double> waitAtRoadEntry = new HashMap<>();
    private record PendingPassage(String movementId, String intersectionId, long entryTick, String approachRoadId,
                                  double approachWaitS) {
    }
    private final Map<Integer, PendingPassage> pendingPassages = new HashMap<>();
    private final Map<String, MeasurementLog.StageInterval> openStages = new TreeMap<>();
    private final Map<String, Integer> stageEntries = new HashMap<>();
    private Map<String, Set<String>> mainAxisApproaches = new HashMap<>();
    private int mainAxisRevision = -1;
    private double secondDistanceM;
    private double secondActiveS;
    // Modellierte Regelverstöße (S16): je Fahrzeug die laufende Tempobeobachtung auf der aktuellen Straße und eine offene
    // Rotlicht-Absicht.
    private final Map<Integer, SpeedTrack> speedTracks = new TreeMap<>();
    private final Map<Integer, RedIntent> redIntents = new TreeMap<>();
    private long speedingViolations;
    private long redLightViolations;
    private long redLightIntentions;

    /** Tempo auf einer Straße: Limit, Höchstwert und erster Zeitpunkt über dem Limit (−1 = nie). */
    private record SpeedTrack(String roadId, double limitMps, double maxMps, long firstOverTick) {
    }

    /** Offene Absicht eines Fahrzeugs mit Profil „missachtet Rot“, an einer roten Ampel einzufahren. */
    private record RedIntent(String movementId, long tick, String color) {
    }

    /** Toleranz, ab der eine Geschwindigkeit über dem Straßenlimit als Verstoß gilt (1 km/h). */
    static final double SPEEDING_TOLERANCE_MPS = 1.0 / 3.6;
    private volatile SimulationSnapshot latest;

    public Simulation(RoadNetwork network, SimulationConfig config) {
        this(network, config, DayProfile.REFERENCE);
    }

    public Simulation(RoadNetwork network, SimulationConfig config, DayProfile dayProfile) {
        this(network, config, dayProfile, WeatherSetup.clear());
    }

    /**
     * @param weatherSetup Wettermodus des Szenarios (manuell, Zufallswechsel oder Wetterplan); beide
     *                     Läufe eines Vergleichs verwenden denselben Plan bzw. dieselbe Folge
     */
    public Simulation(RoadNetwork network, SimulationConfig config, DayProfile dayProfile, WeatherSetup weatherSetup) {
        this.network = network;
        this.config = config;
        this.dayProfile = dayProfile;
        this.clock = new SimulationClock(config.startSecondOfDay(), config.subStepsPerSecond());
        this.citySignalMode = config.signalMode();
        this.signalOverrides.putAll(config.signalOverrides());
        this.plants = SignalPlans.plants(network, SignalTiming.DEFAULT, config.signalMode(), config.signalOverrides());
        this.signals = Collections.unmodifiableMap(new TreeMap<String, SignalController>(plants));
        this.sensors = SensorNetwork.standard(network, plants.keySet());
        for (Movement m : network.movements().values()) {
            movementsByNode.computeIfAbsent(m.intersectionId(), k -> new ArrayList<>()).add(m.id());
        }
        this.estimator = new LiveTravelTimeEstimator(new LiveState());
        this.planner = new DijkstraRoutePlanner(estimator, events);
        this.fixedRouteValidator = new FixedRouteValidator(estimator);
        this.rules = new PriorityTrafficRules(network, signals);
        this.navigator = new PathNavigator(network);
        IntelligentDriverModel idm = new IntelligentDriverModel();
        this.driver = new DrivingController(navigator, idm, config);
        this.laneChanger = new LaneChangeController(network, navigator, driver, idm, config);
        this.parking = new ParkingManager(network, config.parkingProfile());
        this.fleetStream = RandomStream.create(config.seed(), RandomStream.Stream.FLEET);
        this.tripStream = RandomStream.create(config.seed(), RandomStream.Stream.TRIPS);
        this.lastPlannedDay = clock.day();
        this.weatherStream = RandomStream.create(config.seed(), RandomStream.Stream.WEATHER);
        this.eventStream = RandomStream.create(config.seed(), RandomStream.Stream.EVENTS);
        this.walkingStream = RandomStream.create(config.seed(), RandomStream.Stream.PEDESTRIANS);
        WeatherController weatherController = new WeatherController(weatherSetup, weatherStream);
        this.incidents = new IncidentEngine(this, events, weatherController, eventStream);
        this.emergency = new EmergencyService(this, events);
        this.transit = new TransitService(this);
        this.walking = new WalkingService(this, walkingStream);
        driver.setStopPoints(StopPoints.both(transit, walking));
        driver.setWeather(weatherSetup.initial());
        log(LogEntry.Category.SYSTEM, "Lauf vorbereitet: Karte " + network.id() + " (Revision " + network.revision()
                + "), Startwert " + config.seed() + ", " + config.subStepsPerSecond() + " Subschritte/s, Parken: "
                + config.parkingProfile().label() + ", Tagesprofil: " + dayProfile.label()
                + ", Stauumleitung ab " + config.rerouteThresholdS() + " s Ersparnis, Ampeln " + config.signalMode().label()
                + (config.signalOverrides().isEmpty() ? "" : " " + config.signalOverrides())
                + ", Wetter " + weatherSetup.initial().label() + " (" + weatherSetup.mode().label() + ")"
                + ", Zufallsunfälle " + (config.randomAccidents() ? "an" : "aus") + ", bei Sperrung " + config.closureStrategy().label());
        publish();
    }

    // ===== Aufbau: Flotte und Fahrtenplan =====================================================

    /**
     * Stellt ein Fahrzeug mit der nächsten stabilen ID an einem Ort bzw. Knoten ab. Im begrenzten
     * Parkprofil wird dort ein Stellplatz belegt; ist keiner frei, wird das Hinzufügen abgewiesen.
     */
    public Vehicle addVehicle(VehicleType type, DrivingProfile profile, String placeId, String intersectionId) {
        String access = intersectionId;
        if (placeId != null) {
            access = network.place(placeId).accessIntersectionId();
        }
        if (access == null || !network.hasIntersection(access)) {
            throw new IllegalArgumentException("Startknoten '" + access + "' existiert nicht.");
        }
        int id = nextVehicleId;
        if (placeId != null && ParkingManager.appliesTo(type) && parking.isLimited(placeId) && parking.free(placeId) <= 0) {
            throw new IllegalArgumentException("Kein freier Stellplatz an " + network.place(placeId).name() + ".");
        }
        nextVehicleId++;
        Vehicle vehicle = new Vehicle(id, type, profile, placeId, access);
        vehicle.setReadyAt(clock.tick());
        if (placeId != null && ParkingManager.appliesTo(type)) {
            parking.occupy(placeId, id);
        }
        vehicles.put(id, vehicle);
        return vehicle;
    }

    /** Fußverkehr des Laufs (Grundmenge und zusätzliche Starts); einmal vor dem ersten Tick (S12). */
    public void configureWalking(de.verkehrssimulation.walking.WalkingSetup setup) {
        walking.configure(setup, clock.tick());
    }

    /** Sandbox: Person an einem Gehweg-Endpunkt platzieren; Start sobald der Platz frei ist. */
    public void placePedestrian(String nodeId) {
        walking.place(nodeId, clock.tick());
        log(LogEntry.Category.COMMAND, "Fußgänger an " + network.intersection(nodeId).name() + " angefordert");
    }

    /** Gehweg-Endpunkte für die Sandbox-Auswahl. */
    public List<String> pedestrianEndpoints() {
        return walking.endpoints();
    }

    /** Plant eine automatische Fahrt zu einem Ort; {@code earliestTick = -1} = nach dem Aufenthalt. */
    public TripSchedule.Entry planTrip(int vehicleId, String destinationPlaceId, long earliestTick, long stayS,
                                       String purpose, List<String> fixedRoadIds) {
        vehicle(vehicleId);
        network.place(destinationPlaceId);
        return schedule.addAutomatic(vehicleId, purpose, destinationPlaceId, earliestTick, stayS, fixedRoadIds);
    }

    /** Manuelle Zielzuweisung; steht getrennt im Plan und wird vor der nächsten automatischen Fahrt ausgeführt. */
    public TripSchedule.Entry assignManualDestination(int vehicleId, String destinationPlaceId) {
        Vehicle v = vehicle(vehicleId);
        Place place = network.place(destinationPlaceId);
        TripSchedule.Entry e = schedule.addManual(vehicleId, destinationPlaceId, clock.tick());
        log(LogEntry.Category.COMMAND, v.label() + ": manuelles Ziel " + place.name() + " (" + e.id() + ")");
        return e;
    }

    /**
     * Baut die Flotte nach {@link FleetConfig} auf (gleicher Erzeugungsweg wie die Sandbox) und plant
     * den ersten Tag. Die Flottengröße kommt aus der Vorgabe oder dem Flottenstrom (15–50).
     */
    public void populateFleet(FleetConfig fleet) {
        int total = fleet.randomSize() ? FleetComposer.drawFleetSize(fleetStream) : fleet.totalVehicles();
        fleet.validateNormal(total);
        Map<VehicleType, Integer> counts = FleetComposer.composition(total, fleet.emergencyCounts());
        List<FleetComposer.Member> members = FleetComposer.place(network, counts, fleetStream);
        for (FleetComposer.Member m : members) {
            Vehicle v = addVehicle(m.type(), DrivingProfile.REGULAR, m.startPlaceId(), null);
            v.setAnchors(m.homePlaceId(), m.workPlaceId());
        }
        StringBuilder mix = new StringBuilder();
        counts.forEach((t, n) -> {
            if (n > 0) {
                mix.append(n).append(' ').append(t.label()).append(", ");
            }
        });
        log(LogEntry.Category.SYSTEM, "Flotte " + total + " Fahrzeuge: " + mix.substring(0, Math.max(0, mix.length() - 2)));
        tripGenerator = new TripGenerator(network, dayProfile, tripStream, this::reachable);
        planDay(clock.day());
    }

    boolean reachable(VehicleType type, String fromPlace, String toPlace) {
        String from = network.place(fromPlace).accessIntersectionId();
        String to = network.place(toPlace).accessIntersectionId();
        RouteResult r = planner.plan(network, from, to, travelerProfile(type));
        return r.isFound() || r instanceof RouteResult.AlreadyAtDestination;
    }

    private void planDay(int day) {
        if (tripGenerator == null) {
            return;
        }
        List<TripGenerator.Anchor> anchors = new ArrayList<>();
        int truckIndex = 0;
        for (Vehicle v : vehicles.values()) {
            anchors.add(new TripGenerator.Anchor(v.id(), v.type(), v.homePlaceId(), v.workPlaceId(),
                    v.type() == VehicleType.TRUCK ? truckIndex++ : 0));
        }
        TripGenerator.DayPlan plan = tripGenerator.planDay(day, clock.tick(), config.startSecondOfDay(), anchors);
        for (TripGenerator.Leg leg : plan.legs()) {
            if (vehicles.containsKey(leg.vehicleId())) {
                schedule.addAutomatic(leg.vehicleId(), leg.purpose(), leg.destinationPlaceId(), leg.earliestTick(), leg.stayS(), List.of());
            }
        }
        plan.notes().forEach(n -> log(LogEntry.Category.ROUTING, n));
        log(LogEntry.Category.SYSTEM, "Tag " + day + " geplant: " + plan.legs().size() + " Fahrten (" + dayProfile.label() + ")");
        lastPlannedDay = day;
    }

    // ===== Kartenänderung (S13) ================================================================

    /**
     * Prüft eine Kartenänderung gegen den aktuellen Zustand, ohne etwas zu verändern (Vorschau für den
     * Bestätigungsdialog des Editors).
     */
    public MapChange.Impact previewMapChange(RoadNetwork candidate) {
        return MapChange.analyze(this, candidate);
    }

    /**
     * Übernimmt eine geprüfte Kartenänderung als Transaktion an der Tickgrenze (nur in Pause aufrufen; der
     * Steuerungsthread stellt das sicher). Enthält die Prüfung einen verhindernden Grund, bleibt alles
     * unverändert. Sonst: Fahrzeuge auf der entfallenden Geometrie werden entfernt (Fahrt abgebrochen), betroffene
     * Routen ersetzt, Positionen auf geänderte Längen übertragen, Ampeln/Messstellen, Regeln, Parken, Linien,
     * Fußverkehr, Einsätze und geplante Ereignisse auf die neue Revision umgestellt.
     */
    public MapChange.Impact applyMapChange(RoadNetwork candidate) {
        MapChange.Impact impact = MapChange.analyze(this, candidate);
        long t = clock.tick();
        journal.add(new Journal.MapChangeRequested(t, candidate, !impact.blocked()));
        if (impact.blocked()) {
            log(LogEntry.Category.WARNING, "Kartenänderung abgewiesen (Revision " + network.revision() + " bleibt): "
                    + String.join("; ", impact.blocking()));
            return impact;
        }
        for (int id : impact.removedVehicleIds()) {
            Vehicle v = vehicles.get(id);
            if (v != null) {
                removeForMapChange(v, t);
            }
        }
        RoadNetwork old = network;
        network = candidate;
        movementsByNode.clear();
        for (Movement m : network.movements().values()) {
            movementsByNode.computeIfAbsent(m.intersectionId(), k -> new ArrayList<>()).add(m.id());
        }
        Map<String, SignalPlant> fresh = SignalPlans.plants(network, SignalTiming.DEFAULT, citySignalMode, signalOverrides);
        for (Map.Entry<String, SignalPlant> e : fresh.entrySet()) {
            SignalPlant before = plants.get(e.getKey());
            if (before != null && before.phases().equals(e.getValue().phases())) {
                e.setValue(before); // unveränderter Knoten behält Zustand, Modus und Ausfall
            }
        }
        SensorNetwork oldSensors = sensors;
        plants = fresh;
        signals = Collections.unmodifiableMap(new TreeMap<String, SignalController>(plants));
        sensors = SensorNetwork.standard(network, plants.keySet());
        for (Sensor sensor : oldSensors.all()) {
            if (oldSensors.isFailed(sensor.id()) && sensors.sensor(sensor.id()) != null) {
                sensors.setFailed(sensor.id(), true);
            }
        }
        rules = new PriorityTrafficRules(network, signals);
        navigator = new PathNavigator(network);
        driver.setNavigator(navigator);
        laneChanger.rebind(network, navigator);
        parking.rebind(network);
        if (tripGenerator != null) {
            tripGenerator = new TripGenerator(network, dayProfile, tripStream, this::reachable);
        }
        for (TrafficEvent e : events.active()) {
            if (e.restrictions().stream().anyMatch(r -> !network.hasLane(r.laneId()))) {
                events.end(e, t, "Straße entfernt (Kartenänderung)");
                log(LogEntry.Category.EVENT, e.id() + " endet: Straße entfernt (Kartenänderung)");
            }
        }
        incidents.rebind(network, impact.removedVehicleIds());
        emergency.rebind(network);
        transit.rebind(network, t);
        walking.rebind(network);
        for (String movementId : new ArrayList<>(reservations.copy().keySet())) {
            if (!network.movements().containsKey(movementId)) {
                for (int holder : reservations.holders(movementId)) {
                    reservations.release(holder, movementId);
                }
            }
        }
        lastDenials.clear();
        laneChangeNotes = Map.of();
        queueCache = null;
        for (Vehicle v : vehicles.values()) {
            if (v.segmentId() == null) {
                continue;
            }
            double front = OccupancyIndex.mapPosition(v.frontPositionM(), old.segment(v.segmentId()).lengthM(),
                    network.segment(v.segmentId()).lengthM());
            List<String> newRoute = impact.newRoutes().get(v.id());
            v.adjustAfterMapChange(front, newRoute == null ? null : new Route(newRoute, 0.0, false), 0);
            if (newRoute != null) {
                log(LogEntry.Category.ROUTING, v.label() + ": neue Route nach Kartenänderung – " + String.join(" → ", newRoute));
            }
        }
        for (TripSchedule.Entry e : schedule.rejectForPlaces(impact.removedPlaces(), t, "Ziel entfernt (Kartenänderung)")) {
            log(LogEntry.Category.ROUTING, "Fahrt " + e.id() + " (V" + e.vehicleId() + ") verworfen: Ziel " + e.destinationPlaceId() + " entfernt");
        }
        poseBuffer.clear();
        for (Vehicle v : onRoad()) {
            poseBuffer.computeIfAbsent(v.id(), k -> new ArrayList<>()).add(bodyPose(v));
        }
        log(LogEntry.Category.SYSTEM, "Kartenänderung übernommen: Revision " + old.revision() + " → " + network.revision()
                + "; " + String.join("; ", impact.structure()) + "; entfernte Fahrzeuge " + impact.removedVehicleIds().size()
                + ", neue Routen " + impact.newRoutes().size());
        publish();
        return impact;
    }

    /** Entfernt ein Fahrzeug, das auf gelöschter Geometrie steht; die Fahrt zählt als abgebrochen (keine Ankunft). */
    private void removeForMapChange(Vehicle v, long t) {
        reservations.releaseAll(v.id());
        lastDenials.remove(v.id());
        parking.releaseAll(v.id());
        for (TripSchedule.Entry e : schedule.cancelAll(v.id(), t, "Straße entfernt (Kartenänderung)")) {
            if (e.status() == TripSchedule.Status.CANCELLED) {
                tripStatistics.recordCancelled(new TripStatistics.CancelRecord(e.id(), v.id(), e.departureTick(), t,
                        "Straße entfernt (Kartenänderung)"));
            }
        }
        for (int load : emergency.vehicleRemoved(v, t)) {
            Vehicle towed = vehicles.remove(load);
            if (towed != null) {
                log(LogEntry.Category.COMMAND, towed.label() + " (im Schlepp) mit dem Abschlepper entfernt");
            }
        }
        vehicles.remove(v.id());
        poseBuffer.remove(v.id());
        log(LogEntry.Category.COMMAND, v.label() + " (" + v.type().label() + ") mit der gelöschten Geometrie entfernt"
                + (v.state() == VehicleState.DRIVING ? " – laufende Fahrt abgebrochen, zählt nicht als Ankunft" : ""));
    }

    /** Noch nicht angewendete Befehle (Kartenänderung meldet, dass sie neu geprüft werden). */
    int pendingCommands() {
        return incoming.size() + scheduled.size();
    }

    /** Offene geplante Fahrten zu den genannten Zielen. */
    long plannedTripsTo(Set<String> placeIds) {
        long n = 0;
        for (Vehicle v : vehicles.values()) {
            for (TripSchedule.Entry e : schedule.pending(v.id())) {
                if (e.status() != TripSchedule.Status.ACTIVE && placeIds.contains(e.destinationPlaceId())) {
                    n++;
                }
            }
        }
        return n;
    }

    IncidentEngine incidents() {
        return incidents;
    }

    /** Entfernt ein Fahrzeug bestätigt aus der Flotte; eine laufende Fahrt zählt als abgebrochen. */
    public void removeVehicle(int vehicleId) {
        Vehicle v = vehicle(vehicleId);
        if (v.emergencyStatus() != null && v.emergencyStatus() != EmergencyStatus.FREE) {
            throw new IllegalArgumentException(v.label() + " ist im Einsatz (" + v.emergencyStatus().label()
                    + ") und kann erst nach der Rückkehr entfernt werden.");
        }
        if (v.state() == VehicleState.TOWED || v.state() == VehicleState.OUT_OF_SERVICE) {
            throw new IllegalArgumentException(v.label() + " ist an einer Unfall- bzw. Pannenstelle gebunden ("
                    + v.state().label() + ").");
        }
        reservations.releaseAll(v.id());
        lastDenials.remove(v.id());
        parking.releaseAll(v.id());
        for (TripSchedule.Entry e : schedule.cancelAll(v.id(), clock.tick(), "Fahrzeug entfernt")) {
            if (e.status() == TripSchedule.Status.CANCELLED) {
                tripStatistics.recordCancelled(new TripStatistics.CancelRecord(e.id(), v.id(), e.departureTick(), clock.tick(),
                        "Fahrzeug entfernt"));
            }
        }
        vehicles.remove(vehicleId);
        poseBuffer.remove(vehicleId);
        log(LogEntry.Category.COMMAND, v.label() + " (" + v.type().label() + ") aus der Flotte entfernt"
                + (v.state() == VehicleState.DRIVING ? " – laufende Fahrt abgebrochen" : ""));
    }

    public RouteResult planRoute(VehicleType type, Trip trip) {
        TravelerProfile profile = travelerProfile(type);
        String destination = trip.destination().accessIntersectionId();
        if (trip.hasFixedRoute()) {
            return fixedRouteValidator.validate(network, trip.originIntersectionId(), destination, trip.fixedRoadIds(), profile);
        }
        return planner.plan(network, trip.originIntersectionId(), destination, profile);
    }

    public TravelerProfile travelerProfile(VehicleType type) {
        return new TravelerProfile(type.accessClass(), type.maxSpeedMps(), config.respectRoadLimits());
    }

    // ===== Befehle ==========================================================================

    /** Thread-sicher: Befehl wird zu Beginn des nächsten Ticks angewendet. */
    public void submit(SimulationCommand command) {
        incoming.add(new ScheduledCommand(Long.MIN_VALUE, commandSequence.getAndIncrement(), command));
    }

    /** Thread-sicher: Befehl wird zu Beginn des Ticks {@code targetTick} angewendet. */
    public void schedule(long targetTick, SimulationCommand command) {
        incoming.add(new ScheduledCommand(targetTick, commandSequence.getAndIncrement(), command));
    }

    private void applyDueCommands(long tick) {
        ScheduledCommand c;
        while ((c = incoming.poll()) != null) {
            long target = c.targetTick() == Long.MIN_VALUE ? tick : Math.max(tick, c.targetTick());
            scheduled.add(new ScheduledCommand(target, c.sequence(), c.command()));
        }
        while (!scheduled.isEmpty() && scheduled.peek().targetTick() <= tick) {
            ScheduledCommand due = scheduled.poll();
            journal.add(new Journal.CommandApplied(tick, due.sequence(), due.command()));
            try {
                due.command().apply(this);
                log(LogEntry.Category.COMMAND, "Befehl #" + due.sequence() + ": " + due.command().description());
            } catch (RuntimeException ex) {
                log(LogEntry.Category.WARNING, "Befehl #" + due.sequence() + " (" + due.command().description()
                        + ") abgewiesen: " + ex.getMessage());
            }
        }
    }

    // ===== Tick =============================================================================

    /** Simuliert genau eine vollständige Sekunde [t, t + 1). */
    public void step() {
        long t = clock.tick();
        applyDueCommands(t);
        if (dayProfile.clockBased() && clock.day() > lastPlannedDay) {
            planDay(clock.day());
        }
        incidents.beginTick(t);
        emergency.beginTick(t);
        transit.beginTick(t);
        walking.beginTick(t);
        updateSignals(t);
        retryWaitingForParking(t);
        startDueDepartures(t);
        poseBuffer.clear();
        for (Vehicle v : onRoad()) {
            poseBuffer.computeIfAbsent(v.id(), k -> new ArrayList<>()).add(bodyPose(v));
        }
        double dt = config.subStepSeconds();
        for (int k = 0; k < config.subStepsPerSecond(); k++) {
            runSubStep(t, dt);
        }
        clock.advance();
        updateCongestion(clock.tick());
        publish();
        recordTimeSeries(latest);
    }

    /** Werte der gerade vollendeten Sekunde [t − 1, t) mit Zeitstempel t (Abschnitt 9). */
    private void recordTimeSeries(SimulationSnapshot s) {
        int waiting = 0;
        for (VehicleSnapshot v : s.vehicles()) {
            if (v.state() == VehicleState.DRIVING && v.speedMps() < WAITING_SPEED_MPS) {
                waiting++;
            }
        }
        double jamLength = 0.0;
        for (SimulationSnapshot.JamView j : s.jams()) {
            jamLength += j.lengthM();
        }
        timeSeries.record(s.tick(), s.stats().driving(), s.stats().averageSpeedKmh(), waiting, s.stats().activeJams(), jamLength,
                s.stats().completedTrips(), s.stats().pedestrians(), secondDistanceM, secondActiveS);
        recordQueues(s);
        secondDistanceM = 0.0;
        secondActiveS = 0.0;
    }

    /** Höchster Abstand von der Haltelinie zur Front des ersten Fahrzeugs, damit eine Reihe als Rückstau zählt. */
    static final double QUEUE_HEAD_MAX_M = 15.0;
    /** Größte Lücke zwischen Heck und folgender Front innerhalb einer Reihe stehender Fahrzeuge. */
    static final double QUEUE_GAP_MAX_M = 8.0;

    /**
     * Misst am Ende der Sekunde den Rückstau je Zufahrt eines Knotens (S15): je Spur die lückenlose Reihe stehender
     * Fahrzeuge ab der Haltelinie; gespeichert wird die längste Spur der Straße, sofern es eine Reihe gibt.
     */
    private void recordQueues(SimulationSnapshot s) {
        Map<String, List<VehicleSnapshot>> byLane = new TreeMap<>();
        for (VehicleSnapshot v : s.vehicles()) {
            if (v.state() == VehicleState.DRIVING && v.roadId() != null && v.laneIndex() >= 0 && network.hasRoad(v.roadId())
                    && network.hasIntersection(network.road(v.roadId()).toId())) {
                byLane.computeIfAbsent(v.roadId() + "#" + v.laneIndex(), k -> new ArrayList<>()).add(v);
            }
        }
        Map<String, double[]> byRoad = new TreeMap<>();
        for (Map.Entry<String, List<VehicleSnapshot>> e : byLane.entrySet()) {
            List<VehicleSnapshot> lane = e.getValue();
            lane.sort(java.util.Comparator.comparingDouble(VehicleSnapshot::frontPositionM).reversed()
                    .thenComparingInt(VehicleSnapshot::id));
            String roadId = e.getKey().substring(0, e.getKey().lastIndexOf('#'));
            double roadLength = network.road(roadId).lengthM();
            double boundary = roadLength - QUEUE_HEAD_MAX_M;
            double rear = Double.NaN;
            int count = 0;
            for (VehicleSnapshot v : lane) {
                if (v.speedMps() >= WAITING_SPEED_MPS || v.frontPositionM() < boundary) {
                    break;
                }
                rear = v.frontPositionM() - v.type().lengthM();
                boundary = rear - QUEUE_GAP_MAX_M;
                count++;
            }
            if (count > 0) {
                double length = Math.max(0.0, roadLength - rear);
                double[] best = byRoad.get(roadId);
                if (best == null || length > best[0]) {
                    byRoad.put(roadId, new double[] {length, count});
                }
            }
        }
        for (Map.Entry<String, double[]> e : byRoad.entrySet()) {
            measurements.addQueueSample(new MeasurementLog.QueueSample(s.tick(), e.getKey(), e.getValue()[0], (int) e.getValue()[1]));
        }
    }

    /** Simuliert {@code seconds} vollständige Sekunden ohne Darstellung. */
    public void run(long seconds) {
        for (long i = 0; i < seconds; i++) {
            step();
        }
    }

    private void runSubStep(long tick, double dt) {
        List<Vehicle> moving = driving();
        List<Vehicle> present = onRoad();
        OccupancyIndex before = occupancy(present);
        if (startLaneChanges(moving, before)) {
            // Begonnene Wechsel belegen ab sofort beide Spuren; alle folgenden Entscheidungen sehen das.
            before = occupancy(present);
        }
        grantEntries(moving, before);
        Map<Integer, DrivingController.Intent> intents = new TreeMap<>();
        for (Vehicle v : moving) {
            intents.put(v.id(), driver.decide(v, before, reservations, lastDenials, laneChangeNotes, dt));
        }
        Map<Integer, String> previousSegment = new HashMap<>();
        Map<Integer, Double> previousFront = new HashMap<>();
        Map<Integer, Double> previousSpeed = new HashMap<>();
        for (Vehicle v : moving) {
            previousSegment.put(v.id(), v.segmentId());
            previousFront.put(v.id(), v.frontPositionM());
            previousSpeed.put(v.id(), v.speedMps());
        }
        for (Vehicle v : moving) {
            apply(v, intents.get(v.id()), dt, tick);
        }
        for (Vehicle v : moving) {
            if (v.state() == VehicleState.DRIVING && v.waitReason() != WaitReason.TRANSIT_STOP) {
                secondActiveS += dt;
            }
        }
        countRoadEntries(tick);
        detectSpeeding(tick);
        for (Vehicle v : moving) {
            if (v.state() == VehicleState.DRIVING && v.stopRequested() && v.speedMps() == 0.0) {
                incidents.vehicleStopped(v, tick);
            }
        }
        emergency.afterSubStep(tick, dt);
        transit.afterSubStep(tick);
        observeLoops(moving, previousSegment, previousFront);
        subStepCounter++;
        List<Vehicle> after = onRoad();
        releaseClearedReservations(after, tick);
        OccupancyIndex afterIndex = occupancy(after);
        emergency.stepLateral(driving(), afterIndex, dt);
        walking.afterSubStep(tick, (int) ((subStepCounter - 1) % config.subStepsPerSecond()), dt, afterIndex);
        detectOverlaps(afterIndex, previousSpeed, tick);
        congestion.accumulate(observations(driving()), dt);
        for (Vehicle v : after) {
            poseBuffer.computeIfAbsent(v.id(), k -> new ArrayList<>()).add(bodyPose(v));
        }
    }

    // ===== Spurwechsel =======================================================================

    /** Entscheidet Spurwechsel aus dem gemeinsamen Vorzustand; liefert {@code true}, wenn einer begann. */
    private boolean startLaneChanges(List<Vehicle> moving, OccupancyIndex before) {
        LaneChangeController.Outcome outcome = laneChanger.decide(moving, before, reservations, subStepCounter);
        laneChangeNotes = outcome.notes();
        for (LaneChangeArbiter.Decision d : outcome.conflicts()) {
            log(LogEntry.Category.TRAFFIC, "Spurwechselkonflikt: V" + d.request().vehicleId() + " wartet – " + d.detail());
        }
        for (LaneChangeController.Proposal p : outcome.started()) {
            p.vehicle().beginLaneChange(p.target().id(), p.frontM(), LaneChangeController.DURATION_S, p.mandatory(), p.purpose());
            laneChangeCount++;
            log(LogEntry.Category.TRAFFIC, p.vehicle().label() + " wechselt von " + p.source().id() + " auf "
                    + p.target().id() + " (" + p.purpose() + ")");
        }
        return !outcome.started().isEmpty();
    }

    private List<Vehicle> driving() {
        List<Vehicle> list = new ArrayList<>();
        for (Vehicle v : vehicles.values()) {
            if (v.state() == VehicleState.DRIVING) {
                list.add(v);
            }
        }
        return list;
    }

    /** Fahrende und außer Betrieb stehende Fahrzeuge: alle, die Fahrfläche belegen. */
    private List<Vehicle> onRoad() {
        List<Vehicle> list = new ArrayList<>();
        for (Vehicle v : vehicles.values()) {
            if (v.state().isOnRoad()) {
                list.add(v);
            }
        }
        return list;
    }

    /** Belegung samt Sperrflächen und Auflagen der aktiven Ereignisse. */
    private OccupancyIndex occupancy(Collection<Vehicle> present) {
        return OccupancyIndex.build(present, network, events);
    }

    /** Aktuelle Belegung aller Fahrzeuge auf der Fahrbahn (Tickgrenze). */
    OccupancyIndex currentOccupancy() {
        return occupancy(onRoad());
    }

    // ===== Abfahrt ==========================================================================

    /**
     * Frühester Abfahrtstick: automatische Fahrten nicht vor Planzeit und Ende des Mindestaufenthalts;
     * eine manuelle Zielzuweisung beendet einen laufenden Aufenthalt (Sandbox-Eingriff).
     */
    private long dueTick(Vehicle v, TripSchedule.Entry e) {
        long planned = Math.max(0, e.earliestDepartureTick());
        return e.manual() ? planned : Math.max(planned, v.readyAtTick());
    }

    private void startDueDepartures(long tick) {
        List<Vehicle> due = new ArrayList<>();
        for (Vehicle v : vehicles.values()) {
            TripSchedule.Entry e = schedule.next(v.id());
            if (v.state() == VehicleState.PARKED && e != null && dueTick(v, e) <= tick) {
                e.markRequested(dueTick(v, e));
                due.add(v);
            }
        }
        due.sort(Comparator.comparingLong((Vehicle v) -> schedule.next(v.id()).requestTick()).thenComparingInt(Vehicle::id));
        for (Vehicle v : due) {
            TripSchedule.Entry e = schedule.next(v.id());
            if (e.status() == TripSchedule.Status.PLANNED && !prepare(v, e, tick)) {
                continue;
            }
            tryDepart(v, e, tick);
        }
    }

    /** Bereitet eine fällige Fahrt vor: Route, Stellplatzreservierung bzw. Ersatzparkplatz. */
    private boolean prepare(Vehicle v, TripSchedule.Entry e, long tick) {
        Place target = network.place(e.destinationPlaceId());
        String origin = v.locationIntersectionId();
        if (origin.equals(target.accessIntersectionId())) {
            schedule.close(e, TripSchedule.Status.REJECTED, tick, "Start und Ziel fallen zusammen – keine Fahrt nötig");
            log(LogEntry.Category.ROUTING, v.label() + ": " + e.id() + " entfällt, " + target.name() + " ist bereits erreicht");
            v.setReadyAt(tick + e.stayAfterArrivalS());
            return false;
        }
        Trip trip = new Trip(e.id(), e.purpose(), origin, Destination.of(target), e.earliestDepartureTick() < 0 ? tick
                : e.earliestDepartureTick(), e.fixedRoadIds(), e.manual());
        RouteResult result = planRoute(v.type(), trip);
        if (!(result instanceof RouteResult.Found) && !e.manual() && e.fixedRoadIds().isEmpty()
                && reachableIgnoringClosures(v.type(), trip)) {
            // Nur wegen einer Sperrung nicht erreichbar: geparkt warten und nach 15 s bzw. Freigabe erneut prüfen.
            v.setReadyAt(tick + IncidentEngine.CLOSURE_RECHECK_S);
            v.setWait(WaitReason.ROAD_CLOSED, "Abfahrt verschoben: " + target.name() + " wegen Sperrung nicht erreichbar");
            if (delayedDepartures.add(e.id() + "#sperrung")) {
                log(LogEntry.Category.ROUTING, v.label() + ": Abfahrt " + e.id() + " verschoben – " + target.name()
                        + " wegen Sperrung nicht erreichbar; erneute Prüfung alle " + IncidentEngine.CLOSURE_RECHECK_S + " s");
            }
            return false;
        }
        if (!(result instanceof RouteResult.Found found)) {
            schedule.close(e, TripSchedule.Status.REJECTED, tick, result.message());
            tripStatistics.recordRejected();
            v.clearTrip();
            v.setWait(WaitReason.NONE, "Fahrt " + e.id() + " abgelehnt: " + result.message());
            log(LogEntry.Category.WARNING, v.label() + ": Fahrt " + e.id() + " nach " + target.name() + " abgelehnt – " + result.message());
            return false;
        }
        Route route = found.route();
        String parkingPlace = target.id();
        String note = "";
        if (ParkingManager.appliesTo(v.type()) && parking.isLimited(target.id())
                && !parking.tryReserve(target.id(), v.id(), e.id())) {
            Optional<Alternative> alt = findAlternative(v, target, origin, null);
            if (alt.isPresent()) {
                parking.tryReserve(alt.get().place().id(), v.id(), e.id());
                parkingPlace = alt.get().place().id();
                trip = new Trip(e.id(), e.purpose(), origin, Destination.of(alt.get().place()), trip.plannedDepartureSecond(),
                        List.of(), e.manual());
                route = alt.get().route();
                note = target.name() + " voll – Ersatzparkplatz " + alt.get().place().name();
                log(LogEntry.Category.ROUTING, v.label() + ": " + note);
            } else {
                parkingPlace = null;
                note = target.name() + " voll, kein Ersatz im Umkreis von " + (int) PARKING_SEARCH_RADIUS_M + " m – wartet vor dem Ziel";
                log(LogEntry.Category.ROUTING, v.label() + ": " + note);
            }
        }
        e.prepare(parkingPlace, note);
        v.assignTrip(trip, route);
        markJamStateKnown(v);
        log(LogEntry.Category.ROUTING, v.label() + ": " + (e.manual() ? "manuelle " : "") + "Fahrt " + e.id() + " ("
                + e.purpose() + ") nach " + trip.destination().name() + " – " + new RouteResult.Found(route).message());
        return true;
    }

    /** Startspur mit freiem Platz am Spuranfang. */
    private record StartLane(Lane lane, double free) {
    }

    /** Unter gleich geeigneten Startspuren die mit dem meisten freien Platz (bei Gleichstand die rechte). */
    private StartLane startLane(Route route, VehicleType type) {
        Road firstRoad = network.road(route.roadId(0));
        String secondRoad = route.size() > 1 ? route.roadId(1) : null;
        String thirdRoad = route.size() > 2 ? route.roadId(2) : null;
        OccupancyIndex occupancy = occupancy(onRoad());
        Lane lane = null;
        double free = Double.NEGATIVE_INFINITY;
        for (Lane candidate : navigator.startLaneCandidates(firstRoad, secondRoad, thirdRoad, type.accessClass())) {
            double space = occupancy.freeSpaceAtStart(candidate.id()) - pendingDemand(candidate.id());
            if (space > free + 1e-9) {
                lane = candidate;
                free = space;
            }
        }
        return new StartLane(lane, free);
    }

    private void tryDepart(Vehicle v, TripSchedule.Entry e, long tick) {
        Road firstRoad = network.road(v.route().roadId(0));
        StartLane start = startLane(v.route(), v.type());
        Lane lane = start.lane();
        double free = start.free();
        double needed = v.type().lengthM() + config.standstillGapM();
        if (free < needed) {
            v.setWait(WaitReason.ENTRY_BLOCKED, Units.format("Einfahrt %s belegt (frei %.1f m)", firstRoad.id(), Math.max(0, free)));
            if (delayedDepartures.add(e.id())) {
                log(LogEntry.Category.DEPARTURE, v.label() + " wartet: Einfahrt " + firstRoad.id() + " belegt");
            }
            return;
        }
        String from = v.currentPlaceId();
        if (from != null) {
            parking.release(from, v.id());
        }
        double front = Math.min(v.type().lengthM(), lane.lengthM());
        v.depart(lane.id(), front, tick);
        queueCache = null;
        v.setWait(WaitReason.NONE, "");
        e.start(tick);
        String fromName = from != null ? network.place(from).name() : v.trip().originIntersectionId();
        log(LogEntry.Category.DEPARTURE, v.label() + " (" + v.type().label() + ") fährt ab: " + fromName + " → "
                + v.trip().destination().name() + (v.route().fixed() ? " [feste Strecke]" : " [berechnet]")
                + (e.manual() ? " [manuell]" : "") + (v.route().note().isEmpty() ? "" : " – " + v.route().note()));
    }

    // ===== Parken ===========================================================================

    /** Ersatzparkplatz mit Route und geschätzter Restfahrzeit. */
    private record Alternative(Place place, Route route) {
    }

    /**
     * Sucht erreichbare Parkplätze mit freiem Platz im Umkreis von 300 m Luftlinie um den Zielzugang,
     * sortiert nach geschätzter legaler Restfahrzeit und dann nach Parkplatz-ID.
     *
     * @param fromIntersection Startknoten (bei Abfahrt) oder {@code null}
     * @param fromRoad         aktuelle Straße (beim Warten vor dem Ziel) oder {@code null}
     */
    private Optional<Alternative> findAlternative(Vehicle v, Place target, String fromIntersection, String fromRoad) {
        Vec2 targetAccess = network.intersection(target.accessIntersectionId()).position();
        List<Alternative> candidates = new ArrayList<>();
        for (Place p : network.places().values()) {
            if (p.kind() != PlaceKind.PARKING || p.id().equals(target.id()) || parking.free(p.id()) <= 0) {
                continue;
            }
            if (network.intersection(p.accessIntersectionId()).position().distanceTo(targetAccess) > PARKING_SEARCH_RADIUS_M) {
                continue;
            }
            RouteResult r = fromRoad != null
                    ? planner.planFromRoad(network, fromRoad, p.accessIntersectionId(), travelerProfile(v.type()))
                    : planner.plan(network, fromIntersection, p.accessIntersectionId(), travelerProfile(v.type()));
            if (r instanceof RouteResult.Found f) {
                candidates.add(new Alternative(p, f.route()));
            }
        }
        candidates.sort(Comparator.comparingDouble((Alternative a) -> a.route().estimatedSeconds())
                .thenComparing(a -> a.place().id()));
        return candidates.stream().findFirst();
    }

    /** Fahrzeuge vor vollen Parkplätzen: bei Freigabe eines Platzes, sonst alle 15 s (Anforderungszeit, ID). */
    private void retryWaitingForParking(long tick) {
        boolean released = parking.consumeReleaseFlag();
        List<Vehicle> waiting = new ArrayList<>();
        for (Vehicle v : vehicles.values()) {
            if (v.awaitingParkingPlaceId() != null) {
                long since = v.awaitingParkingSince();
                if (released || (tick - since) % PARKING_RETRY_INTERVAL_S == 0) {
                    waiting.add(v);
                }
            }
        }
        waiting.sort(Comparator.comparingLong(Vehicle::awaitingParkingSince).thenComparingInt(Vehicle::id));
        for (Vehicle v : waiting) {
            TripSchedule.Entry e = schedule.next(v.id());
            String placeId = v.awaitingParkingPlaceId();
            if (parking.tryReserve(placeId, v.id(), e.id())) {
                e.setParkingPlace(placeId, "Stellplatz frei geworden");
                v.awaitParking(null, -1);
                log(LogEntry.Category.ARRIVAL, v.label() + ": Stellplatz an " + network.place(placeId).name() + " frei geworden");
                continue;
            }
            Optional<Alternative> alt = findAlternative(v, network.place(placeId), null, v.currentRoadId());
            if (alt.isPresent()) {
                Place p = alt.get().place();
                parking.tryReserve(p.id(), v.id(), e.id());
                v.replaceRoute(new Trip(e.id(), e.purpose(), v.trip().originIntersectionId(), Destination.of(p),
                        v.trip().plannedDepartureSecond(), List.of(), e.manual()), alt.get().route());
                e.setParkingPlace(p.id(), network.place(placeId).name() + " voll – Ersatzparkplatz " + p.name());
                v.awaitParking(null, -1);
                log(LogEntry.Category.ROUTING, v.label() + ": fährt weiter zum Ersatzparkplatz " + p.name());
            }
        }
    }

    // ===== Einfahrt in Kreuzungen ==========================================================

    // ===== Signale ===========================================================================

    /**
     * Wertet alle Signalsteuerungen einmal für [t, t + 1) aus. Endet für eine Fahrbeziehung das Grün,
     * werden Freigaben von Fahrzeugen, die noch vor der Linie stehen und mit Betriebsbremsung samt
     * Reaktionsweg anhalten können, zurückgenommen; wer nicht mehr sicher anhalten kann, räumt die Fläche.
     */
    private void updateSignals(long tick) {
        if (plants.isEmpty()) {
            closeStagesWithoutPlant(tick);
            return;
        }
        Map<String, List<VehicleObservation>> observations = approachObservations();
        for (SignalPlant plant : plants.values()) {
            MeasurementSet set = sensors.measure(plant.intersectionId(), tick,
                    observations.getOrDefault(plant.intersectionId(), List.of()), plant.phases(), fog || driver.weather().fog());
            plant.observe(set, conflictAreaFree(plant.intersectionId()));
            plant.update(tick);
            for (SignalPlant.Event e : plant.drainEvents()) {
                if (e.kind() == SignalPlant.EventKind.SENSOR_FAILURE) {
                    sensorFailureCount++;
                } else if (e.kind() == SignalPlant.EventKind.SIGNAL_FAILURE) {
                    signalFailureCount++;
                }
                boolean failure = e.kind() == SignalPlant.EventKind.SENSOR_FAILURE || e.kind() == SignalPlant.EventKind.SIGNAL_FAILURE;
                log(failure ? LogEntry.Category.WARNING : LogEntry.Category.JUNCTION, e.text());
            }
        }
        trackSignalStages(tick);
        for (Map.Entry<String, SortedSet<Integer>> e : reservations.copy().entrySet()) {
            Movement m = network.movement(e.getKey());
            SignalColor color = rules.signalOf(m);
            if (color == SignalColor.GREEN || color == SignalColor.OFF) {
                continue;
            }
            for (int vehicleId : e.getValue()) {
                Vehicle v = vehicles.get(vehicleId);
                if (v == null || v.state() != VehicleState.DRIVING || !m.fromLane().id().equals(v.segmentId())) {
                    continue; // bereits auf der Kreuzung oder dahinter
                }
                if (v.profile().violation() == DrivingProfile.Violation.RED_LIGHT) {
                    continue; // Fehlverhalten „missachtet Rot“: behält die Freigabe (Konfliktprüfung hat sie erteilt)
                }
                double distance = m.fromLane().lengthM() - v.frontPositionM();
                double needed = MotionModel.stoppingDistance(v.speedMps(), config.reactionTimeS(), driver.serviceBrake(v));
                if (distance >= needed) {
                    reservations.release(v.id(), m.id());
                    v.setEntryRequestOrder(-1);
                }
            }
        }
    }

    /** Schleifenimpulse des Subschritts: Front überquert die vordere Feldkante (auch beim Durchfahren in einem Schritt). */
    private void observeLoops(List<Vehicle> moving, Map<Integer, String> previousSegment, Map<Integer, Double> previousFront) {
        if (plants.isEmpty()) {
            return;
        }
        for (Vehicle v : moving) {
            String before = previousSegment.get(v.id());
            boolean leftLane = v.state() != VehicleState.DRIVING || !before.equals(v.segmentId());
            if (network.segment(before) instanceof Lane) {
                sensors.observeSubStep(before, previousFront.get(v.id()), leftLane ? Double.POSITIVE_INFINITY : v.frontPositionM());
            }
            if (leftLane && v.state() == VehicleState.DRIVING && network.segment(v.segmentId()) instanceof Lane) {
                sensors.observeSubStep(v.segmentId(), Double.NEGATIVE_INFINITY, v.frontPositionM());
            }
        }
    }

    /** Lage aller Fahrzeuge auf Zufahrtsspuren von Ampelknoten – das, was Sensoren sehen könnten. */
    private Map<String, List<VehicleObservation>> approachObservations() {
        Map<String, List<VehicleObservation>> map = new HashMap<>();
        for (Vehicle v : onRoad()) {
            if (!(network.segment(v.segmentId()) instanceof Lane lane) || !plants.containsKey(lane.road().toId())) {
                continue;
            }
            double toLine = lane.lengthM() - v.frontPositionM();
            String intended = navigator.next(v) instanceof Movement m && m.intersectionId().equals(lane.road().toId()) ? m.id() : null;
            map.computeIfAbsent(lane.road().toId(), k -> new ArrayList<>()).add(new VehicleObservation(v.id(), lane.id(), toLine,
                    toLine + v.type().lengthM(), v.speedMps(), intended));
        }
        return map;
    }

    /** Keine Fahrbeziehung des Knotens ist reserviert oder belegt. */
    private boolean conflictAreaFree(String intersectionId) {
        for (String movementId : movementsByNode.getOrDefault(intersectionId, List.of())) {
            if (!reservations.holders(movementId).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    // ===== Ampelbetrieb (Bedienung) ========================================================

    /** Stadtweite Ampelvorgabe; Kreuzungen ohne Überschreibung übernehmen sie an der nächsten sicheren Grenze. */
    void setCitySignalMode(SignalMode mode) {
        Require.notNull(mode, "Ampelmodus");
        citySignalMode = mode;
        for (SignalPlant p : plants.values()) {
            p.select(signalOverrides.getOrDefault(p.intersectionId(), mode));
        }
        log(LogEntry.Category.COMMAND, "Ampeln stadtweit: " + mode.label() + (signalOverrides.isEmpty() ? ""
                : " (Überschreibungen: " + signalOverrides.keySet() + ")") + " – wirksam an der nächsten sicheren Phasengrenze");
    }

    /** Modus einer Kreuzung überschreiben; {@code null} übernimmt wieder die Stadtvorgabe. */
    void setSignalOverride(String intersectionId, SignalMode mode) {
        SignalPlant plant = plant(intersectionId);
        if (mode == null) {
            signalOverrides.remove(intersectionId);
        } else {
            signalOverrides.put(intersectionId, mode);
        }
        plant.select(mode == null ? citySignalMode : mode);
        log(LogEntry.Category.COMMAND, "Ampel " + intersectionId + ": " + (mode == null ? "Stadtvorgabe (" + citySignalMode.label() + ")"
                : mode.label()) + " gewählt – wirksam an der nächsten sicheren Phasengrenze");
    }

    /** Sensorausfall auslösen oder beheben; {@code sensorId == null} betrifft alle Sensoren des Knotens. */
    void setSensorFailed(String intersectionId, String sensorId, boolean failed) {
        plant(intersectionId);
        List<String> ids = new ArrayList<>();
        for (Sensor s : sensors.sensorsAt(intersectionId)) {
            if (sensorId == null || s.id().equals(sensorId)) {
                ids.add(s.id());
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Sensor " + sensorId + " gehört nicht zu " + intersectionId);
        }
        List<String> changed = new ArrayList<>();
        for (String id : ids) {
            if (sensors.setFailed(id, failed)) {
                changed.add(id);
            }
        }
        log(failed ? LogEntry.Category.WARNING : LogEntry.Category.COMMAND, (failed ? "Sensor ausgefallen (meldet „unbekannt“): "
                : "Sensor repariert: ") + (changed.isEmpty() ? "keine Änderung" : String.join(", ", changed)));
    }

    /** Technischen Ampelausfall auslösen ({@code true}) oder die Anlage wieder einschalten. */
    void setSignalFailed(String intersectionId, boolean failed) {
        plant(intersectionId).setFailed(failed);
        log(LogEntry.Category.COMMAND, "Ampel " + intersectionId + (failed ? ": Ausfall ausgelöst" : ": Einschalten angefordert"));
    }

    private SignalPlant plant(String intersectionId) {
        SignalPlant p = plants.get(intersectionId);
        if (p == null) {
            throw new IllegalArgumentException("Knoten " + intersectionId + " hat keine Ampelanlage.");
        }
        return p;
    }

    /** Nebel für Sensorreichweiten unabhängig vom Wetter (Prüfzugang aus S09; das Wetter wirkt zusätzlich). */
    void setFogForTest(boolean value) {
        fog = value;
    }

    // ===== Einfahrt in Kreuzungen ==========================================================

    private void grantEntries(List<Vehicle> moving, OccupancyIndex before) {
        List<Vehicle> requests = new ArrayList<>();
        Map<Integer, Movement> wanted = new HashMap<>();
        for (Vehicle v : moving) {
            PathSegment segment = network.segment(v.segmentId());
            if (!(segment instanceof Lane lane)) {
                continue;
            }
            PathSegment next = navigator.next(v);
            if (!(next instanceof Movement movement) || reservations.holds(v.id(), movement.id())) {
                continue;
            }
            if (v.isYielding() && v.lateralTargetM() != 0.0) {
                continue; // hält zum Platzmachen an und fragt keine Einfahrt an
            }
            double distance = lane.lengthM() - v.frontPositionM();
            if (distance > driver.requestHorizon(v)) {
                continue;
            }
            if (v.entryRequestOrder() < 0) {
                v.setEntryRequestOrder(subStepCounter);
            }
            requests.add(v);
            wanted.put(v.id(), movement);
        }
        requests.sort(Comparator.comparingLong(Vehicle::entryRequestOrder).thenComparingInt(Vehicle::id));
        TrafficRules.SpaceProbe probe = probe(before);
        Map<String, List<Vehicle>> yieldingByNode = new TreeMap<>();
        Set<String> grantedNodes = new HashSet<>();
        for (Vehicle v : requests) {
            Movement movement = wanted.get(v.id());
            noteRedIntent(v, movement, clock.tick());
            Optional<TrafficRules.EntryDecision> emergencyAhead = emergency.junctionBlock(v, movement);
            TrafficRules.EntryDecision decision = emergencyAhead.isPresent() ? emergencyAhead.get()
                    : v.signalActive() ? rules.evaluate(emergencyRequest(v, movement), reservations, emergencyProbe(v, probe, before))
                    : rules.evaluate(request(v, movement, false), reservations, probe);
            if (decision.granted()) {
                reservations.reserve(movement.id(), v.id());
                lastDenials.remove(v.id());
                grantedNodes.add(movement.intersectionId());
                settleRedIntent(v, movement, clock.tick());
            } else {
                lastDenials.put(v.id(), decision);
                if (decision.kind() == TrafficRules.EntryDecision.Kind.YIELD && decision.blockingVehicleId() > 0
                        && v.speedMps() < WAITING_SPEED_MPS) {
                    yieldingByNode.computeIfAbsent(movement.intersectionId(), k -> new ArrayList<>()).add(v);
                }
            }
        }
        resolveWaitingCycles(yieldingByNode, grantedNodes, wanted, probe);
    }

    private TrafficRules.EntryRequest request(Vehicle v, Movement movement, boolean ignoreYield) {
        Lane lane = (Lane) network.segment(v.segmentId());
        return new TrafficRules.EntryRequest(v.id(), movement, v.type().lengthM(), config.standstillGapM(),
                lane.lengthM() - v.frontPositionM(), v.speedMps(), v.standstillAtLineS(), ignoreYield,
                v.profile().violation() == DrivingProfile.Violation.RED_LIGHT);
    }

    /**
     * Fehlverhalten „missachtet Rot“ (S16), vor der Entscheidung: Zeigt die Ampel Rot oder Gelb, wird die Absicht einmal je
     * Annäherung protokolliert. Die Einfahrt selbst entscheidet danach die unveränderte Konflikt- und Platzprüfung.
     */
    private void noteRedIntent(Vehicle v, Movement movement, long tick) {
        if (v.profile().violation() != DrivingProfile.Violation.RED_LIGHT) {
            return;
        }
        SignalColor color = rules.signalOf(movement);
        if (color == SignalColor.OFF || color == SignalColor.GREEN) {
            return;
        }
        RedIntent open = redIntents.get(v.id());
        if (open != null && open.movementId().equals(movement.id())) {
            return;
        }
        redIntents.put(v.id(), new RedIntent(movement.id(), tick, color.label()));
        redLightIntentions++;
        log(LogEntry.Category.WARNING, "Fehlverhalten (Absicht): V" + v.id() + " will an " + movement.intersectionId()
                + " trotz " + capital(color.label()) + " einfahren (Zufahrt " + movement.fromLane().road().id() + ")");
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Nach einer gewährten Einfahrt: tatsächlicher Rotlichtverstoß oder Absicht ohne Verstoß protokollieren. */
    private void settleRedIntent(Vehicle v, Movement movement, long tick) {
        RedIntent open = redIntents.remove(v.id());
        if (open == null) {
            return;
        }
        SignalColor color = rules.signalOf(movement);
        boolean violating = open.movementId().equals(movement.id()) && color != SignalColor.OFF
                && color != SignalColor.GREEN;
        if (violating) {
            redLightViolations++;
            measurements.addViolation(new MeasurementLog.Violation(tick, v.id(), DrivingProfile.Violation.RED_LIGHT.name(),
                    movement.intersectionId(), true, "fährt bei " + capital(color.label()) + " ein"));
            log(LogEntry.Category.WARNING, "Fehlverhalten „missachtet Rot“: V" + v.id() + " fährt bei " + capital(color.label()) + " in "
                    + movement.intersectionId() + " ein (Absicht seit " + Units.formatTimeOfDay((config.startSecondOfDay() + open.tick()) % 86_400)
                    + "; Konfliktfläche frei, keine konfligierende Freigabe)");
        } else {
            measurements.addViolation(new MeasurementLog.Violation(tick, v.id(), DrivingProfile.Violation.RED_LIGHT.name(),
                    movement.intersectionId(), false, "erst bei Grün eingefahren"));
            log(LogEntry.Category.TRAFFIC, "Fehlverhalten ohne Verstoß: V" + v.id() + " fuhr an " + movement.intersectionId()
                    + " erst bei Grün ein (Konfliktprüfung hatte die Einfahrt bei Rot verweigert)");
        }
    }

    /**
     * Erkennt Fahrten über dem Straßenlimit (S16), solange Straßenlimits gelten: je Fahrzeug und Straße eine Meldung.
     * Regeltreue Profile erreichen das Limit höchstens; gemeldet wird erst ab 1 km/h darüber.
     */
    private void detectSpeeding(long tick) {
        if (!config.respectRoadLimits()) {
            return;
        }
        Set<Integer> present = new TreeSet<>();
        for (Vehicle v : vehicles.values()) {
            if (v.state() != VehicleState.DRIVING || !(network.segment(v.segmentId()) instanceof Lane lane)) {
                continue;
            }
            present.add(v.id());
            SpeedTrack t = speedTracks.get(v.id());
            if (t != null && !t.roadId().equals(lane.road().id())) {
                finishSpeedTrack(v.id(), t);
                t = null;
            }
            if (t == null) {
                t = new SpeedTrack(lane.road().id(), lane.road().speedLimitMps(), 0.0, -1);
            }
            if (v.speedMps() > t.limitMps() + SPEEDING_TOLERANCE_MPS) {
                t = new SpeedTrack(t.roadId(), t.limitMps(), Math.max(t.maxMps(), v.speedMps()), t.firstOverTick() < 0 ? tick : t.firstOverTick());
            }
            speedTracks.put(v.id(), t);
        }
        for (Integer id : new ArrayList<>(speedTracks.keySet())) {
            if (!present.contains(id)) {
                finishSpeedTrack(id, speedTracks.remove(id)); // Straße verlassen (Kreuzung, Ziel, außer Betrieb)
            }
        }
    }

    /** Meldet eine abgeschlossene Straße, auf der das Fahrzeug schneller als erlaubt fuhr, mit dem Höchstwert. */
    private void finishSpeedTrack(int vehicleId, SpeedTrack t) {
        if (t == null || t.firstOverTick() < 0) {
            return;
        }
        speedingViolations++;
        String detail = Units.format("bis %.0f km/h bei %.0f km/h", Units.mpsToKmh(t.maxMps()), Units.mpsToKmh(t.limitMps()));
        measurements.addViolation(new MeasurementLog.Violation(t.firstOverTick(), vehicleId,
                DrivingProfile.Violation.SPEEDING.name(), t.roadId(), true, detail));
        log(LogEntry.Category.WARNING, "Fehlverhalten „zu schnell“: V" + vehicleId + " fuhr auf " + t.roadId() + " " + detail
                + " (Straßenlimit überschritten ab " + Units.formatTimeOfDay((config.startSecondOfDay() + t.firstOverTick()) % 86_400) + ")");
    }

    /**
     * Anfrage eines Einsatzfahrzeugs mit Sondersignal: Vorrang vor Wartepflichten und Stoppschild;
     * Ampel (Priorität über den Anforderungsweg), Konfliktfläche und Platz hinter dem Knoten gelten weiter.
     */
    private TrafficRules.EntryRequest emergencyRequest(Vehicle v, Movement movement) {
        Lane lane = (Lane) network.segment(v.segmentId());
        return new TrafficRules.EntryRequest(v.id(), movement, v.type().lengthM(), config.standstillGapM(),
                lane.lengthM() - v.frontPositionM(), v.speedMps(),
                Math.max(v.standstillAtLineS(), PriorityTrafficRules.STOP_STANDSTILL_S), true);
    }

    /** Platz hinter dem Knoten aus Sicht des Einsatzfahrzeugs: ausweichende Fahrzeuge mit Lücke zählen nicht. */
    private TrafficRules.SpaceProbe emergencyProbe(Vehicle e, TrafficRules.SpaceProbe base, OccupancyIndex before) {
        return new TrafficRules.SpaceProbe() {
            @Override
            public double freeSpaceAtStartM(String laneId) {
                return EmergencyPassing.freeSpaceAtStart(e, network.lane(laneId), before);
            }

            @Override
            public double pendingDemandM(String laneId) {
                return base.pendingDemandM(laneId);
            }

            @Override
            public Optional<TrafficRules.Approacher> firstApproacher(String laneId) {
                return base.firstApproacher(laneId);
            }
        };
    }

    private TrafficRules.SpaceProbe probe(OccupancyIndex before) {
        return new TrafficRules.SpaceProbe() {
            @Override
            public double freeSpaceAtStartM(String laneId) {
                return before.freeSpaceAtStart(laneId);
            }

            @Override
            public double pendingDemandM(String laneId) {
                return pendingDemand(laneId);
            }

            @Override
            public Optional<TrafficRules.Approacher> firstApproacher(String laneId) {
                OccupancyIndex.Occupant first = null;
                for (OccupancyIndex.Occupant o : before.on(laneId)) {
                    if (o.frontOnThisSegment() && (first == null || o.frontM() > first.frontM())) {
                        first = o;
                    }
                }
                if (first == null) {
                    return Optional.empty();
                }
                Vehicle v = first.vehicle();
                PathSegment next = navigator.next(v);
                TrafficRules.EntryDecision last = lastDenials.get(v.id());
                return Optional.of(new TrafficRules.Approacher(v.id(), network.lane(laneId).lengthM() - v.frontPositionM(),
                        v.speedMps(), next == null ? null : next.id(), last == null ? null : last.kind()));
            }
        };
    }

    /**
     * Warten an einem Knoten alle stehenden Anfragenden nur wegen gleichrangiger Vorfahrt aufeinander
     * (vollständiger Wartezyklus, z. B. vier Fahrzeuge bei rechts vor links), fährt die älteste
     * Anforderung zuerst (bei Gleichstand die kleinere ID) – sofern Konfliktfläche und Ausfahrt frei sind.
     */
    private void resolveWaitingCycles(Map<String, List<Vehicle>> yieldingByNode, Set<String> grantedNodes,
                                      Map<Integer, Movement> wanted, TrafficRules.SpaceProbe probe) {
        for (Map.Entry<String, List<Vehicle>> e : yieldingByNode.entrySet()) {
            List<Vehicle> waiting = e.getValue();
            if (waiting.size() < 2 || grantedNodes.contains(e.getKey())) {
                continue;
            }
            Set<Integer> ids = new HashSet<>();
            waiting.forEach(v -> ids.add(v.id()));
            boolean cycle = true;
            for (Vehicle v : waiting) {
                cycle &= ids.contains(lastDenials.get(v.id()).blockingVehicleId());
            }
            if (!cycle) {
                continue;
            }
            Vehicle oldest = waiting.get(0); // bereits nach Anforderungszeit und ID sortiert
            Movement movement = wanted.get(oldest.id());
            TrafficRules.EntryDecision decision = rules.evaluate(request(oldest, movement, true), reservations, probe);
            if (decision.granted()) {
                reservations.reserve(movement.id(), oldest.id());
                lastDenials.remove(oldest.id());
                StringBuilder others = new StringBuilder();
                waiting.forEach(v -> others.append(v.label()).append(' '));
                log(LogEntry.Category.JUNCTION, "Wartezyklus an " + e.getKey() + " (" + others.toString().trim()
                        + ") aufgelöst: " + oldest.label() + " hat die älteste Anforderung und fährt zuerst");
            }
        }
    }

    /** Platzbedarf der Fahrzeuge mit Freigabe in diese Spur, deren Front noch davor ist. */
    private double pendingDemand(String laneId) {
        double demand = 0.0;
        for (Map.Entry<String, SortedSet<Integer>> e : reservations.copy().entrySet()) {
            Movement m = network.movement(e.getKey());
            if (!m.toLane().id().equals(laneId)) {
                continue;
            }
            for (int vehicleId : e.getValue()) {
                Vehicle holder = vehicles.get(vehicleId);
                if (holder != null && holder.state() == VehicleState.DRIVING && !laneId.equals(holder.segmentId())
                        && !trailContains(holder, laneId)) {
                    demand += holder.type().lengthM() + config.standstillGapM();
                }
            }
        }
        return demand;
    }

    /**
     * Grün- und Ruheintervalle je Anlage fortschreiben (S15): Ein Intervall beginnt mit der Sekunde, in der die Phase
     * grün bzw. die Anlage in Ruhe ist, und endet an der Tickgrenze des Wechsels; mitgezählt werden Einfahrten in die
     * Kreuzung während des Intervalls.
     */
    private void trackSignalStages(long tick) {
        for (SignalPlant plant : plants.values()) {
            SignalController.Status st = plant.status();
            MeasurementLog.Stage stage = st.stage() == SignalController.Stage.GREEN ? MeasurementLog.Stage.GREEN
                    : st.stage() == SignalController.Stage.REST ? MeasurementLog.Stage.REST : null;
            String phase = stage == MeasurementLog.Stage.GREEN ? st.phaseId() : "";
            MeasurementLog.StageInterval open = openStages.get(plant.intersectionId());
            if (open != null && (open.stage() != stage || !open.phaseId().equals(phase))) {
                closeStage(plant.intersectionId(), tick);
                open = null;
            }
            if (open == null && stage != null) {
                openStages.put(plant.intersectionId(), new MeasurementLog.StageInterval(plant.intersectionId(), stage, phase, tick, -1, 0));
                stageEntries.put(plant.intersectionId(), 0);
            }
        }
        closeStagesWithoutPlant(tick);
    }

    private void closeStage(String intersectionId, long tick) {
        MeasurementLog.StageInterval open = openStages.remove(intersectionId);
        if (open != null) {
            measurements.addStage(new MeasurementLog.StageInterval(intersectionId, open.stage(), open.phaseId(), open.startTick(), tick,
                    stageEntries.getOrDefault(intersectionId, 0)));
            stageEntries.remove(intersectionId);
        }
    }

    private void closeStagesWithoutPlant(long tick) {
        for (String id : new ArrayList<>(openStages.keySet())) {
            if (!plants.containsKey(id)) {
                closeStage(id, tick);
            }
        }
    }

    /** Zählt Einfahrten in gerichtete Straßen: die Front steht erstmals auf einer Spur einer anderen Straße. */
    private void countRoadEntries(long tick) {
        for (Vehicle v : vehicles.values()) {
            if (v.state() != VehicleState.DRIVING || v.segmentId() == null) {
                if (v.segmentId() == null) {
                    countedRoad.remove(v.id());
                }
                continue;
            }
            if (network.segment(v.segmentId()) instanceof Lane lane && !lane.road().id().equals(countedRoad.get(v.id()))) {
                countedRoad.put(v.id(), lane.road().id());
                waitAtRoadEntry.put(v.id(), v.tripWaitingSeconds());
                measurements.addRoadEntry(new MeasurementLog.RoadEntry(tick + 1, lane.road().id(), v.id()));
            }
        }
    }

    /** Zufahrten der Hauptachse eines Knotens (wie für Vorfahrt und Signalphasen, Abschnitt 6.2). */
    public Set<String> mainAxisApproaches(String intersectionId) {
        if (mainAxisRevision != network.revision() || mainAxisApproaches.isEmpty()) {
            mainAxisApproaches = new HashMap<>();
            mainAxisRevision = network.revision();
        }
        return mainAxisApproaches.computeIfAbsent(intersectionId, id -> {
            List<Road> incoming = new ArrayList<>();
            for (Road r : network.incomingRoads(id)) {
                if (r.roadClass().edgeKind() == de.verkehrssimulation.map.EdgeKind.ROAD) {
                    incoming.add(r);
                }
            }
            return Set.copyOf(de.verkehrssimulation.traffic.IntersectionLayout.mainAxis(incoming));
        });
    }

    /** Ankünfte der Einsatzfahrzeuge am Anfahrtspunkt (Einzelwerte). */
    public List<de.verkehrssimulation.statistics.ServiceRecords.EmergencyArrival> emergencyArrivals() {
        return emergency.arrivalRecords();
    }

    /** Abgeschlossene Linienfahrten (Einzelwerte). */
    public List<de.verkehrssimulation.statistics.ServiceRecords.TransitTrip> transitTripRecords() {
        return transit.completedRecords();
    }

    /** Ereignisbasierte Messwerte des Laufs. */
    public MeasurementLog measurements() {
        return measurements;
    }

    /** Laufende Grün- bzw. Ruheintervalle mit den bisherigen Einfahrten. */
    public List<MeasurementLog.StageInterval> openStageIntervals() {
        List<MeasurementLog.StageInterval> out = new ArrayList<>();
        for (MeasurementLog.StageInterval o : openStages.values()) {
            out.add(new MeasurementLog.StageInterval(o.intersectionId(), o.stage(), o.phaseId(), o.startTick(), -1,
                    stageEntries.getOrDefault(o.intersectionId(), 0)));
        }
        return out;
    }

    private void releaseClearedReservations(List<Vehicle> stillDriving, long tick) {
        Set<Integer> drivingIds = new HashSet<>();
        for (Vehicle v : stillDriving) {
            drivingIds.add(v.id());
        }
        for (Vehicle v : vehicles.values()) {
            for (String movementId : reservations.movementsOf(v.id())) {
                boolean physically = movementId.equals(v.segmentId()) || trailContains(v, movementId);
                boolean stillNeeded = drivingIds.contains(v.id())
                        && (physically || (v.state() == VehicleState.DRIVING && isAhead(v, movementId)));
                if (!stillNeeded) {
                    reservations.release(v.id(), movementId);
                    PendingPassage pp = pendingPassages.get(v.id());
                    if (!physically && pp != null && pp.movementId().equals(movementId)) {
                        pendingPassages.remove(v.id());
                        measurements.addPassage(new MeasurementLog.Passage(tick + 1, pp.entryTick(), pp.intersectionId(), movementId,
                                v.id(), v.type().name(), pp.approachRoadId(), mainAxisApproaches(pp.intersectionId())
                                .contains(pp.approachRoadId()), pp.approachWaitS()));
                    }
                }
            }
        }
    }

    private boolean isAhead(Vehicle v, String movementId) {
        PathSegment next = navigator.next(v);
        return next != null && next.id().equals(movementId);
    }

    private static boolean trailContains(Vehicle v, String segmentId) {
        for (Vehicle.TrailEntry entry : v.trail()) {
            if (entry.segmentId().equals(segmentId)) {
                return true;
            }
        }
        return false;
    }

    // ===== Bewegung ==========================================================================

    private void apply(Vehicle v, DrivingController.Intent intent, double dt, long tick) {
        double startSpeed = v.speedMps();
        MotionModel.Step step = MotionModel.advance(startSpeed, intent.accelerationMps2(), dt);
        double remaining = step.distanceM();
        double newSpeed = step.newSpeedMps();
        double travelled = step.distanceM();
        PathSegment segment = network.segment(v.segmentId());
        double position = v.frontPositionM();
        int transitions = 0;
        while (remaining > segment.lengthM() - position + 1e-9) {
            PathSegment next = navigator.next(v);
            if (next == null) {
                travelled -= remaining - (segment.lengthM() - position);
                remaining = segment.lengthM() - position;
                if (!v.route().isLastIndex(v.routeIndex())) {
                    newSpeed = 0.0;
                    log(LogEntry.Category.WARNING, v.label() + ": Spur " + segment.id() + " hat keine Fortsetzung nach "
                            + v.route().roadId(v.routeIndex() + 1) + " – hält an und wartet auf einen Spurwechsel");
                }
                break;
            }
            if (next instanceof Movement m && !reservations.holds(v.id(), m.id())) {
                // Keine Freigabe: an der Haltelinie halten statt die Kreuzung ungeprüft zu betreten.
                travelled -= remaining - (segment.lengthM() - position);
                remaining = segment.lengthM() - position;
                newSpeed = 0.0;
                log(LogEntry.Category.WARNING, v.label() + " erreichte die Haltelinie von " + m.intersectionId()
                        + " ohne Freigabe und hält an");
                break;
            }
            remaining -= segment.lengthM() - position;
            if (next instanceof Movement m && segment instanceof Lane approach) {
                double waited = v.tripWaitingSeconds() - waitAtRoadEntry.getOrDefault(v.id(), v.tripWaitingSeconds());
                pendingPassages.put(v.id(), new PendingPassage(m.id(), m.intersectionId(), tick, approach.road().id(), waited));
                if (openStages.containsKey(m.intersectionId())) {
                    stageEntries.merge(m.intersectionId(), 1, Integer::sum);
                }
            }
            v.enterSegment(next.id(), 0.0, segment.lengthM(), segment instanceof Movement);
            segment = next;
            position = 0.0;
            if (++transitions > MAX_TRANSITIONS_PER_SUBSTEP) {
                throw new IllegalStateException(v.label() + ": zu viele Übergänge in einem Subschritt");
            }
        }
        v.moveWithinSegment(position + remaining, newSpeed, intent.accelerationMps2(), Math.max(0.0, travelled));
        secondDistanceM += Math.max(0.0, travelled);
        v.trimTrail();
        // Nur Subschritte, die vollständig im Stand verlaufen, zählen als tatsächlicher Stillstand.
        boolean atLine = segment instanceof Lane && navigator.next(v) instanceof Movement
                && segment.lengthM() - v.frontPositionM() <= SimulationConfig.STOP_LINE_MARGIN_M + 1.0
                && startSpeed == 0.0 && newSpeed == 0.0 && step.distanceM() == 0.0;
        v.updateStandstillAtLine(atLine, dt);
        v.setEmergencyBraking(intent.emergency());
        v.advanceLaneChange(dt, LaneChangeController.COOLDOWN_S);
        v.setWait(intent.reason(), intent.detail());
        if (newSpeed < WAITING_SPEED_MPS && intent.reason().isTrafficRelated()) {
            v.addWaitingSeconds(dt);
        }
        checkArrival(v, tick);
    }

    /**
     * Prüfzugang für Spurwechseltests (S08): bereitet die nächste geplante Fahrt vor und setzt das
     * Fahrzeug mit der Front bei {@code frontM} auf eine bestimmte Spur der ersten Straße seiner Route.
     */
    void placeOnLaneForTest(int vehicleId, String laneId, double frontM) {
        Vehicle v = vehicle(vehicleId);
        long tick = clock.tick();
        TripSchedule.Entry e = schedule.next(vehicleId);
        e.markRequested(tick);
        if (!prepare(v, e, tick)) {
            throw new IllegalStateException(v.label() + ": Fahrt konnte nicht vorbereitet werden");
        }
        if (!network.lane(laneId).road().id().equals(v.route().roadId(0))) {
            throw new IllegalArgumentException("Spur " + laneId + " gehört nicht zur ersten Straße " + v.route().roadId(0));
        }
        if (v.currentPlaceId() != null) {
            parking.release(v.currentPlaceId(), v.id());
        }
        v.depart(laneId, frontM, tick);
        e.start(tick);
        queueCache = null;
        publish();
    }

    /**
     * Prüfzugang für Bewegungstests (S03): übernimmt eine vorgegebene Beschleunigung für einen
     * Bewegungsschritt der Dauer {@code dt} über denselben Weg wie ein regulärer Subschritt.
     */
    void moveWithAccelerationForTest(Vehicle v, double acceleration, double dt) {
        apply(v, new DrivingController.Intent(acceleration, false, WaitReason.NONE, ""), dt, clock.tick());
    }

    /**
     * Ankunft am Ende der letzten Spur. Im begrenzten Profil zählt die Fahrt erst mit dem Einparken
     * als angekommen: ohne Reservierung wartet das Fahrzeug am letzten legalen Haltepunkt vor der
     * Einfahrt (Ende der Zufahrtsspur) und wird bei Freigabe bzw. alle 15 s erneut geprüft.
     */
    private void checkArrival(Vehicle v, long tick) {
        if (v.stopRequested() || v.state() != VehicleState.DRIVING) {
            return;
        }
        if (v.emergencyStatus() != null && v.emergencyStatus() != EmergencyStatus.FREE) {
            if (v.emergencyStatus() == EmergencyStatus.RETURNING) {
                emergency.checkReturned(v, tick);
            }
            return; // Ankunft am Anfahrtspunkt prüft der Einsatzbetrieb im Subschritt
        }
        if (transit.isLineVehicle(v)) {
            transit.checkTerminus(v, tick);
            return; // Linienfahrten zählen nicht zur Fahrtenstatistik der Flotte
        }
        PathSegment segment = network.segment(v.segmentId());
        if (!(segment instanceof Lane lane) || !v.route().isLastIndex(v.routeIndex())) {
            return;
        }
        if (lane.lengthM() - v.frontPositionM() > ARRIVAL_DISTANCE_M || v.speedMps() > ARRIVAL_SPEED_MPS) {
            return;
        }
        TripSchedule.Entry e = schedule.next(v.id());
        String placeId = v.trip().destination().id();
        if (e == null || e.status() != TripSchedule.Status.ACTIVE) {
            // Dienstfahrt ohne Planeintrag (z. B. Bus einer entfernten Linie auf dem Weg zum Endpunkt, S13)
            reservations.releaseAll(v.id());
            lastDenials.remove(v.id());
            Place target = network.place(placeId);
            v.park(placeId, target.accessIntersectionId(), tick + 1, tick + 1);
            log(LogEntry.Category.ARRIVAL, v.label() + " am Abstellort " + target.name() + " (Dienstfahrt ohne Fahrgäste)");
            return;
        }
        boolean limited = ParkingManager.appliesTo(v.type()) && parking.isLimited(placeId);
        if (limited && parking.use(placeId, v.id()).isEmpty()) {
            if (v.awaitingParkingPlaceId() == null) {
                if (parking.tryReserve(placeId, v.id(), e.id())) {
                    e.setParkingPlace(placeId, null);
                } else {
                    v.awaitParking(placeId, tick + 1);
                    log(LogEntry.Category.ARRIVAL, v.label() + " wartet vor " + network.place(placeId).name() + " auf einen Stellplatz");
                }
            }
            if (parking.use(placeId, v.id()).isEmpty()) {
                v.setWait(WaitReason.PARKING_FULL, "kein Platz am Zielparkplatz " + network.place(placeId).name());
                return;
            }
        }
        long arrivalTick = tick + 1;
        double travel = arrivalTick - v.departureTick();
        double waiting = v.tripWaitingSeconds();
        reservations.releaseAll(v.id());
        lastDenials.remove(v.id());
        if (ParkingManager.appliesTo(v.type())) {
            parking.occupy(placeId, v.id());
        }
        Place place = network.place(placeId);
        v.park(placeId, place.accessIntersectionId(), arrivalTick, arrivalTick + e.stayAfterArrivalS());
        schedule.close(e, TripSchedule.Status.COMPLETED, arrivalTick, null);
        tripStatistics.recordCompletedTrip(new TripStatistics.TripRecord(e.id(), v.id(), v.type().name(), v.departureTick(),
                arrivalTick, travel, waiting));
        String requested = network.place(e.destinationPlaceId()).name();
        log(LogEntry.Category.ARRIVAL, v.label() + " angekommen: " + place.name()
                + (placeId.equals(e.destinationPlaceId()) ? "" : " (Reiseziel " + requested + ")")
                + " nach " + Units.formatDuration(travel) + " (davon " + Math.round(waiting) + " s verkehrsbedingt gewartet)");
    }

    /**
     * Kollisionserkennung aus der tatsächlichen Belegung nach dem Subschritt (Abschnitt 6.5): Überlappen
     * sich die Intervalle zweier Fahrzeuge auf demselben Stück, ist das ein Kontakt. Die Schwere ergibt
     * sich aus |Δv| der Geschwindigkeitsvektoren zu Beginn des Subschritts. Eine wiederholte Erkennung
     * desselben fortbestehenden Kontakts führt zur selben Unfall-ID. Die Erkennung bleibt bei jedem
     * Wetter aktiv.
     */
    private void detectOverlaps(OccupancyIndex after, Map<Integer, Double> speedsBefore, long tick) {
        List<String> segments = new ArrayList<>(after.all().keySet());
        Collections.sort(segments);
        for (String segmentId : segments) {
            List<OccupancyIndex.Occupant> list = after.on(segmentId);
            for (int i = 0; i + 1 < list.size(); i++) {
                OccupancyIndex.Occupant a = list.get(i);
                // Nächstes überlappendes Fahrzeug, das nicht seitlich versetzt daneben steht (Rettungsgasse).
                for (int j = i + 1; j < list.size() && list.get(j).rearM() < a.frontM() - 0.01; j++) {
                    OccupancyIndex.Occupant b = list.get(j);
                    if (a.vehicle() == b.vehicle() || EmergencyGeometry.laterallySeparated(a.vehicle(), b.vehicle())) {
                        continue;
                    }
                    int lo = Math.min(a.vehicle().id(), b.vehicle().id());
                    int hi = Math.max(a.vehicle().id(), b.vehicle().id());
                    if (incidents.contact(vehicles.get(lo), vehicles.get(hi), segmentId, speedsBefore, tick)) {
                        overlapCount++;
                    }
                    break;
                }
            }
        }
    }

    // ===== Stau und Stauumleitung ===========================================================

    /** Mindestweg bis zur Haltelinie, um für eine Umleitung noch auf eine passende Spur zu wechseln (m). */
    static final double REROUTE_LANE_CHANGE_ROOM_M = 50.0;
    /**
     * Relevante Änderung des Kostenstands für eine erneute Prüfung: Die Warteschlange auf der
     * Staustraße ist seit der letzten Prüfung dieses Fahrzeugs um mindestens drei Fahrzeuge (6 s) gewachsen.
     */
    static final int REEVALUATE_QUEUE_GROWTH = 3;

    /**
     * Verkehrslage für den Fahrzeitschätzer, eingefroren für die Dauer einer Suche (der Kern ändert
     * währenddessen nichts): wartende Fahrzeuge je Straße und Zeit bis Grün der Fahrbeziehung.
     */
    private final class LiveState implements LiveTravelTimeEstimator.TrafficState {
        @Override
        public int queuedVehicles(String roadId) {
            return queueCounts().getOrDefault(roadId, 0);
        }

        @Override
        public double signalDelaySeconds(Road from, Road to, AccessClass access) {
            SignalController controller = signals.get(from.toId());
            if (controller == null) {
                return 0.0;
            }
            double best = Double.POSITIVE_INFINITY;
            for (Movement m : network.movementsBetween(from.id(), to.id())) {
                if (m.allows(access)) {
                    best = Math.min(best, controller.secondsUntilGreen(m.id()));
                }
            }
            return Double.isFinite(best) ? best : 0.0;
        }

        @Override
        public String describe() {
            return "Verkehrslage, Signalstand und Sperrlage bei t = " + clock.tick() + " s (" + events.describe() + ")";
        }

        @Override
        public double weatherSpeedFactor() {
            return driver.weather().speedFactor();
        }

        /**
         * Zusatzzeit durch Ereignislimits: je befahrbarer Spur die Zonen mit Limit unter der wirksamen
         * Geschwindigkeit, davon die günstigste Spur (gesperrte Spuren nur, wenn alle gesperrt sind).
         */
        @Override
        public double restrictionSeconds(Road road, TravelerProfile profile) {
            double base = (profile.respectRoadLimits() ? Math.min(profile.maxSpeedMps(), road.speedLimitMps())
                    : profile.maxSpeedMps()) * driver.weather().speedFactor();
            double best = Double.POSITIVE_INFINITY;
            double fallback = Double.POSITIVE_INFINITY;
            for (Lane lane : road.lanes()) {
                if (!lane.allows(profile.access())) {
                    continue;
                }
                double extra = 0.0;
                boolean blocked = false;
                for (LaneRestriction r : events.restrictionsOn(lane.id())) {
                    if (r.blocked()) {
                        blocked = true;
                    } else if (r.speedLimitMps() < base) {
                        extra += (r.toM() - r.fromM()) * (1.0 / r.speedLimitMps() - 1.0 / base);
                    }
                }
                if (blocked) {
                    fallback = Math.min(fallback, extra);
                } else {
                    best = Math.min(best, extra);
                }
            }
            double result = Double.isFinite(best) ? best : fallback;
            return Double.isFinite(result) ? result : 0.0;
        }
    }

    /** Ein Fahrzeug steht in einer Warteschlange, wenn es langsamer als 5 km/h ist und verkehrsbedingt wartet. */
    private static boolean queued(Vehicle v) {
        return v.speedMps() < CongestionDetector.SLOW_SPEED_MPS
                && (v.waitReason().isTrafficRelated() || v.waitReason() == WaitReason.PARKING_FULL);
    }

    private Map<String, Integer> queueCounts() {
        if (queueCache == null || queueCacheStamp != subStepCounter) {
            Map<String, Integer> counts = new HashMap<>();
            for (Vehicle v : vehicles.values()) {
                if (v.state() == VehicleState.DRIVING && network.segment(v.segmentId()) instanceof Lane lane && queued(v)) {
                    counts.merge(lane.road().id(), 1, Integer::sum);
                }
            }
            queueCache = counts;
            queueCacheStamp = subStepCounter;
        }
        return queueCache;
    }

    /** Beobachtungen für die Stauerkennung: alle Fahrzeuge, deren Front auf einer Spur steht. */
    private List<CongestionDetector.Observation> observations(List<Vehicle> list) {
        List<CongestionDetector.Observation> result = new ArrayList<>();
        for (Vehicle v : list) {
            if (v.waitReason() == WaitReason.TRANSIT_STOP && v.speedMps() < 0.5) {
                continue; // planmäßiger Halt an der Haltestelle ist kein Stau (angekündigt in S08)
            }
            if (network.segment(v.segmentId()) instanceof Lane lane) {
                double front = v.frontPositionM();
                result.add(new CongestionDetector.Observation(v.id(), lane.road().id(), lane.lengthM(),
                        Math.max(0.0, front - v.type().lengthM()), front, v.speedMps()));
            }
        }
        return result;
    }

    /** Wertet am Tickende Eintritt und Ende von Staus aus und prüft bei neuem Stau die betroffenen Routen. */
    private void updateCongestion(long endTick) {
        int finishedBefore = congestion.finishedJams().size();
        List<CongestionDetector.Jam> started = congestion.evaluate(endTick, observations(driving()));
        List<CongestionDetector.Jam> finished = congestion.finishedJams();
        for (CongestionDetector.Jam j : finished.subList(finishedBefore, finished.size())) {
            log(LogEntry.Category.TRAFFIC, Units.format("Stau %s auf %s aufgelöst nach %s (Spitze %.1f m)", j.id(),
                    j.roadId(), Units.formatDuration(j.endTick() - j.startTick()), j.peakLengthM()));
        }
        for (CongestionDetector.Jam j : started) {
            log(LogEntry.Category.TRAFFIC, Units.format("Stau %s auf %s erkannt: %d Fahrzeuge je ≥ 30 s unter 5 km/h, %.1f m",
                    j.id(), j.roadId(), j.vehicles(), j.lengthM()));
        }
        for (CongestionDetector.Jam j : finished.subList(finishedBefore, finished.size())) {
            evaluatedJams.remove(j.id());
        }
        List<CongestionDetector.Jam> active = congestion.activeJams();
        if (active.isEmpty()) {
            return;
        }
        queueCache = null;
        for (Vehicle v : driving()) {
            if (v.route() == null || v.route().fixed() || IncidentEngine.onMission(v)) {
                continue; // feste Teststrecken (ab S12 Linien) und Einsatzfahrten werden nicht stauumgeleitet
            }
            for (CongestionDetector.Jam j : active) {
                int queue = queueCounts().getOrDefault(j.roadId(), 0);
                Map<Integer, Integer> seen = evaluatedJams.computeIfAbsent(j.id(), k -> new HashMap<>());
                Integer last = seen.get(v.id());
                if (last != null && queue < last + REEVALUATE_QUEUE_GROWTH) {
                    continue; // unveränderter Kostenstand: keine neue Routenentscheidung
                }
                seen.put(v.id(), queue);
                if (evaluateReroute(v, j, endTick)) {
                    break; // eine Prüfung je Fahrzeug und Tick genügt; sie nutzt den gesamten Kostenstand
                }
            }
        }
    }

    /** Merkt bei einer Abfahrt den Stand aktiver Staus vor: Die Route wurde bereits damit geplant. */
    private void markJamStateKnown(Vehicle v) {
        for (CongestionDetector.Jam j : congestion.activeJams()) {
            evaluatedJams.computeIfAbsent(j.id(), k -> new HashMap<>())
                    .put(v.id(), queueCounts().getOrDefault(j.roadId(), 0));
        }
    }

    /**
     * Prüft für ein Fahrzeug, dessen Route hinter dem Verzweigungspunkt durch einen neuen Stau führt,
     * die Alternative. Verzweigungspunkt ist das Ende der aktuellen Straße, solange das Fahrzeug dort
     * noch keine Kreuzungsfreigabe hat; sonst das Ende der nächsten Straße. Muss für die neue Richtung
     * die Spur gewechselt werden und reicht der Weg dafür nicht mehr, wird ebenfalls ab der nächsten
     * Straße gerechnet (kein Abbiegen mitten im Abschnitt, kein Springen).
     *
     * @return {@code true}, wenn eine Prüfung stattfand
     */
    private boolean evaluateReroute(Vehicle v, CongestionDetector.Jam jam, long tick) {
        List<String> roads = v.route().roadIds();
        int index = v.routeIndex();
        PathSegment segment = network.segment(v.segmentId());
        int branch = index;
        if (segment instanceof Movement) {
            branch = index + 1;
        } else if (navigator.next(v) instanceof Movement m && reservations.holds(v.id(), m.id())) {
            branch = index + 1;
        }
        TravelerProfile profile = travelerProfile(v.type());
        String destination = v.trip().destination().accessIntersectionId();
        for (int b = branch; b <= branch + 1; b++) {
            if (b >= roads.size() - 1 || !roads.subList(b + 1, roads.size()).contains(jam.roadId())) {
                return false;
            }
            double common = commonSeconds(v, b, profile);
            Optional<RerouteEvaluator.Evaluation> found = RerouteEvaluator.evaluate(network, planner,
                    roads.subList(b, roads.size()), destination, profile, common, config.rerouteThresholdS());
            if (found.isEmpty()) {
                return false;
            }
            RerouteEvaluator.Evaluation e = found.get();
            if (e.switchRoute() && b == index && segment instanceof Lane lane
                    && !reachableFrom(lane, e.alternativeRoadIds().get(1), v)) {
                continue; // nicht mehr legal erreichbar: ab der nächsten Straße prüfen
            }
            if (e.sameRoute()) {
                return true; // die bisherige Route ist weiterhin die beste: nichts zu entscheiden
            }
            List<String> chosen = new ArrayList<>(roads.subList(index, b));
            chosen.addAll(e.switchRoute() ? e.alternativeRoadIds() : e.plannedRoadIds());
            RerouteRecord record = new RerouteRecord(tick, v.id(), v.trip().id(), "Stau " + jam.id() + " auf " + jam.roadId(),
                    e.decision(), e.switchNodeId(), chosen, e.switchRoute(), e.costModel());
            rerouteRecords.add(record);
            lastReroute.put(v.id(), record);
            if (e.switchRoute()) {
                v.replaceRoute(v.trip(), new Route(chosen, e.decision().newRemainingS(), false));
                rerouteCount++;
                log(LogEntry.Category.ROUTING, v.label() + ": Umleitung wegen " + record.trigger() + " – "
                        + e.decision().describe() + "; ab " + e.switchNodeId() + ": " + String.join(" → ", e.alternativeRoadIds()));
            } else {
                log(LogEntry.Category.ROUTING, v.label() + " prüft Umleitung wegen " + record.trigger() + " – "
                        + e.decision().describe());
            }
            return true;
        }
        return false;
    }

    /** Neue nächste Straße ist von der Spur direkt oder nach einem Spurwechsel mit genug Weg erreichbar. */
    boolean reachableFrom(Lane lane, String nextRoad, Vehicle v) {
        AccessClass access = v.type().accessClass();
        if (navigator.chooseMovement(lane, nextRoad, access) != null) {
            return true;
        }
        if (!LaneChangeController.canChangeLanes(v.type())) {
            return false;
        }
        double room = lane.lengthM() - v.frontPositionM();
        double needed = Math.max(REROUTE_LANE_CHANGE_ROOM_M, v.speedMps() * LaneChangeController.DURATION_S + 30.0);
        for (Lane other : lane.road().lanes()) {
            if (other != lane && navigator.chooseMovement(other, nextRoad, access) != null) {
                return room >= needed;
            }
        }
        return false;
    }

    /**
     * Unvermeidlicher Rest bis zum Verzweigungspunkt: verbleibender Teil der aktuellen Straße samt
     * Abfluss der Fahrzeuge vor dem eigenen und – falls der Verzweigungspunkt weiter vorn liegt –
     * Übergänge und Straßen bis dorthin. Er gehört zu beiden Prognosen.
     */
    private double commonSeconds(Vehicle v, int branch, TravelerProfile profile) {
        List<String> roads = v.route().roadIds();
        double common = 0.0;
        if (network.segment(v.segmentId()) instanceof Lane lane) {
            Road current = lane.road();
            double remaining = lane.lengthM() - v.frontPositionM();
            int ahead = 0;
            for (Vehicle other : vehicles.values()) {
                if (other != v && other.state() == VehicleState.DRIVING && queued(other)
                        && network.segment(other.segmentId()) instanceof Lane l && l.road() == current
                        && other.frontPositionM() > v.frontPositionM()) {
                    ahead++;
                }
            }
            if (remaining > 1e-6) {
                common += FreeFlowTravelTimeEstimator.seconds(remaining, profile.maxSpeedMps(), current.speedLimitMps(),
                        profile.respectRoadLimits(), estimator.weatherFactor(), 0.0, 0.0);
            }
            common += LiveTravelTimeEstimator.QUEUE_DISCHARGE_S_PER_VEHICLE * ahead;
        }
        for (int k = v.routeIndex() + 1; k <= branch; k++) {
            Road previous = network.road(roads.get(k - 1));
            Road road = network.road(roads.get(k));
            common += estimator.transitionSeconds(previous, road, profile) + estimator.roadSeconds(road, profile);
        }
        return common;
    }

    // ===== Geometrie ========================================================================

    /**
     * Front- und Heckpunkt entlang des tatsächlich befahrenen Weges. Während eines Spurwechsels wird
     * die Lage zwischen Ausgangs- und Zielspur mit einem weichen Verlauf überblendet.
     */
    VehicleSnapshot.BodyPose bodyPose(Vehicle v) {
        if (v.state() == VehicleState.ON_SCENE) {
            VehicleSnapshot.BodyPose scene = emergency.scenePose(v.id());
            if (scene != null) {
                return scene;
            }
        }
        VehicleSnapshot.BodyPose base = lanePose(v);
        double offset = v.lateralOffsetM();
        if (Math.abs(offset) < 1e-9) {
            return base;
        }
        Vec2 dir = base.front().minus(base.rear());
        if (dir.length() < 1e-9) {
            return base;
        }
        Vec2 shift = dir.normalized().rightNormal().times(offset);
        return new VehicleSnapshot.BodyPose(base.front().plus(shift), base.rear().plus(shift));
    }

    private VehicleSnapshot.BodyPose lanePose(Vehicle v) {
        VehicleSnapshot.BodyPose onTarget = pathPose(v);
        Vehicle.LaneChange change = v.laneChange();
        if (change == null) {
            return onTarget;
        }
        Lane source = network.lane(change.sourceLaneId());
        double front = OccupancyIndex.mapPosition(v.frontPositionM(), network.segment(v.segmentId()).lengthM(), source.lengthM());
        Vec2 sourceFront = source.poseAt(front).position();
        Vec2 sourceRear = source.poseAt(Math.max(0.0, front - v.type().lengthM())).position();
        double f = change.fraction();
        double w = f * f * (3.0 - 2.0 * f);
        return new VehicleSnapshot.BodyPose(sourceFront.lerp(onTarget.front(), w), sourceRear.lerp(onTarget.rear(), w));
    }

    private VehicleSnapshot.BodyPose pathPose(Vehicle v) {
        PathSegment segment = network.segment(v.segmentId());
        Vec2 front = segment.poseAt(v.frontPositionM()).position();
        double remaining = v.type().lengthM();
        if (v.frontPositionM() >= remaining) {
            return new VehicleSnapshot.BodyPose(front, segment.poseAt(v.frontPositionM() - remaining).position());
        }
        remaining -= v.frontPositionM();
        for (Vehicle.TrailEntry entry : v.trail()) {
            PathSegment previous = network.segment(entry.segmentId());
            if (remaining <= previous.lengthM()) {
                return new VehicleSnapshot.BodyPose(front, previous.poseAt(previous.lengthM() - remaining).position());
            }
            remaining -= previous.lengthM();
        }
        // Heck ragt über den Anfang der ersten Spur hinaus: entlang der Startrichtung verlängern.
        Vec2 start = segment.poseAt(0).position();
        Vec2 back = segment.poseAt(0).direction().times(-remaining);
        return new VehicleSnapshot.BodyPose(front, start.plus(back));
    }

    // ===== Snapshot und Protokoll ===========================================================

    /** Veröffentlicht den Aufbauzustand vor dem ersten Tick (z. B. nach dem Hinzufügen der Flotte). */
    public void publishInitialState() {
        if (clock.tick() != 0) {
            throw new IllegalStateException("Nur vor dem ersten Tick zulässig.");
        }
        publish();
    }

    private void publish() {
        List<VehicleSnapshot> list = new ArrayList<>(vehicles.size());
        int drivingCount = 0;
        int parkedCount = 0;
        int blocked = 0;
        int awaiting = 0;
        double speedSum = 0.0;
        int outOfService = 0;
        for (Vehicle v : vehicles.values()) {
            list.add(snapshotOf(v));
            if (v.state() == VehicleState.OUT_OF_SERVICE) {
                outOfService++;
            } else if (v.state() == VehicleState.DRIVING) {
                drivingCount++;
                speedSum += v.speedMps();
                if (v.awaitingParkingPlaceId() != null) {
                    awaiting++;
                }
            } else {
                parkedCount++;
                if (v.waitReason() == WaitReason.ENTRY_BLOCKED) {
                    blocked++;
                }
            }
        }
        double avgSpeedKmh = drivingCount == 0 ? Double.NaN : Units.mpsToKmh(speedSum / drivingCount);
        List<LogEntry> recent = new ArrayList<>(log);
        if (recent.size() > SNAPSHOT_LOG_ENTRIES) {
            recent = recent.subList(recent.size() - SNAPSHOT_LOG_ENTRIES, recent.size());
        }
        latest = new SimulationSnapshot(clock.tick(), clock.secondOfDay(), clock.day(), config.subStepsPerSecond(),
                network, Collections.unmodifiableList(list), reservations.copy(), List.copyOf(recent),
                List.copyOf(parking.occupancy()), config.parkingProfile().label(), dayProfile.label(), signalViews(),
                jamViews(), environmentView(), eventViews(), transit.view(), walking.pedestrianViews(), walking.crossingViews(),
                new SimulationSnapshot.Stats(vehicles.size(), drivingCount, parkedCount, blocked, awaiting,
                        tripStatistics.completedTrips(), tripStatistics.rejectedTrips(), tripStatistics.cancelledTrips(),
                        tripStatistics.averageTravelSeconds(), tripStatistics.averageWaitingSeconds(), avgSpeedKmh,
                        delayedDepartures.size(), congestion.activeJams().size(), congestion.totalStarted(),
                        congestion.peakLengthM(), rerouteCount, laneChangeCount,
                        (int) plants.values().stream().filter(p -> p.operation() == SignalPlant.Operation.NORMAL
                                && p.activeMode() == SignalMode.ADAPTIVE).count(), sensorFailureCount, signalFailureCount,
                        outOfService, (int) events.active().stream().filter(e -> e.type() != EventType.WEATHER).count(),
                        incidents.collisionAccidents(), incidents.randomAccidents(), incidents.specifiedAccidents(),
                        incidents.breakdowns(), incidents.abortedTrips(), incidents.closureReroutes(),
                        incidents.waitingAtClosures(), incidents.attemptCount(), emergency.activeMissions().size(),
                        emergency.openRequests(), emergency.arrivals(), emergency.hinderedArrivals(),
                        emergency.averageResponseS(), plants.values().stream().mapToLong(SignalPlant::prioritySwitches).sum(),
                        (int) vehicles.values().stream().filter(v -> v.state() == VehicleState.DRIVING && v.isYielding()).count(),
                        emergency.transfers(), transit.completedTrips(), transit.unservedTrips(), transit.averageDepartureDelayS(),
                        transit.leftBehind(), walking.present(), walking.waitingTotal(), walking.crossingsCompleted(),
                        speedingViolations, redLightViolations, redLightIntentions));
    }

    private SimulationSnapshot.EnvironmentView environmentView() {
        return new SimulationSnapshot.EnvironmentView(driver.weather(), incidents.weather().mode().label(),
                Daylight.brightness(clock.secondOfDay()));
    }

    /** Aktive Ereignisse und die zuletzt beendeten (höchstens {@link SimulationSnapshot#ENDED_EVENTS_SHOWN}). */
    private List<SimulationSnapshot.EventView> eventViews() {
        List<TrafficEvent> all = events.all();
        List<TrafficEvent> ended = new ArrayList<>();
        for (TrafficEvent e : all) {
            if (!e.isActive()) {
                ended.add(e);
            }
        }
        List<TrafficEvent> shownEnded = ended.subList(Math.max(0, ended.size() - SimulationSnapshot.ENDED_EVENTS_SHOWN), ended.size());
        List<SimulationSnapshot.EventView> list = new ArrayList<>();
        for (TrafficEvent e : all) {
            if (e.isActive() || shownEnded.contains(e)) {
                list.add(new SimulationSnapshot.EventView(e.id(), e.title(), e.type(), e.cause().label(),
                        e.severity() == null ? "" : e.severity().label(), e.location(), e.isActive(), e.startTick(),
                        e.plannedEndTick(), e.endTick(), e.endCondition().label(), e.effects(),
                        e.isActive() ? e.status() : "beendet: " + e.endNote() + (e.status().isEmpty() ? "" : " – " + e.status()),
                        e.vehicleIds(), e.restrictions(), e.roadId(), emergency.missionLines(e.id(), clock.tick())));
            }
        }
        return List.copyOf(list);
    }

    private List<SimulationSnapshot.JamView> jamViews() {
        List<SimulationSnapshot.JamView> list = new ArrayList<>();
        for (CongestionDetector.Jam j : congestion.activeJams()) {
            list.add(new SimulationSnapshot.JamView(j.id(), j.roadId(), j.fromM(), j.toM(), j.lengthM(), j.vehicles(),
                    j.startTick()));
        }
        return List.copyOf(list);
    }

    private Map<String, SimulationSnapshot.SignalView> signalViews() {
        Map<String, SimulationSnapshot.SignalView> views = new TreeMap<>();
        for (SignalController c : signals.values()) {
            Map<String, SignalColor> lanes = new TreeMap<>();
            for (Road r : network.incomingRoads(c.intersectionId())) {
                for (Lane lane : r.lanes()) {
                    for (Movement m : network.movementsFromLane(lane.id())) {
                        lanes.merge(lane.id(), c.colorOf(m.id()), (a, b) -> a.ordinal() <= b.ordinal() ? a : b);
                    }
                }
            }
            views.put(c.intersectionId(), new SimulationSnapshot.SignalView(c.intersectionId(), c.status(),
                    Collections.unmodifiableMap(lanes), plants.get(c.intersectionId()).diagnostics()));
        }
        return Collections.unmodifiableMap(views);
    }

    /** Ampelanlagen je Knoten (für Tests und Auswertung; Schreibzugriff nur im Simulationsthread). */
    public Map<String, SignalPlant> plants() {
        return Collections.unmodifiableMap(plants);
    }

    public SensorNetwork sensors() {
        return sensors;
    }

    public SignalMode citySignalMode() {
        return citySignalMode;
    }

    /** Signalsteuerungen je Ampelknoten (für Tests und Auswertung; Schreibzugriff nur im Simulationsthread). */
    public Map<String, SignalController> signals() {
        return Collections.unmodifiableMap(signals);
    }

    public PriorityTrafficRules trafficRules() {
        return rules;
    }

    private VehicleSnapshot snapshotOf(Vehicle v) {
        boolean onRoad = v.state().isOnRoad();
        if (v.state() == VehicleState.ON_SCENE) {
            VehicleSnapshot.BodyPose scene = emergency.scenePose(v.id());
            if (scene != null) {
                poseBuffer.computeIfAbsent(v.id(), k -> new ArrayList<>()).add(scene);
            }
        }
        String roadId = onRoad ? v.currentRoadId() : null;
        int laneIndex = -1;
        if (onRoad && network.segment(v.segmentId()) instanceof Lane lane) {
            laneIndex = lane.index();
        }
        // Fahrzeuge, die in diesem Tick eingeparkt haben, behalten ihre Lagen bis zur Ankunft,
        // damit die Ansicht die letzte Bewegung zeigen kann; danach sind sie nicht mehr auf der Fahrbahn.
        List<VehicleSnapshot.BodyPose> poses = onRoad
                ? List.copyOf(poseBuffer.getOrDefault(v.id(), List.of(bodyPose(v))))
                : List.copyOf(poseBuffer.getOrDefault(v.id(), List.of()));
        double tripSeconds = v.departureTick() < 0 ? 0.0
                : (onRoad ? clock.tick() - v.departureTick() : v.arrivalTick() - v.departureTick());
        Trip trip = v.trip();
        List<VehicleSnapshot.PlannedTripView> plan = new ArrayList<>();
        long nextDeparture = -1;
        for (TripSchedule.Entry e : schedule.pending(v.id())) {
            String parkingName = e.parkingPlaceId() == null ? null : network.place(e.parkingPlaceId()).name();
            plan.add(new VehicleSnapshot.PlannedTripView(e.id(), e.purpose(), e.destinationPlaceId(),
                    network.place(e.destinationPlaceId()).name(), parkingName, e.earliestDepartureTick(),
                    e.stayAfterArrivalS(), e.manual(), e.status().label(), e.note()));
            if (nextDeparture < 0 && !onRoad && e.status() != TripSchedule.Status.ACTIVE) {
                nextDeparture = dueTick(v, e);
            }
        }
        return new VehicleSnapshot(v.id(), v.type(), v.state(), v.profile().label(), v.segmentId(), roadId, laneIndex,
                v.frontPositionM(), v.speedMps(), v.accelerationMps2(), v.accelerationMps2() < -0.5, v.emergencyBraking(),
                trip == null ? null : trip.originIntersectionId(),
                trip == null ? null : trip.destination().id(),
                trip == null ? null : trip.destination().name(),
                v.route() == null ? List.of() : v.route().roadIds(), v.routeIndex(),
                v.route() != null && v.route().fixed(), v.waitReason(), v.waitDetail(), tripSeconds,
                v.tripWaitingSeconds(), v.tripDistanceM(), v.completedTrips(), v.locationIntersectionId(),
                v.currentPlaceId(), v.homePlaceId(), v.workPlaceId(), v.awaitingParkingPlaceId() != null,
                nextDeparture, List.copyOf(plan), laneChangeText(v), rerouteText(v), incidentText(v),
                emergency.emergencyText(v, clock.tick()), serviceText(v), v.signalActive(), poses);
    }

    private String incidentText(Vehicle v) {
        if (v.incidentEventId() != null) {
            TrafficEvent e = events.event(v.incidentEventId());
            return (v.state() == VehicleState.OUT_OF_SERVICE ? "außer Betrieb: " : "kommt zum Stehen: ") + e.title()
                    + (e.status().isEmpty() ? "" : " – " + e.status());
        }
        return v.state() == VehicleState.DRIVING ? incidents.closureText(v, clock.tick()) : null;
    }

    private String laneChangeText(Vehicle v) {
        Vehicle.LaneChange c = v.laneChange();
        if (c != null) {
            return Units.format("%s → %s (%s, %.0f %%)", c.sourceLaneId(), c.targetLaneId(), c.purpose(), 100 * c.fraction());
        }
        return v.state() == VehicleState.DRIVING ? laneChangeNotes.get(v.id()) : null;
    }

    private String rerouteText(Vehicle v) {
        RerouteRecord r = lastReroute.get(v.id());
        if (r == null || v.trip() == null || !r.tripId().equals(v.trip().id())) {
            return null;
        }
        return Units.formatTimeOfDay(clock.secondOfDay() - (int) (clock.tick() - r.tick())) + " " + r.describe();
    }

    void log(LogEntry.Category category, String message) {
        log.addLast(new LogEntry(clock.tick(), logSequence++, clock.secondOfDay(), category, message));
        while (log.size() > LOG_CAPACITY) {
            log.removeFirst();
        }
    }

    // ===== Lesezugriff ======================================================================

    // ===== Ereignisse, Wetter und Unfälle (S10) ===========================================

    /** Ziel wäre ohne die aktuellen Sperrungen erreichbar (Abfahrt dann verschieben statt ablehnen). */
    private boolean reachableIgnoringClosures(VehicleType type, Trip trip) {
        if (events.active().stream().noneMatch(e -> !e.restrictions().isEmpty())) {
            return false;
        }
        DijkstraRoutePlanner open = new DijkstraRoutePlanner(estimator);
        return open.plan(network, trip.originIntersectionId(), trip.destination().accessIntersectionId(),
                travelerProfile(type)).isFound();
    }

    boolean holdsNextReservation(Vehicle v) {
        return navigator.next(v) instanceof Movement m && reservations.holds(v.id(), m.id());
    }

    DijkstraRoutePlanner planner() {
        return planner;
    }

    void recordReroute(RerouteRecord record) {
        rerouteRecords.add(record);
        lastReroute.put(record.vehicleId(), record);
        rerouteCount++;
    }

    PathNavigator navigator() {
        return navigator;
    }

    /** Linienbetrieb bzw. Wegwahl (Radweglücke) für die Detailansicht oder {@code null}. */
    private String serviceText(Vehicle v) {
        String line = transit.serviceText(v);
        if (line != null) {
            return line;
        }
        return v.route() != null && !v.route().note().isEmpty() && v.state() == VehicleState.DRIVING
                ? v.route().note() : null;
    }

    WalkingService walking() {
        return walking;
    }

    TransitService transit() {
        return transit;
    }

    /** Uhrzeit eines Ticks dieses Laufs. */
    String timeOfDayAt(long tick) {
        return Units.formatTimeOfDay((int) Math.floorMod(clock.secondOfDay() + (tick - clock.tick()), 86_400L));
    }

    EmergencyService emergency() {
        return emergency;
    }

    /** Nebel für die Sensorreichweiten (Wetter ab S10 bzw. Testschalter). */
    boolean sensorFogActive() {
        return fog || driver.weather().fog();
    }

    /**
     * Losfahren ohne Fahrtenplan: Einsatzfahrzeug aus der Wache (S11) bzw. Linienfahrzeug vom Endpunkt (S12)
     * auf die erste Straße der vorgegebenen Route.
     *
     * @return {@code false}, wenn die Einfahrt gerade belegt ist (erneuter Versuch im nächsten Tick)
     */
    boolean departDirect(Vehicle v, Trip trip, Route route, long tick) {
        StartLane start = startLane(route, v.type());
        if (start.lane() == null || start.free() < v.type().lengthM() + config.standstillGapM()) {
            v.setWait(WaitReason.ENTRY_BLOCKED, Units.format("Ausfahrt belegt (frei %.1f m)", Math.max(0, start.free())));
            return false;
        }
        String from = v.currentPlaceId();
        if (from != null) {
            parking.release(from, v.id());
        }
        v.assignTrip(trip, route);
        v.depart(start.lane().id(), Math.min(v.type().lengthM(), start.lane().lengthM()), tick);
        v.setWait(WaitReason.NONE, "");
        queueCache = null;
        return true;
    }

    /** Ende des Abschleppens: das außer Betrieb stehende Fahrzeug wird am Betriebshof abgestellt. */
    void completeTransfer(Vehicle towed, Place place, long tick) {
        if (ParkingManager.appliesTo(towed.type()) && (!parking.isLimited(place.id()) || parking.free(place.id()) > 0)) {
            parking.occupy(place.id(), towed.id());
        }
        towed.transferAfterIncident(place.id(), place.accessIntersectionId(), tick);
    }

    /** Ein ausweichendes Fahrzeug gibt eine noch nicht genutzte Freigabe zurück und fragt später neu an. */
    void releasePendingEntry(Vehicle v) {
        PathSegment next = navigator.next(v);
        if (next instanceof Movement m && reservations.holds(v.id(), m.id()) && !trailContains(v, m.id())
                && !m.id().equals(v.segmentId())) {
            reservations.release(v.id(), m.id());
        }
        v.setEntryRequestOrder(-1);
        lastDenials.remove(v.id());
    }

    void forgetEntryState(Vehicle v) {
        lastDenials.remove(v.id());
        queueCache = null;
    }

    /** Abschluss des Räumauftrags: Fahrfläche und Freigaben räumen, Fahrzeug an den Stellplatz überführen. */
    void removeFromRoadAfterIncident(Vehicle v, Place place, long tick) {
        reservations.releaseAll(v.id());
        lastDenials.remove(v.id());
        if (ParkingManager.appliesTo(v.type()) && (!parking.isLimited(place.id()) || parking.free(place.id()) > 0)) {
            parking.occupy(place.id(), v.id());
        }
        v.transferAfterIncident(place.id(), place.accessIntersectionId(), tick);
        queueCache = null;
    }

    void applyWeather(Weather w) {
        driver.setWeather(w);
        queueCache = null;
    }

    Vehicle vehicleOrNull(int id) {
        return vehicles.get(id);
    }

    /** Manueller Wetterwechsel (Sandbox): stellt den Modus ab dieser Befehlsgrenze auf „manuell“. */
    void setWeather(Weather w) {
        Require.notNull(w, "Wetter");
        incidents.setWeatherManually(clock.tick(), w);
    }

    /** Panne eines fahrenden Fahrzeugs (Sandbox oder Test). */
    TrafficEvent triggerBreakdown(int vehicleId) {
        return triggerIncident(vehicleId, EventType.BREAKDOWN, null);
    }

    /** Vorgegebener Unfall eines fahrenden Fahrzeugs mit benannter Schwere (Sandbox oder Test). */
    TrafficEvent triggerAccident(int vehicleId, Severity severity) {
        Require.notNull(severity, "Schwere");
        return triggerIncident(vehicleId, EventType.ACCIDENT, severity);
    }

    private TrafficEvent triggerIncident(int vehicleId, EventType type, Severity severity) {
        Vehicle v = vehicle(vehicleId);
        if (!IncidentEngine.canStopNow(v)) {
            throw new IllegalArgumentException(v.label() + " fährt gerade nicht vollständig auf einer Spur (Zustand "
                    + v.state().label() + ").");
        }
        return incidents.startIncident(v, type, EventCause.MANUAL, severity, clock.tick());
    }

    /** Manuelle Sperrung einer Fahrtrichtung ohne Endzeit; Freigabe nur über {@link #releaseClosure}. */
    TrafficEvent closeRoad(String roadId) {
        return incidents.closeRoadManually(roadId, clock.tick());
    }

    void releaseClosure(String eventId) {
        incidents.releaseClosure(eventId, clock.tick());
    }

    /** Manuelle Baustelle bzw. jedes andere Ereignis sofort aktivieren. */
    void activateNow(PlannedEvent event) {
        if (!incidents.activate(event, EventCause.MANUAL, clock.tick())) {
            throw new IllegalArgumentException("Ereignis derzeit nicht auslösbar: " + event.describe());
        }
    }

    /** Vorbereitete Werte für die nächsten Zufallsversuche (je Versuch u, Fahrzeugwahl, Schwere); Szenario und Prüffall. */
    void prepareAccidentValues(double... values) {
        incidents.prepareAccidentValues(values);
    }

    /** Plant ein Ereignis relativ zum Laufbeginn ein (Szenario). */
    public void scheduleEvent(PlannedEvent event) {
        incidents.schedule(event, 0);
    }

    /** Ereignisverwalter (nur vom Simulationsthread bzw. in Tests lesen). */
    public EventManager events() {
        return events;
    }

    public Weather currentWeather() {
        return driver.weather();
    }

    public WeatherController weatherController() {
        return incidents.weather();
    }

    public List<de.verkehrssimulation.events.RandomAccidentModel.Attempt> recentAccidentAttempts() {
        return incidents.recentAttempts();
    }

    public long repeatedContactDetections() {
        return incidents.repeatedContacts();
    }

    /** Kontaktschlüssel eines Fahrzeugpaares oder {@code null}. */
    public de.verkehrssimulation.events.CollisionKey contactKey(int a, int b) {
        return incidents.contactKey(a, b);
    }

    /** Effektive Betriebsbremsung eines Fahrzeugs beim aktuellen Wetter. */
    public double effectiveServiceBrake(Vehicle v) {
        return driver.serviceBrake(v);
    }

    /** Zuletzt veröffentlichter Stand; thread-sicher lesbar. */
    public SimulationSnapshot snapshot() {
        return latest;
    }

    public RoadNetwork network() {
        return network;
    }

    public SimulationConfig config() {
        return config;
    }

    public DayProfile dayProfile() {
        return dayProfile;
    }

    public SimulationClock clock() {
        return clock;
    }

    public Vehicle vehicle(int id) {
        Vehicle v = vehicles.get(id);
        if (v == null) {
            throw new IllegalArgumentException("Fahrzeug V" + id + " existiert nicht.");
        }
        return v;
    }

    public boolean hasVehicle(int id) {
        return vehicles.containsKey(id);
    }

    /** Alle Fahrzeuge der Flotte, sortiert nach ID (nur vom Simulationsthread bzw. in Tests lesen). */
    public Collection<Vehicle> vehicles() {
        return Collections.unmodifiableCollection(vehicles.values());
    }

    public TripSchedule tripSchedule() {
        return schedule;
    }

    public ParkingManager parking() {
        return parking;
    }

    public TripStatistics tripStatistics() {
        return tripStatistics;
    }

    public IntersectionReservations reservations() {
        return reservations;
    }

    public List<LogEntry> logEntries() {
        return List.copyOf(log);
    }

    /** Erkannte Kontakte (Kollisionen) seit Laufbeginn; im regeltreuen Betrieb 0. */
    public long overlapCount() {
        return overlapCount;
    }

    /** Stauerkennung dieses Laufs (nur vom Simulationsthread bzw. in Tests lesen). */
    public CongestionDetector congestion() {
        return congestion;
    }

    /** Alle Routenprüfungen wegen Stau in zeitlicher Reihenfolge. */
    public List<RerouteRecord> rerouteRecords() {
        return Collections.unmodifiableList(rerouteRecords);
    }

    public long laneChangeCount() {
        return laneChangeCount;
    }

    public LiveTravelTimeEstimator travelTimeEstimator() {
        return estimator;
    }

    public RandomStream fleetStream() {
        return fleetStream;
    }

    public RandomStream tripStream() {
        return tripStream;
    }

    // ===== Speicherung (S14): Herkunft, Journal und Fortsetzungsdaten ==========================

    /** Szenario samt wirksamer Konfiguration, aus dem der Lauf entstand, oder {@code null} (freier Testaufbau). */
    public Scenario origin() {
        return origin;
    }

    void setOrigin(Scenario scenario) {
        this.origin = scenario;
    }

    /** Angewendete Befehle und Kartenänderungen in ihrer Reihenfolge (nur auf dem Simulationsthread lesen). */
    public List<Journal.Entry> journal() {
        return List.copyOf(journal);
    }

    /** Noch nicht angewendete Befehle, nach Sequenznummer; Zieltick −1 = „nächster Tick“. */
    public List<Journal.PendingCommand> pendingCommandList() {
        List<Journal.PendingCommand> out = new ArrayList<>();
        for (ScheduledCommand c : incoming) {
            out.add(new Journal.PendingCommand(c.targetTick() == Long.MIN_VALUE ? -1 : c.targetTick(), c.sequence(), c.command()));
        }
        for (ScheduledCommand c : scheduled) {
            out.add(new Journal.PendingCommand(c.targetTick(), c.sequence(), c.command()));
        }
        out.sort(Comparator.comparingLong(Journal.PendingCommand::sequence));
        return out;
    }

    /** Nächste zu vergebende Befehlsnummer. */
    public long nextCommandSequence() {
        return commandSequence.get();
    }

    /** Wiederherstellung: Befehl mit seiner ursprünglichen Sequenznummer einreihen (nur für {@link Journal#replay}). */
    void restoreCommand(long targetTick, long sequence, SimulationCommand command) {
        incoming.add(new ScheduledCommand(targetTick < 0 ? Long.MIN_VALUE : targetTick, sequence, command));
    }

    void restoreCommandSequence(long next) {
        commandSequence.set(next);
    }

    /** Die fünf Zufallsströme des Laufs mit ihrem Entnahmestand (Strom 6 gehört zur Kartenerzeugung). */
    public List<RandomStream> randomStreams() {
        return List.of(fleetStream, tripStream, walkingStream, weatherStream, eventStream);
    }

    /** Nächste zu vergebende Fahrzeug-ID. */
    public int nextVehicleId() {
        return nextVehicleId;
    }

    /** Nächste Sequenznummer des Protokolls. */
    public long logSequence() {
        return logSequence;
    }

    /** Seit Laufbeginn ausgeführte Subschritte. */
    public long subStepCounter() {
        return subStepCounter;
    }

    /** Je vollendeter Sekunde aufgezeichnete Messwerte (Zeitreihen, S14/S15). */
    public TimeSeries timeSeries() {
        return timeSeries;
    }

    /**
     * Belegung eines Fahrzeugs auf einem Fahrbahnstück einschließlich Heck (Front auf einem anderen Stück) und
     * Spurwechsel (Ausgangsspur bleibt belegt).
     */
    public record OccupiedInterval(int vehicleId, String segmentId, double rearM, double frontM, boolean laneChangeGhost) {
    }

    /** Alle belegten Längsintervalle an der Tickgrenze, nach Fahrzeug und Stück sortiert. */
    public List<OccupiedInterval> occupiedIntervals() {
        List<OccupiedInterval> out = new ArrayList<>();
        for (Map.Entry<String, List<OccupancyIndex.Occupant>> e : currentOccupancy().all().entrySet()) {
            for (OccupancyIndex.Occupant o : e.getValue()) {
                out.add(new OccupiedInterval(o.vehicle().id(), e.getKey(), o.rearM(), o.frontM(), o.laneChangeGhost()));
            }
        }
        out.sort(Comparator.comparingInt(OccupiedInterval::vehicleId).thenComparing(OccupiedInterval::segmentId)
                .thenComparingDouble(OccupiedInterval::rearM));
        return out;
    }

    public String trafficRulesName() {
        return rules.name();
    }
}
