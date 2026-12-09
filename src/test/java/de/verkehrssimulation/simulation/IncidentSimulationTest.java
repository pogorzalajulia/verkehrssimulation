package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.environment.WeatherMode;
import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.EventCause;
import de.verkehrssimulation.events.EventManager;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.routing.DijkstraRoutePlanner;
import de.verkehrssimulation.routing.LiveTravelTimeEstimator;
import de.verkehrssimulation.routing.RouteResult;
import de.verkehrssimulation.routing.TravelerProfile;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.traffic.sensor.SensorReading;
import de.verkehrssimulation.traffic.sensor.SensorType;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.List;

/** S10 im laufenden Kern: Kollision, Zufallsunfall, Wetter, Baustelle, Panne, Sperrung, Ampelausfall, Nachfrage. */
public final class IncidentSimulationTest {

    private IncidentSimulationTest() {
    }

    private static SimulationConfig quiet() {
        return SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withRandomAccidents(false);
    }

    /** Ereignisstrecke mit Pkw von „west“ nach „ost“ im Abstand von {@code gap} Sekunden. */
    private static Simulation corridor(SimulationConfig config, WeatherSetup weather, int cars, long gap) {
        Simulation sim = new Simulation(SampleMaps.incidentCorridor(), config, DayProfile.REFERENCE, weather);
        for (int i = 0; i < cars; i++) {
            Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "west", null);
            sim.planTrip(v.id(), "ost", gap * i, 0, "Pendeln", List.of());
        }
        services(sim);
        return sim;
    }

    /** Einsatzfahrzeuge der Ereignisstrecke an Knoten U (IDs nach den Pkw). */
    static void services(Simulation sim) {
        sim.addVehicle(VehicleType.POLICE, DrivingProfile.REGULAR, "polizei-u", null);
        sim.addVehicle(VehicleType.AMBULANCE, DrivingProfile.REGULAR, "rettung-u", null);
        sim.addVehicle(VehicleType.FIRE_ENGINE, DrivingProfile.REGULAR, "feuerwehr-u", null);
        sim.addVehicle(VehicleType.TOW_TRUCK, DrivingProfile.REGULAR, "betriebshof-u", null);
    }

    private static List<TrafficEvent> ofType(Simulation sim, EventType type) {
        return sim.events().all().stream().filter(e -> e.type() == type).toList();
    }

    private static boolean logContains(Simulation sim, String text) {
        return sim.logEntries().stream().anyMatch(e -> e.message().contains(text));
    }

    /** Bremsweg nach einem vorgegebenen Unfall bei t = 20 s, der zugleich mit dem Wetterwechsel wirkt. */
    private static double[] brakingDistance(Weather weather) {
        Simulation sim = corridor(quiet(), WeatherSetup.plan(Weather.CLEAR, 20L, weather), 1, 0);
        sim.scheduleEvent(new PlannedEvent.Accident(20, 1, Severity.LIGHT));
        sim.run(20);
        Vehicle v = sim.vehicle(1);
        double start = v.frontPositionM();
        double speed = v.speedMps();
        String lane = v.segmentId();
        while (v.state() == VehicleState.DRIVING) {
            sim.step();
        }
        Check.equal(lane, v.segmentId(), "Bremsung auf derselben Spur");
        return new double[] {speed, v.frontPositionM() - start, sim.effectiveServiceBrake(v)};
    }

    public static void register(TestRegistry r) {
        r.add("S10-Abnahme: Kollision und vorbereiteter Zufallsunfall erscheinen mit unterschiedlichen Ursachen", () -> {
            Simulation sim = ScenarioLibrary.collisionErrorScenario().createSimulation();
            sim.run(300);
            List<TrafficEvent> accidents = ofType(sim, EventType.ACCIDENT);
            Check.equal(2, accidents.size(), "genau zwei Unfälle");
            TrafficEvent collision = accidents.stream().filter(e -> e.cause() == EventCause.COLLISION).findFirst().orElseThrow();
            TrafficEvent random = accidents.stream().filter(e -> e.cause() == EventCause.RANDOM).findFirst().orElseThrow();
            Check.equal(List.of(1, 2), collision.vehicleIds(), "V1 und der unaufmerksame V2");
            Check.contains(collision.title(), "Kollision", "Ursache im Titel");
            Check.contains(random.title(), "Zufallsereignis", "andere Ursache im Titel");
            Check.equal(60L, random.startTick(), "erster gültiger Versuch bei t = 60 s");
            Check.equal(Severity.LIGHT, random.severity(), "vorbereiteter Wert 0,3 → leicht");
            Check.equal(1L, sim.overlapCount(), "ein Kontakt");
            Check.isTrue(sim.repeatedContactDetections() > 0, "der fortbestehende Kontakt wurde mehrfach erkannt …");
            Check.equal(collision.startTick(), sim.contactKey(1, 2).contactStartTick(), "… und führt zur selben Unfall-ID");
            SimulationSnapshot.Stats stats = sim.snapshot().stats();
            Check.equal(1L, stats.collisionAccidents(), "Kennzahl Kollision");
            Check.equal(1L, stats.randomAccidents(), "Kennzahl Zufall");
            Check.isFalse(collision.isActive() || random.isActive(), "beide nach allen Aufgaben geräumt");
            Check.equal(VehicleState.PARKED, sim.vehicle(1).state(), "abtransportiert");
            Check.equal(1, sim.vehicle(1).abortedTrips(), "abgebrochene Fahrt gesondert gezählt");
            Check.equal(1, sim.vehicle(3).completedTrips(), "V3 fährt nach der Freigabe");
        });
        r.add("Regeltreue Fahrweise im selben Ablauf: keine Kollision (Fehler nur im eigenen Szenario)", () -> {
            Scenario error = ScenarioLibrary.collisionErrorScenario();
            List<Scenario.VehicleSpawn> spawns = error.spawns().stream().map(s -> new Scenario.VehicleSpawn(s.type(),
                    DrivingProfile.REGULAR, s.originPlaceId(), s.destinationPlaceId(), s.departureSecond(), s.fixedRoadIds(),
                    s.purpose())).toList();
            Scenario regular = new Scenario("regeltreu", "regeltreu", "", error.network(), error.config().withRandomAccidents(false),
                    error.dayProfile(), null, spawns);
            Simulation sim = regular.createSimulation();
            sim.run(300);
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Check.isTrue(sim.events().all().isEmpty(), "kein Ereignis");
            Check.equal(11L, sim.tripStatistics().completedTrips(), "alle Fahrten enden");
        });
        r.add("S10-Abnahme: Schnee und Glätte ergeben andere Bremswege (gleiche Ausgangsgeschwindigkeit)", () -> {
            double[] snow = brakingDistance(Weather.SNOW);
            double[] ice = brakingDistance(Weather.ICE);
            Check.near(snow[0], ice[0], 1e-12, "gleiche Geschwindigkeit beim Wetterwechsel");
            double v = snow[0];
            Check.isTrue(v > 10.0, "Pkw fährt schnell genug");
            Check.near(v * v / (2 * VehicleType.CAR.emergencyBrakeMps2() * 0.55), snow[1], 0.05, "Schnee: Notbremsung × 0,55");
            Check.near(v * v / (2 * VehicleType.CAR.emergencyBrakeMps2() * 0.30), ice[1], 0.05, "Glätte: Notbremsung × 0,30");
            Check.isTrue(ice[1] > snow[1] + 10.0, "Glätte deutlich länger");
            Check.near(1.65, snow[2], 1e-12, "Betriebsbremsung bei Schnee");
            Check.near(0.90, ice[2], 1e-12, "Betriebsbremsung bei Glätte");
        });
        r.add("Regen: Pkw auf der 50-km/h-Straße fährt höchstens 42,5 km/h; Schätzer rechnet mit Faktor 0,85", () -> {
            Simulation sim = new Simulation(SampleMaps.stopCross(), quiet(), DayProfile.REFERENCE,
                    new WeatherSetup(Weather.RAIN, WeatherMode.MANUAL, List.of()));
            Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "west", null);
            sim.planTrip(v.id(), "ost", 0, 0, "Test", List.of());
            double max = 0;
            for (int t = 0; t < 60 && v.state() == VehicleState.DRIVING || t == 0; t++) {
                sim.step();
                max = Math.max(max, v.speedMps());
            }
            Check.isTrue(max <= Units.kmhToMps(42.5) + 1e-9, "nie schneller als 42,5 km/h");
            Check.isTrue(max > Units.kmhToMps(40.0), "fast erreicht: " + Units.mpsToKmh(max));
            LiveTravelTimeEstimator est = sim.travelTimeEstimator();
            Check.near(0.85, est.weatherFactor(), 1e-12, "Wetterfaktor im Schätzer");
            var road = sim.network().road("W-X");
            Check.near(road.lengthM() / (Units.kmhToMps(50) * 0.85),
                    est.roadSeconds(road, sim.travelerProfile(VehicleType.CAR)), 1e-9, "Kantenzeit bei Regen");
        });
        r.add("Nebel aus dem Wetter: Kamera der Nebenrichtung sieht nur 30 m (Sensorwahrnehmung)", () -> {
            Simulation sim = new Simulation(AdaptiveSimulationTest.cross(), quiet(), DayProfile.REFERENCE,
                    new WeatherSetup(Weather.FOG, WeatherMode.MANUAL, List.of()));
            sim.run(2);
            SignalPlant plant = sim.plants().get("X");
            SensorReading camera = plant.diagnostics().readings().stream()
                    .filter(x -> x.sensor().type() == SensorType.CAMERA).findFirst().orElseThrow();
            Check.near(30.0, camera.rangeM(), 0.0, "Nebelreichweite");
        });
        r.add("S10-Abnahme: Ende der Baustelle hebt die überlagerte Unfallsperre im Lauf nicht auf", () -> {
            Simulation sim = corridor(quiet(), WeatherSetup.clear(), 4, 6);
            sim.scheduleEvent(new PlannedEvent.Accident(30, 1, Severity.LIGHT));
            sim.run(46);
            Vehicle v1 = sim.vehicle(1);
            Check.equal(VehicleState.OUT_OF_SERVICE, v1.state(), "V1 steht nach dem Unfall");
            String lane = v1.segmentId();
            double at = v1.frontPositionM() - 1.0;
            sim.activateNow(new PlannedEvent.Construction(0, lane, Math.max(0, at - 30), at + 30, 60, 20));
            TrafficEvent accident = ofType(sim, EventType.ACCIDENT).get(0);
            TrafficEvent construction = ofType(sim, EventType.CONSTRUCTION).get(0);
            Check.equal(List.of(accident.id(), construction.id()), sim.events().blockingEventsAt(lane, at), "zwei Gründe");
            sim.run(65);
            Check.isFalse(construction.isActive(), "Baustelle zum Endtermin beendet");
            Check.isTrue(accident.isActive(), "Unfall noch offen");
            Check.isTrue(sim.events().blockedAt(lane, at), "Unfallsperre bleibt bestehen");
            Check.equal(List.of(accident.id()), sim.events().blockingEventsAt(lane, at), "nur noch der Unfall sperrt");
            Check.isTrue(logContains(sim, "weiter betroffen durch " + accident.id()), "Protokoll nennt den verbleibenden Grund");
            sim.run(200);
            Check.isFalse(accident.isActive(), "Unfall nach Absichern und Räumen geräumt");
            Check.isFalse(sim.events().hasRestrictions(lane), "Spur frei");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Check.equal(3L, sim.tripStatistics().completedTrips(), "die übrigen Fahrten enden");
        });
        r.add("Panne auf zweispuriger Strecke: Vorbeifahrt links, Räumen 60 s ab Ankunft des Abschleppers, danach frei", () -> {
            Simulation sim = corridor(quiet(), WeatherSetup.clear(), 3, 4);
            sim.scheduleEvent(new PlannedEvent.Breakdown(36, 1));
            sim.run(40);
            TrafficEvent breakdown = ofType(sim, EventType.BREAKDOWN).get(0);
            Check.equal(EventCause.SCHEDULED, breakdown.cause(), "Ursache Szenario");
            sim.run(20);
            Vehicle v1 = sim.vehicle(1);
            Check.equal(VehicleState.OUT_OF_SERVICE, v1.state(), "außer Betrieb");
            String lane = v1.segmentId();
            Check.isTrue(sim.events().blockedAt(lane, v1.frontPositionM() - 1), "Spur gesperrt");
            sim.run(200);
            Check.isFalse(breakdown.isActive(), "geräumt");
            long cleared = breakdown.endTick();
            de.verkehrssimulation.events.Mission mission = sim.emergency().mission(breakdown.id());
            long towArrival = mission.assignment(de.verkehrssimulation.events.ServiceRole.TOW).arrivalTick();
            Check.equal(towArrival, breakdown.tasks().startOf(de.verkehrssimulation.events.TaskKind.CLEAR),
                    "Räumen beginnt mit der Ankunft des Abschleppfahrzeugs");
            Check.equal(towArrival + 60, cleared, "Räumen dauert 60 s");
            Check.isFalse(sim.events().hasRestrictions(lane), "Spur wieder frei");
            sim.run(300);
            Check.equal(VehicleState.PARKED, v1.state(), "überführt");
            Check.equal("betriebshof-u", v1.currentPlaceId(), "mit dem Abschleppfahrzeug zum Betriebshof");
            Check.isTrue(sim.laneChangeCount() >= 1, "Vorbeifahrt per Spurwechsel");
            Check.isTrue(sim.vehicle(2).completedTrips() == 1 && sim.vehicle(3).completedTrips() == 1,
                    "V2 und V3 fahren an der Pannenstelle vorbei und kommen an");
            Check.equal(1L, sim.tripStatistics().cancelledTrips(), "unterbrochene Fahrt");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Vehicle late = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "west", null);
            sim.planTrip(late.id(), "ost", sim.clock().tick(), 0, "später", List.of());
            sim.run(150);
            Check.equal(1, late.completedTrips(), "frei gewordene Spur wird normal befahren");
        });
        r.add("Sperrung im Modus „Umleiten“: jede legale Ersatzroute ohne Ersparnisschwelle, Nachweis mit Auslöser", () -> {
            Simulation sim = corridor(quiet(), WeatherSetup.clear(), 2, 6);
            sim.scheduleEvent(new PlannedEvent.Closure(12, "A-O", 300));
            sim.run(250);
            RerouteRecord record = sim.rerouteRecords().get(0);
            Check.isTrue(record.decision().closure(), "Sperrung statt Stau");
            Check.contains(record.trigger(), "A-O", "Auslöser");
            Check.equal("W", record.switchNodeId(), "Wechsel am Abzweig W");
            Check.equal(List.of("Q-W", "W-U", "U-V", "V-O"), record.roadIds(), "Umleitung über U und V");
            Check.contains(record.describe(), "ohne Ersparnisschwelle", "Text");
            Check.equal(2L, sim.tripStatistics().completedTrips(), "beide vor dem Ende der Sperrung angekommen");
        });
        r.add("Sperrung im Modus „Warten“: Halt vor der Sperre, Weiterfahrt nach der Freigabe", () -> {
            Simulation sim = corridor(quiet().withClosureStrategy(ClosureStrategy.WAIT), WeatherSetup.clear(), 2, 6);
            sim.scheduleEvent(new PlannedEvent.Closure(12, "A-O", 300));
            sim.run(200);
            Vehicle v1 = sim.vehicle(1);
            Check.equal(VehicleState.DRIVING, v1.state(), "wartet");
            Check.equal(de.verkehrssimulation.vehicle.WaitReason.ROAD_CLOSED, v1.waitReason(), "Wartegrund Sperrung");
            Check.contains(sim.snapshot().vehicle(1).incidentText(), "wartet seit", "Detailtext");
            Check.isTrue(sim.rerouteRecords().isEmpty(), "keine Umleitung");
            sim.run(200);
            Check.isTrue(v1.arrivalTick() > 312, "Ankunft nach der Freigabe");
            Check.isTrue(logContains(sim, "Weg wieder frei"), "Wiederaufnahme protokolliert");
        });
        r.add("Manuelle Sperre ohne Endzeit bleibt eigener Grund; Freigabe nur für genau diesen Grund", () -> {
            Simulation sim = corridor(quiet(), WeatherSetup.clear(), 0, 0);
            sim.submit(new SandboxCommands.CloseRoad("A-O"));
            sim.scheduleEvent(new PlannedEvent.Closure(5, "A-O", 50));
            sim.run(60);
            TrafficEvent manual = sim.events().all().get(0);
            TrafficEvent timed = sim.events().all().get(1);
            Check.equal(EventCause.MANUAL, manual.cause(), "manuell gesetzt");
            Check.isFalse(timed.isActive(), "befristete Sperre beendet");
            Check.isFalse(sim.events().roadUsable(sim.network().road("A-O"), AccessClass.CAR), "manuelle Sperre bleibt");
            sim.submit(new SandboxCommands.ReleaseClosure(timed.id()));
            sim.step();
            Check.isTrue(logContains(sim, "abgewiesen: " + timed.id() + " ist bereits beendet"), "falscher Grund abgewiesen");
            sim.submit(new SandboxCommands.ReleaseClosure(manual.id()));
            sim.step();
            Check.isFalse(manual.isActive(), "Freigabebefehl für genau diesen Grund");
            Check.isTrue(sim.events().roadUsable(sim.network().road("A-O"), AccessClass.CAR), "wieder befahrbar");
        });
        r.add("Ampelausfall als Ereignis: 120 s Rückfallbetrieb, danach geordneter Wiederanlauf, konfliktfrei", () -> {
            Simulation sim = new Simulation(AdaptiveSimulationTest.cross(), quiet());
            for (int i = 0; i < 20; i++) {
                Vehicle v = sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, i % 2 == 0 ? "p-N" : "p-W", null);
                sim.planTrip(v.id(), i % 2 == 0 ? "p-S" : "p-O", 6L * i, 0, "Test", List.of());
            }
            sim.scheduleEvent(new PlannedEvent.SignalFailure(30, "X", 120));
            sim.run(40);
            Check.isTrue(sim.plants().get("X").operation() != SignalPlant.Operation.NORMAL, "Anlage außer Betrieb");
            TrafficEvent failure = ofType(sim, EventType.SIGNAL_FAILURE).get(0);
            Check.equal(150L, failure.plannedEndTick(), "Endtermin");
            sim.run(115);
            Check.isFalse(failure.isActive(), "Ereignis beendet");
            sim.run(60);
            Check.equal(SignalPlant.Operation.NORMAL, sim.plants().get("X").operation(), "wieder in Betrieb");
            sim.run(200);
            Check.equal(0L, sim.overlapCount(), "konfliktfrei");
            Check.equal(20L, sim.tripStatistics().completedTrips(), "alle Fahrten enden");
        });
        r.add("Hohe Nachfrage: zusätzliche Fahrten im Fenster; belegte Fahrzeuge verzögern Starts sichtbar", () -> {
            Simulation sim = corridor(quiet(), WeatherSetup.clear(), 0, 0);
            sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "west", null);
            sim.addVehicle(VehicleType.CAR, DrivingProfile.REGULAR, "west", null);
            sim.scheduleEvent(new PlannedEvent.HighDemand(10, "halle", 5, 600, 30));
            sim.run(620);
            TrafficEvent demand = ofType(sim, EventType.HIGH_DEMAND).get(0);
            Check.isFalse(demand.isActive(), "Fenster beendet");
            Check.contains(demand.status(), "5/5 Fahrten", "alle Anforderungen bedient");
            Check.isTrue(logContains(sim, "verzögert um"), "verzögerte Starts gekennzeichnet");
            Check.isFalse(demand.status().contains(" 0 verzögert"), "mindestens eine Verzögerung");
            sim.run(400);
            Check.equal(10L, sim.tripStatistics().completedTrips(), "Hin- und Rückfahrten laufen regulär zu Ende");
        });
        r.add("Kandidatensuche schließt gesperrte Straßen aus; ohne Ersatz ist das Ziel unerreichbar", () -> {
            RoadNetwork n = SampleMaps.incidentCorridor();
            EventManager m = new EventManager();
            DijkstraRoutePlanner planner = new DijkstraRoutePlanner(new LiveTravelTimeEstimator(LiveTravelTimeEstimator.FREE_FLOW), m);
            TravelerProfile car = new TravelerProfile(AccessClass.CAR, VehicleType.CAR.maxSpeedMps(), true);
            Check.equal(List.of("Q-W", "W-A", "A-O"), ((RouteResult.Found) planner.plan(n, "Q", "O", car)).route().roadIds(), "frei");
            TrafficEvent e = m.open(new EventManager.Spec(EventType.CLOSURE, EventCause.MANUAL, null, "A-O", "A-O", null, null, -1,
                    de.verkehrssimulation.events.EndCondition.MANUAL_RELEASE, "", List.of()), 0);
            m.restrict(e, de.verkehrssimulation.events.LaneRestriction.block(e.id(), "A-O-0", 0, 10));
            Check.equal(List.of("Q-W", "W-U", "U-V", "V-O"), ((RouteResult.Found) planner.plan(n, "Q", "O", car)).route().roadIds(),
                    "gesperrte Straße ausgeschlossen");
            m.restrict(e, de.verkehrssimulation.events.LaneRestriction.block(e.id(), "V-O-0", 0, 10));
            Check.isTrue(planner.plan(n, "Q", "O", car) instanceof RouteResult.Unreachable, "kein Ersatzweg");
        });
    }
}
