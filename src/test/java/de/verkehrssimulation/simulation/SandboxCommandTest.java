package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.events.EventCause;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.List;

/**
 * S16 (Vollständigkeitsabgleich, Katalog E4–E8, Interviewpunkte 36, 69): Sandbox-Befehle, die bisher nur über die
 * Oberfläche geprüft wurden, wirken über denselben Befehlsweg wie die Bedienung – an der nächsten Tickgrenze, mit Eintrag
 * im Protokoll und als Ereignis mit Ursache „manuell“.
 */
public final class SandboxCommandTest {

    private SandboxCommandTest() {
    }

    private static VehicleSnapshot drivingCar(Simulation sim, int exceptId) {
        return sim.snapshot().vehicles().stream()
                .filter(v -> v.type() == VehicleType.CAR && v.state() == VehicleState.DRIVING && v.laneIndex() >= 0
                        && v.speedMps() > 1.0 && v.id() != exceptId && v.roadId() != null)
                .findFirst().orElseThrow(() -> new AssertionError("kein fahrender Pkw"));
    }

    private static SimulationSnapshot.EventView eventOf(Simulation sim, EventType type) {
        return sim.snapshot().events().stream().filter(e -> e.type() == type).reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("kein Ereignis " + type));
    }

    public static void register(TestRegistry r) {
        r.add("Sandbox: Unfall und Panne manuell auslösen – Ereignis mit Ursache „manuell“, gewählter Schwere und Protokolleintrag", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(150);
            VehicleSnapshot a = drivingCar(sim, -1);
            sim.submit(new SandboxCommands.TriggerAccident(a.id(), Severity.MEDIUM));
            sim.run(1);
            SimulationSnapshot.EventView accident = eventOf(sim, EventType.ACCIDENT);
            Check.isTrue(accident.vehicleIds().contains(a.id()), "beteiligtes Fahrzeug V" + a.id());
            Check.equal(EventCause.MANUAL.label(), accident.causeLabel(), "Ursache");
            Check.equal(Severity.MEDIUM.label(), accident.severityLabel(), "Schwere");
            Check.isTrue(accident.active(), "aktiv");
            VehicleSnapshot b = drivingCar(sim, a.id());
            sim.submit(new SandboxCommands.TriggerBreakdown(b.id()));
            sim.run(1);
            SimulationSnapshot.EventView breakdown = eventOf(sim, EventType.BREAKDOWN);
            Check.isTrue(breakdown.vehicleIds().contains(b.id()), "Panne an V" + b.id());
            Check.isTrue(sim.logEntries().stream().filter(e -> e.category() == LogEntry.Category.COMMAND)
                    .filter(e -> e.message().endsWith(" angelegt")).count() >= 2, "beide Befehle im Protokoll");
        });

        r.add("Sandbox: Baustelle einrichten und Straße sperren – Sperrgrund sichtbar; Freigabe hebt genau diese Sperrung auf", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(5);
            sim.submit(new SandboxCommands.StartConstruction("A2-A3-0", 20.0, 60.0, 300, 30.0));
            sim.submit(new SandboxCommands.CloseRoad("B1-B2"));
            sim.run(1);
            SimulationSnapshot.EventView construction = eventOf(sim, EventType.CONSTRUCTION);
            Check.isTrue(construction.active() && "A2-A3".equals(construction.roadIdOrNull()), "Baustelle auf A2-A3 aktiv");
            Check.equal(EventCause.MANUAL.label(), construction.causeLabel(), "Baustelle manuell");
            SimulationSnapshot.EventView closure = eventOf(sim, EventType.CLOSURE);
            Check.isTrue(closure.active() && "B1-B2".equals(closure.roadIdOrNull()), "Sperrung B1-B2 aktiv");
            sim.submit(new SandboxCommands.ReleaseClosure(closure.id()));
            sim.run(1);
            Check.isFalse(sim.snapshot().event(closure.id()).active(), "Sperrung freigegeben");
            Check.isTrue(sim.snapshot().event(construction.id()).active(), "Baustelle bleibt");
        });

        r.add("Sandbox: Fußgänger setzen, Wetter wählen, Ampelmodus stadtweit umstellen – jeweils an der nächsten Tickgrenze", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            Simulation twin = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation(); // gleicher Lauf ohne Befehle
            sim.run(2);
            twin.run(2);
            List<String> endpoints = sim.pedestrianEndpoints();
            Check.isFalse(endpoints.isEmpty(), "Gehweg-Endpunkte vorhanden");
            sim.submit(new SandboxCommands.PlacePedestrian(endpoints.get(0)));
            sim.submit(new SandboxCommands.SetWeather(Weather.SNOW));
            sim.submit(new SandboxCommands.SetSignalMode(null, SignalMode.ADAPTIVE));
            sim.run(1);
            Check.equal(Weather.SNOW, sim.snapshot().environment().weather(), "Wetter Schnee ab dieser Tickgrenze");
            sim.run(5);
            twin.run(6);
            Check.equal(twin.snapshot().stats().pedestrians() + 1, sim.snapshot().stats().pedestrians(), "eine Person mehr als im Lauf ohne Befehl");
            sim.run(80);
            Check.isTrue(sim.snapshot().stats().adaptiveSignals() > 0, "Anlagen adaptiv nach der sicheren Phasengrenze");
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().startsWith("Fußgänger an ")), "Protokoll nennt den Ort");
        });
    }
}
