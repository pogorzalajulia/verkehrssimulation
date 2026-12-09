package de.verkehrssimulation.experiment;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.map.ReferenceCityMap;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.AccidentDraws;
import de.verkehrssimulation.simulation.DayProfile;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Baut den gemeinsamen vorbereiteten Start eines Vergleichspaares (S15, Abschnitt 9.2 Nr. 3 und 9.3). Netz, Startzeit,
 * Messfenster, Flotte, Fahrtenplan, Fußgängeranforderungen, Wetterplan und externe Störungen hängen nur von Versuch und
 * Startwert ab; die Ampelsteuerung (alle Anlagen fest bzw. alle adaptiv, keine Überschreibungen) ist der einzige
 * Unterschied. Beide Läufe beginnen als unabhängige Kopien desselben Szenarios ({@link Scenario#createSimulation()}).
 *
 * <p><b>Fahrtenplan.</b> Ein eigener Zufallsstrom (Startwert + {@value ExperimentPlan#DEMAND_STREAM_OFFSET}) zieht vor beiden
 * Läufen die Abstände der Durchfahrtsanforderungen. Anforderung k führt durch die Vergleichskreuzung A3: in die
 * Nebenrichtung (Lindenstraße B2 ↔ Büroviertel C1), wenn {@code k mod n = n − 1}, sonst in die Hauptrichtung
 * (Einfahrt West A2 ↔ Einfahrt Ost A4). Die Fahrzeuge einer Richtung übernehmen die Anforderungen reihum und pendeln
 * zwischen ihren beiden Zielen mit {@value ExperimentPlan#STAY_S} s Aufenthalt. Eine Anforderung ist der früheste
 * Abfahrtszeitpunkt; ist das Fahrzeug noch unterwegs, beginnt die Fahrt nach seinem Aufenthalt. Die Zahl tatsächlicher
 * Durchfahrten ergibt sich erst aus dem Lauf.</p>
 */
public final class ComparisonScenarios {

    static final String WEST = "einfahrt-west";
    static final String EAST = "einfahrt-ost";
    static final String NORTH = "wohnhof-lindenstrasse";
    static final String SOUTH = "buero-zentrum";
    /** Geplante Sperrung im Versuch „Baustelle“: Hauptachse West → A3, Umleitung über B1–B2. */
    public static final String CLOSED_ROAD = "A2-A3";
    /** Unfallort im Versuch „Wetter und Einsatz“: Hauptachse Ost → A3, 60 m hinter A4. */
    public static final String ACCIDENT_ROAD = "A4-A3";

    private ComparisonScenarios() {
    }

    /** Szenario für Versuch, Startwert und Ampelsteuerung. */
    public static Scenario build(Experiment experiment, long seed, SignalMode mode) {
        RoadNetwork network = ReferenceCityMap.build();
        SimulationConfig config = SimulationConfig.defaults().withSeed(seed).withStartSecondOfDay(ExperimentPlan.START_SECOND_OF_DAY)
                .withSignalMode(mode).withRandomAccidents(experiment.randomAccidents()).withAccidentDraws(AccidentDraws.PREPARED);
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        List<Integer> mainGroup = new ArrayList<>();
        List<Integer> sideGroup = new ArrayList<>();
        List<Integer> bikes = new ArrayList<>();
        boolean low = experiment == Experiment.LOW_TRAFFIC;
        // Referenzmischung (Abschnitt 5.2): 30 → 15 Pkw, 3 Lkw, 2 Motorräder, 2 Busse, 1 Straßenbahn, 3 Fahrräder, 4 Einsatz;
        // 15 → 6 Pkw, 1 Lkw, 1 Motorrad, 1 Bus, 1 Straßenbahn, 1 Fahrrad, 4 Einsatz.
        List<VehicleType> main = low ? List.of(VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.MOTORCYCLE)
                : List.of(VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.CAR,
                VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.TRUCK,
                VehicleType.TRUCK, VehicleType.MOTORCYCLE, VehicleType.MOTORCYCLE);
        List<VehicleType> side = low ? List.of(VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.TRUCK)
                : List.of(VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.CAR, VehicleType.TRUCK);
        for (int i = 0; i < main.size(); i++) {
            spawns.add(Scenario.VehicleSpawn.stationed(main.get(i), i % 2 == 0 ? WEST : EAST));
            mainGroup.add(spawns.size());
        }
        for (int i = 0; i < side.size(); i++) {
            spawns.add(Scenario.VehicleSpawn.stationed(side.get(i), i % 2 == 0 ? NORTH : SOUTH));
            sideGroup.add(spawns.size());
        }
        int busCount = low ? 1 : 2;
        for (int i = 0; i < busCount; i++) {
            spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.BUS, ReferenceCityMap.BUS_TERMINUS));
        }
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.TRAM, ReferenceCityMap.TRAM_TERMINUS));
        int bikeCount = low ? 1 : 3;
        for (int i = 0; i < bikeCount; i++) {
            spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.BICYCLE, i % 2 == 0 ? "wohnhof-birkenweg" : "wohnhof-ahornweg"));
            bikes.add(spawns.size());
        }
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.POLICE, "polizeiwache"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.AMBULANCE, "rettungswache"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.FIRE_ENGINE, "feuerwache"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.TOW_TRUCK, "betriebshof"));
        if (spawns.size() != experiment.fleetSize()) {
            throw new IllegalStateException("Versuchsflotte hat " + spawns.size() + " statt " + experiment.fleetSize() + " Fahrzeuge");
        }

        Demand demand = demand(experiment, seed, mainGroup, sideGroup, bikes);
        WeatherSetup weather = experiment == Experiment.WEATHER_EMERGENCY
                ? WeatherSetup.plan(Weather.CLEAR, 1200L, Weather.FOG) : WeatherSetup.clear();
        List<PlannedEvent> events = new ArrayList<>();
        if (experiment == Experiment.CONSTRUCTION) {
            events.add(new PlannedEvent.Closure(1500, CLOSED_ROAD, 900));
        }
        if (experiment == Experiment.WEATHER_EMERGENCY) {
            events.add(new PlannedEvent.AccidentOnRoad(1800, ACCIDENT_ROAD, 60.0, Severity.MEDIUM));
        }
        String modeText = mode == SignalMode.FIXED ? "fest" : "adaptiv";
        String description = experiment.label() + ", Startwert " + seed + ", Ampeln " + modeText + " (alle Anlagen, keine "
                + "Überschreibung). Startzustand: Referenzstadt 06:00, " + spawns.size() + " Fahrzeuge abgestellt, Messfenster "
                + "06:10–07:10. Fahrtenplan: " + demand.summary() + ". Störungsmodus: "
                + (experiment.randomAccidents() ? "Zufallsunfälle aktiv (vorbereitete Werte je Straße und Versuchszeit)"
                : "Zufallsunfälle aus, keine regelwidrigen Fahrweisen")
                + (experiment == Experiment.CONSTRUCTION ? "; Sperrung " + CLOSED_ROAD + " 06:25–06:40" : "")
                + (experiment == Experiment.WEATHER_EMERGENCY ? "; Nebel ab 06:20, Unfall (mittel) auf " + ACCIDENT_ROAD
                + " ab 06:30" : "") + ".";
        return new Scenario("vergleich-" + experiment.key() + "-" + seed,
                "Vergleich " + experiment.label() + " · Startwert " + seed + " · Ampeln " + modeText, description, network, config,
                DayProfile.REFERENCE, null, spawns, weather, events, List.of(), new WalkingSetup(low ? 4 : 12, List.of()),
                demand.trips(), new Scenario.MeasurementWindow(ExperimentPlan.WARMUP_S, ExperimentPlan.END_TICK));
    }

    /** Fahrtenplan und Kurzbeschreibung. */
    record Demand(List<Scenario.TripSpec> trips, int mainRequests, int sideRequests, int bikeTrips) {
        String summary() {
            return mainRequests + sideRequests + " Durchfahrtsanforderungen an " + ExperimentPlan.FOCUS_INTERSECTION + " ("
                    + mainRequests + " Haupt-, " + sideRequests + " Nebenrichtung), " + bikeTrips + " Radfahrten, Aufenthalt "
                    + ExperimentPlan.STAY_S + " s";
        }
    }

    static Demand demand(Experiment experiment, long seed, List<Integer> mainGroup, List<Integer> sideGroup, List<Integer> bikes) {
        Random random = new Random(seed + ExperimentPlan.DEMAND_STREAM_OFFSET);
        List<Scenario.TripSpec> trips = new ArrayList<>();
        int[] mainTrips = new int[mainGroup.size()];
        int[] sideTrips = new int[sideGroup.size()];
        int mainNext = 0;
        int sideNext = 0;
        int mainCount = 0;
        int sideCount = 0;
        long t = 0;
        for (int k = 0; ; k++) {
            t += experiment.minGapS() + (long) Math.floor(random.nextDouble() * (experiment.maxGapS() - experiment.minGapS() + 1));
            if (t >= ExperimentPlan.END_TICK) {
                break;
            }
            boolean sideRequest = k % experiment.patternLength() == experiment.patternLength() - 1;
            if (sideRequest) {
                int idx = sideNext++ % sideGroup.size();
                boolean startsNorth = idx % 2 == 0;
                boolean toSouth = (sideTrips[idx]++ % 2 == 0) == startsNorth;
                trips.add(new Scenario.TripSpec(sideGroup.get(idx), toSouth ? SOUTH : NORTH, t, ExperimentPlan.STAY_S,
                        "Versuch Nebenrichtung"));
                sideCount++;
            } else {
                int idx = mainNext++ % mainGroup.size();
                boolean startsWest = idx % 2 == 0;
                boolean toEast = (mainTrips[idx]++ % 2 == 0) == startsWest;
                trips.add(new Scenario.TripSpec(mainGroup.get(idx), toEast ? EAST : WEST, t, ExperimentPlan.STAY_S,
                        "Versuch Hauptrichtung"));
                mainCount++;
            }
        }
        int bikeTrips = 0;
        for (int i = 0; i < bikes.size(); i++) {
            boolean startsBirkenweg = i % 2 == 0;
            for (int j = 0; j * 600L + 120L + i * 90L < ExperimentPlan.END_TICK; j++) {
                boolean toAhorn = (j % 2 == 0) == startsBirkenweg;
                trips.add(new Scenario.TripSpec(bikes.get(i), toAhorn ? "wohnhof-ahornweg" : "wohnhof-birkenweg", j * 600L + 120L + i * 90L,
                        ExperimentPlan.STAY_S, "Radfahrt (nicht über " + ExperimentPlan.FOCUS_INTERSECTION + ")"));
                bikeTrips++;
            }
        }
        return new Demand(trips, mainCount, sideCount, bikeTrips);
    }
}
