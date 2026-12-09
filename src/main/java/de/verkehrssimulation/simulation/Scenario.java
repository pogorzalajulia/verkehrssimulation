package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.List;

/**
 * Benannte, wiederholbare Startaufstellung: Karte, Konfiguration, Tagesprofil, Flotte, Wetter und
 * vorgegebene Ereignisse. Die Flotte entsteht entweder aus einer {@link FleetConfig} (Mischung,
 * Standorte, Tagesabläufe) oder aus einer ausdrücklich gespeicherten Liste (M3-Aufstellung,
 * Testfälle). {@link #createSimulation()} erzeugt bei jedem Aufruf einen frischen, unabhängigen Lauf.
 *
 * @param weather Wettermodus des Szenarios (Standard: manuell klar, Abschnitt 6.6.1)
 * @param events  vorgegebene Ereignisse mit Zeitpunkt seit Laufbeginn (ab S10)
 * @param preparedAccidentValues vorbereitete Werte aus [0, 1) für die ersten gültigen Zufallsversuche
 *                (je Versuch u, Fahrzeugwahl, Schwere), danach der Ereignis-Zufallsstrom; nur für
 *                Vorführ- und Abnahmeszenarien, sonst leer
 * @param walking Fußverkehr (S12); {@code null} = Grundmenge aus der Flottenvorgabe ohne zusätzliche Starts
 * @param trips   weitere ausdrücklich geplante Fahrten (Fahrtenplan eines Versuchs, S15); leer = keine
 * @param window  vorgesehenes Messfenster des Szenarios (Versuche, S15) oder {@code null}
 */
