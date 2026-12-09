package de.verkehrssimulation.storage;

import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.DayProfile;
import de.verkehrssimulation.simulation.FleetConfig;
import de.verkehrssimulation.simulation.SandboxCommands;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.SimulationCommand;
import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.List;

/**
 * Szenario (Startaufstellung samt wirksamer Konfiguration) und Bedienbefehle als JSON (S14). Die Felder entsprechen
 * den Bestandteilen der Fachdaten ({@link RecordMapper}); jeder Wert läuft beim Lesen durch dieselbe Prüfung wie
 * beim Bau im Programm – etwa der zulässige Bereich der Subschritte oder des Hörabstands. Die Karte ist eingebettet
 * ({@code scenario.map}) und wird wie eine Kartendatei geprüft.
 */
public final class ScenarioCodec {

    /** Erlaubte Bedienbefehle in Zustandsdateien: die Sandbox-Befehle der Oberfläche. */
    public static final List<Class<?>> COMMANDS = commandTypes();
    static final RecordMapper MAPPER = new RecordMapper().variants(SimulationCommand.class, COMMANDS)
            .variantField(SimulationCommand.class, "command").variantField(PlannedEvent.class, "event");

    private ScenarioCodec() {
    }

    private static List<Class<?>> commandTypes() {
        List<Class<?>> out = new ArrayList<>();
        for (Class<?> c : SandboxCommands.class.getDeclaredClasses()) {
            if (c.isRecord() && SimulationCommand.class.isAssignableFrom(c)) {
                out.add(c);
            }
        }
        out.sort(java.util.Comparator.comparing(Class::getSimpleName));
        return List.copyOf(out);
    }

    public static JsonValue.Obj toJson(Scenario s) {
        return JsonValue.object()
                .put("id", s.id())
                .put("name", s.name())
                .put("description", s.description())
                .put("map", MapCodec.toJson(s.network()))
                .put("config", MAPPER.write(s.config(), SimulationConfig.class))
                .put("dayProfile", MAPPER.write(s.dayProfile(), DayProfile.class))
                .put("fleet", MAPPER.write(s.fleet(), FleetConfig.class))
                .put("spawns", MAPPER.write(s.spawns(), MapCodec.listOf(Scenario.VehicleSpawn.class)))
                .put("weather", MAPPER.write(s.weather(), WeatherSetup.class))
                .put("events", MAPPER.write(s.events(), MapCodec.listOf(PlannedEvent.class)))
                .put("preparedAccidentValues", MAPPER.write(s.preparedAccidentValues(), MapCodec.listOf(Double.class)))
                .put("walking", MAPPER.write(s.walking(), WalkingSetup.class))
                .put("trips", MAPPER.write(s.trips(), MapCodec.listOf(Scenario.TripSpec.class)))
                .put("window", MAPPER.write(s.window(), Scenario.MeasurementWindow.class))
                .build();
    }

    @SuppressWarnings("unchecked")
    public static Scenario read(JsonValue value, String path) throws StorageException {
        Fields f = Fields.of(value, path);
        String id = f.id("id");
        String name = f.string("name");
        String description = f.optString("description");
        RoadNetwork network = MapCodec.read(f.raw("map"), f.path("map"));
        SimulationConfig config = (SimulationConfig) MAPPER.read(f.raw("config"), SimulationConfig.class, f.path("config"));
        DayProfile day = (DayProfile) MAPPER.read(f.raw("dayProfile"), DayProfile.class, f.path("dayProfile"));
        FleetConfig fleet = (FleetConfig) MAPPER.read(f.raw("fleet"), FleetConfig.class, f.path("fleet"));
        List<Scenario.VehicleSpawn> spawns = (List<Scenario.VehicleSpawn>) MAPPER.read(f.raw("spawns"),
                MapCodec.listOf(Scenario.VehicleSpawn.class), f.path("spawns"));
        WeatherSetup weather = (WeatherSetup) MAPPER.read(f.raw("weather"), WeatherSetup.class, f.path("weather"));
        List<PlannedEvent> events = (List<PlannedEvent>) MAPPER.read(f.raw("events"), MapCodec.listOf(PlannedEvent.class), f.path("events"));
        List<Double> prepared = (List<Double>) MAPPER.read(f.raw("preparedAccidentValues"), MapCodec.listOf(Double.class),
                f.path("preparedAccidentValues"));
        WalkingSetup walking = (WalkingSetup) MAPPER.read(f.raw("walking"), WalkingSetup.class, f.path("walking"));
        List<Scenario.TripSpec> trips = f.has("trips") ? (List<Scenario.TripSpec>) MAPPER.read(f.raw("trips"),
                MapCodec.listOf(Scenario.TripSpec.class), f.path("trips")) : List.of();
        Scenario.MeasurementWindow window = f.has("window")
                ? (Scenario.MeasurementWindow) MAPPER.read(f.raw("window"), Scenario.MeasurementWindow.class, f.path("window")) : null;
        f.done();
        try {
            return new Scenario(id, name, description, network, config, day, fleet, spawns, weather, events, prepared, walking, trips,
                    window);
        } catch (IllegalArgumentException ex) {
            throw Fields.content(path, ex.getMessage());
        }
    }

    /** Befehl mit Variantenfeld {@code command}, z. B. {@code {"command": "CloseRoad", "roadId": "A3-A4"}}. */
    public static JsonValue commandToJson(SimulationCommand command) throws StorageException {
        if (!COMMANDS.contains(command.getClass())) {
            throw new StorageException(StorageException.Kind.CONTENT, null, null, "Befehl „" + command.description()
                    + "“ ist kein speicherbarer Bedienbefehl (nur Sandbox-Befehle lassen sich speichern)");
        }
        return MAPPER.write(command, SimulationCommand.class);
    }

    public static SimulationCommand readCommand(JsonValue value, String path) throws StorageException {
        return (SimulationCommand) MAPPER.read(value, SimulationCommand.class, path);
    }
}