public record Scenario(String id, String name, String description, RoadNetwork network,
                       SimulationConfig config, DayProfile dayProfile, FleetConfig fleet, List<VehicleSpawn> spawns,
                       WeatherSetup weather, List<PlannedEvent> events, List<Double> preparedAccidentValues,
                       WalkingSetup walking, List<TripSpec> trips, MeasurementWindow window) {

    /**
     * Weitere geplante Fahrt eines Fahrzeugs (Fahrtenplan eines Versuchs). Fahrten eines Fahrzeugs folgen in der
     * angegebenen Reihenfolge; eine Fahrt beginnt frühestens zur Anforderungszeit und nach dem Aufenthalt der vorigen.
     *
     * @param vehicleId          ID des Fahrzeugs (Reihenfolge der Aufstellung, beginnend bei 1)
     * @param departureSecond    Anforderungszeit in Sekunden seit Laufbeginn
     * @param stayAfterArrivalS  Aufenthalt am Ziel nach der Ankunft in s
     */
    public record TripSpec(int vehicleId, String destinationPlaceId, long departureSecond, long stayAfterArrivalS, String purpose) {
        public TripSpec {
            if (vehicleId < 1 || departureSecond < 0 || stayAfterArrivalS < 0) {
                throw new IllegalArgumentException("Fahrtenplan: ungültige Fahrt für V" + vehicleId + " bei " + departureSecond + " s.");
            }
            de.verkehrssimulation.common.Require.id(destinationPlaceId, "Ziel der geplanten Fahrt");
        }
    }

    /**
     * Messfenster [fromTick, toTick) eines Versuchs, z. B. Aufwärmzeit 600 s und 3.600 s Messung.
     */
    public record MeasurementWindow(long fromTick, long toTick) {
        public MeasurementWindow {
            if (fromTick < 0 || toTick <= fromTick) {
                throw new IllegalArgumentException("Messfenster [" + fromTick + ", " + toTick + ") ist leer.");
            }
        }
    }

    /**
     * Ein ausdrücklich gesetztes Fahrzeug mit seiner ersten Fahrt.
     *
     * @param originPlaceId   Startort (Abstellplatz)
     * @param departureSecond Abfahrt in Sekunden seit Laufbeginn
     * @param fixedRoadIds    feste Teststrecke oder leer für eine berechnete Route
     */
    public record VehicleSpawn(VehicleType type, DrivingProfile profile, String originPlaceId,
                               String destinationPlaceId, long departureSecond, List<String> fixedRoadIds,
                               String purpose) {
        public VehicleSpawn {
            fixedRoadIds = fixedRoadIds == null ? List.of() : List.copyOf(fixedRoadIds);
        }

        /** Fahrzeug ohne eigene Fahrt, z. B. ein Einsatzfahrzeug an seiner Wache (S11). */
        public static VehicleSpawn stationed(VehicleType type, String placeId) {
            return new VehicleSpawn(type, DrivingProfile.REGULAR, placeId, null, 0, List.of(), "Bereitschaft");
        }
    }

    public Scenario {
        spawns = spawns == null ? List.of() : List.copyOf(spawns);
        weather = weather == null ? WeatherSetup.clear() : weather;
        events = events == null ? List.of() : List.copyOf(events);
        preparedAccidentValues = preparedAccidentValues == null ? List.of() : List.copyOf(preparedAccidentValues);
        if (walking == null) {
            walking = fleet == null ? WalkingSetup.none() : new WalkingSetup(fleet.pedestrians(), List.of());
        }
        trips = trips == null ? List.of() : List.copyOf(trips);
    }

    /** Szenario ohne Versuchsfahrtenplan und ohne Messfenster (bis S14 übliche Form). */
    public Scenario(String id, String name, String description, RoadNetwork network, SimulationConfig config,
                    DayProfile dayProfile, FleetConfig fleet, List<VehicleSpawn> spawns, WeatherSetup weather,
                    List<PlannedEvent> events, List<Double> preparedAccidentValues, WalkingSetup walking) {
        this(id, name, description, network, config, dayProfile, fleet, spawns, weather, events, preparedAccidentValues, walking,
                List.of(), null);
    }

    /** Szenario ohne eigene Fußverkehrsvorgabe (bis S11 übliche Form). */
    public Scenario(String id, String name, String description, RoadNetwork network, SimulationConfig config,
                    DayProfile dayProfile, FleetConfig fleet, List<VehicleSpawn> spawns, WeatherSetup weather,
                    List<PlannedEvent> events, List<Double> preparedAccidentValues) {
        this(id, name, description, network, config, dayProfile, fleet, spawns, weather, events, preparedAccidentValues, null);
    }

    /** Szenario ohne Ereignisse bei klarem Wetter (bis S09 übliche Form). */
    public Scenario(String id, String name, String description, RoadNetwork network, SimulationConfig config,
                    DayProfile dayProfile, FleetConfig fleet, List<VehicleSpawn> spawns) {
        this(id, name, description, network, config, dayProfile, fleet, spawns, WeatherSetup.clear(), List.of(), List.of(), null);
    }

    /** Dasselbe Szenario mit anderem Wetter und anderen Ereignissen (z. B. für Vergleichsläufe). */
    public Scenario withWeatherAndEvents(WeatherSetup newWeather, List<PlannedEvent> newEvents) {
        return new Scenario(id, name, description, network, config, dayProfile, fleet, spawns, newWeather, newEvents,
                preparedAccidentValues, walking, trips, window);
    }

    /** Dasselbe Szenario mit anderer Laufkonfiguration (Laufeinstellungen, S13). */
    public Scenario withConfig(SimulationConfig newConfig) {
        return new Scenario(id, name, description, network, newConfig, dayProfile, fleet, spawns, weather, events,
                preparedAccidentValues, walking, trips, window);
    }

    /** Dasselbe Szenario mit anderer Flottenvorgabe; die Fußgängergrundmenge folgt der Vorgabe (S13). */
    public Scenario withFleet(FleetConfig newFleet) {
        WalkingSetup w = newFleet == null ? walking : new WalkingSetup(newFleet.pedestrians(), walking.extra());
        return new Scenario(id, name, description, network, config, dayProfile, newFleet, spawns, weather, events,
                preparedAccidentValues, w, trips, window);
    }

    /** Dasselbe Szenario mit anderem Fußverkehr. */
    public Scenario withWalking(WalkingSetup newWalking) {
        return new Scenario(id, name, description, network, config, dayProfile, fleet, spawns, weather, events,
                preparedAccidentValues, newWalking, trips, window);
    }

    /**
     * Fingerabdruck der Ausgangslage (S15): SHA-256 über Karte (Bauangaben und Revision), alle Laufparameter außer dem
     * Ampelmodus, Tagesprofil, Flotte, Aufstellung, Fahrtenplan, Wetter, vorgegebene Ereignisse, vorbereitete Werte,
     * Fußverkehr und Messfenster. Zwei Läufe eines Vergleichspaares haben denselben Fingerabdruck genau dann, wenn sie
     * sich nur in der Ampelsteuerung unterscheiden. Name und Beschreibung zählen nicht.
     */
    public String startFingerprint() {
        SimulationConfig neutral = config.withSignalMode(de.verkehrssimulation.traffic.SignalMode.FIXED);
        for (String node : config.signalOverrides().keySet()) {
            neutral = neutral.withSignalOverride(node, null);
        }
        String canonical = String.join("\n", network.id(), Integer.toString(network.revision()), network.source().toString(),
                neutral.toString(), dayProfile.toString(), String.valueOf(fleet), spawns.toString(), weather.toString(),
                events.toString(), preparedAccidentValues.toString(), walking.toString(), trips.toString(), String.valueOf(window));
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 fehlt in der Laufzeitumgebung", e);
        }
    }

    public Simulation createSimulation() {
        return createSimulation(config);
    }

    public Simulation createSimulation(SimulationConfig overrideConfig) {
        Simulation simulation = new Simulation(network, overrideConfig, dayProfile, weather);
        simulation.setOrigin(withConfig(overrideConfig));
        if (fleet != null) {
            simulation.populateFleet(fleet);
        }
        for (VehicleSpawn spawn : spawns) {
            Vehicle v = simulation.addVehicle(spawn.type(), spawn.profile(), spawn.originPlaceId(), null);
            if (spawn.destinationPlaceId() != null) {
                simulation.planTrip(v.id(), spawn.destinationPlaceId(), spawn.departureSecond(), 0, spawn.purpose(),
                        spawn.fixedRoadIds());
            }
        }
        for (TripSpec trip : trips) {
            simulation.planTrip(trip.vehicleId(), trip.destinationPlaceId(), trip.departureSecond(), trip.stayAfterArrivalS(),
                    trip.purpose(), List.of());
        }
        for (PlannedEvent event : events) {
            simulation.scheduleEvent(event);
        }
        simulation.configureWalking(walking);
        if (!preparedAccidentValues.isEmpty()) {
            double[] values = new double[preparedAccidentValues.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = preparedAccidentValues.get(i);
            }
            simulation.prepareAccidentValues(values);
        }
        simulation.publishInitialState();
        return simulation;
    }
}
