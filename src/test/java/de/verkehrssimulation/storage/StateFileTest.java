package de.verkehrssimulation.storage;

import de.verkehrssimulation.editor.MapDraft;
import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.simulation.MapChange;
import de.verkehrssimulation.simulation.SandboxCommands;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.storage.json.JsonParser;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.SignalController;
import de.verkehrssimulation.ui.controller.SimulationController;
import de.verkehrssimulation.vehicle.VehicleType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * S14: Zustandsdatei – Speichern, Laden in einen frischen Lauf, tickweiser Vergleich mit dem ununterbrochenen Lauf
 * über 120 s, Prüfung beim Laden und Schutz des aktiven Laufs.
 */
public final class StateFileTest {

    private StateFileTest() {
    }

    static Path tempFile(String name) throws Exception {
        return Files.createTempDirectory("vs-s14-").resolve(name);
    }

    /**
     * Vergleicht Kopie A (ununterbrochen) und Kopie B (geladen) nach jedem vollständigen Tick: Zeit, IDs, Positionen,
     * Signalbilder und Restzeiten, Ereignisse und Protokollreihenfolge, Reservierungen, Zufallsstände, Messwerte.
     */
    static void compareTicks(Simulation a, Simulation b, int seconds) {
        for (int k = 0; k < seconds; k++) {
            a.step();
            b.step();
            JsonValue.Difference d = JsonValue.firstDifference(StateCapture.capture(a), StateCapture.capture(b), "$");
            Check.isTrue(d == null, "Tick " + a.clock().tick() + ": " + d);
        }
    }

    static boolean anyYellow(Simulation sim) {
        for (SimulationSnapshot.SignalView s : sim.snapshot().signals().values()) {
            if (s.status().stage() == SignalController.Stage.YELLOW) {
                return true;
            }
        }
        return false;
    }

    public static void register(TestRegistry r) {
        r.add("S14-Abnahme: gespeicherter Lauf (Gelb, laufende Stauzeit/Einsatz, ausstehender Befehl) setzt sich 120 s tickgleich fort", () -> {
            Simulation a = ScenarioLibrary.byId(ScenarioLibrary.CITY_EMERGENCY_ID).createSimulation();
            a.run(250);
            int guard = 0;
            while (!(anyYellow(a) && a.snapshot().stats().activeMissions() > 0) && guard++ < 900) {
                a.step();
            }
            Check.isTrue(anyYellow(a), "eine Ampel zeigt beim Sichern Gelb (Tick " + a.clock().tick() + ")");
            Check.isTrue(a.snapshot().stats().activeMissions() > 0, "ein Einsatz hat begonnen");
            a.submit(new SandboxCommands.SetWeather(Weather.RAIN));
            a.submit(new SandboxCommands.AddVehicle(VehicleType.CAR, "betriebshof"));
            Path file = tempFile("stand.json");
            SafeFileWriter.Outcome out = new ProjectFiles().saveState(file, StateCodec.capture(a, ProgramInfo.now()), true);
            Check.equal(file.toAbsolutePath().normalize(), out.target(), "Ziel");
            long savedTick = a.clock().tick();
            Simulation b = new ProjectFiles().loadState(file, null);
            Check.equal(savedTick, b.clock().tick(), "geladen beim gespeicherten Tick");
            Check.equal(a.pendingCommandList().size(), b.pendingCommandList().size(), "ausstehende Befehle übernommen");
            Check.isTrue(a != b && a.vehicles() != b.vehicles(), "frischer, unabhängiger Lauf");
            compareTicks(a, b, 120);
            Check.equal(Weather.RAIN, b.currentWeather(), "ausstehender Wetterbefehl wurde im geladenen Lauf wirksam");
            for (int i = 0; i < a.randomStreams().size(); i++) {
                Check.equal(a.randomStreams().get(i).drawCount(), b.randomStreams().get(i).drawCount(), "Zufallsfortschritt Strom " + (i + 1));
            }
        });

        r.add("Prüfweg 4: Straße in der Pause löschen, betroffene Route prüfen, beim nächsten Tick speichern, laden, 120 s vergleichen", () -> {
            Simulation a = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
            a.run(700);
            MapDraft d = MapDraft.of(a.network());
            d.removeRoads(List.of("C2-Z"));
            MapChange.Impact impact = a.previewMapChange(d.build());
            Check.isFalse(impact.newRoutes().isEmpty() && impact.removedVehicleIds().isEmpty(), "Löschung betrifft Routen oder Fahrzeuge");
            a.applyMapChange(d.build());
            Check.equal(2, a.network().revision(), "Revision 2");
            a.submit(new SandboxCommands.CloseRoad("A3-A4"));
            a.step();
            Path file = tempFile("nach-umbau.json");
            new ProjectFiles().saveState(file, StateCodec.capture(a, ProgramInfo.now()), true);
            StateCodec.Document doc = new ProjectFiles().readState(file);
            Check.equal(2, doc.summary().mapRevision(), "Kopf nennt Revision 2");
            Check.isTrue(doc.journal().size() >= 2, "Journal: Kartenänderung und Befehl");
            Simulation b = new ProjectFiles().loadState(file, null);
            Check.equal(2, b.network().revision(), "geladene Karte mit Revision 2");
            Check.isFalse(b.network().hasRoad("C2-Z"), "gelöschte Straße fehlt");
            compareTicks(a, b, 120);
        });

        r.add("Fortsetzung in fünf weiteren Szenarien (Ereignisse, Kollision, Rad, Ringstadt, Einsatzstrecke) tickgleich über 120 s", () -> {
            for (String id : List.of(ScenarioLibrary.EVENTS_ID, ScenarioLibrary.COLLISION_ID, ScenarioLibrary.BIKE_ID,
                    ScenarioLibrary.GENERATED_RING_ID, ScenarioLibrary.EMERGENCY_ID)) {
                Simulation a = ScenarioLibrary.byId(id).createSimulation();
                a.run(150);
                Simulation b = StateCodec.restore(StateCodec.read(JsonParser.parse(JsonWriter.pretty(StateCodec.capture(a, "t")))), null);
                compareTicks(a, b, 120);
            }
        });

        r.add("Veränderte Zustandsdatei: Abweichung beim Nachrechnen mit Pfad; aktiver Lauf und Steuerung bleiben unverändert", () -> {
            SimulationController controller = new SimulationController(ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID));
            try {
                for (int i = 0; i < 60; i++) {
                    controller.stepOnce();
                }
                JsonValue.Obj doc = controller.captureState();
                long tick = ((JsonValue.Num) ((JsonValue.Obj) doc.get("summary")).get("tick")).asLongOrNull();
                Check.isTrue(tick >= 60, "Stand bei Tick " + tick);
                String text = JsonWriter.pretty(doc);
                String vehicles = "\"vehicles\": [";
                int at = text.indexOf("\"frontPositionM\": ", text.indexOf(vehicles, text.indexOf("\"state\": {")));
                int end = text.indexOf(',', at);
                String tampered = text.substring(0, at) + "\"frontPositionM\": 12345.5" + text.substring(end);
                Path file = tempFile("veraendert.json");
                Files.writeString(file, tampered);
                String before = JsonWriter.compact(controller.atTickBoundary(() -> StateCapture.capture(controllerSim(controller))));
                StorageException e = Check.throwsException(StorageException.class, () -> new ProjectFiles().loadState(file, null),
                        "veränderte Datei abgewiesen");
                Check.equal(StorageException.Kind.REPLAY, e.kind(), "Fortsetzungsfehler");
                Check.contains(e.path(), "$.state.vehicles[", "Pfad im Abbild");
                Check.contains(e.getMessage(), "gespeichert 12345.5", "gespeicherter Wert genannt");
                Check.contains(e.getMessage(), "veraendert.json", "Datei genannt");
                Check.equal(before, JsonWriter.compact(controller.atTickBoundary(() -> StateCapture.capture(controllerSim(controller)))),
                        "aktiver Lauf unverändert");
            } finally {
                controller.shutdown();
            }
        });

        r.add("S15: Zustandsdatei aus S14 (ohne Messprotokoll und neue Zeitreihenspalten) bleibt ladbar; veränderter Messwert fällt auf", () -> {
            SimulationController controller = new SimulationController(ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID));
            try {
                for (int i = 0; i < 90; i++) {
                    controller.stepOnce();
                }
                JsonValue.Obj doc = controller.captureState();
                JsonValue.Obj state = (JsonValue.Obj) doc.get("state");
                Check.isTrue(state.get("measurements") != null, "S15 schreibt das Messprotokoll");
                java.util.LinkedHashMap<String, JsonValue> old = new java.util.LinkedHashMap<>(doc.fields());
                old.put("state", StateCodec.withoutLaterParts(new JsonValue.Obj(java.util.Map.of()), state));
                JsonValue.Obj oldDoc = new JsonValue.Obj(old);
                Check.equal(null, ((JsonValue.Obj) oldDoc.get("state")).get("measurements"), "wie S14 ohne Messprotokoll");
                Path file = tempFile("aus-s14.json");
                Files.writeString(file, JsonWriter.pretty(oldDoc));
                new ProjectFiles().loadState(file, null);
                String text = JsonWriter.pretty(doc);
                int at = text.indexOf("\"roadEntries\": ", text.indexOf("\"measurements\": {"));
                int end = text.indexOf(',', at);
                Path tampered = tempFile("messwert.json");
                Files.writeString(tampered, text.substring(0, at) + "\"roadEntries\": 99999" + text.substring(end));
                StorageException e = Check.throwsException(StorageException.class, () -> new ProjectFiles().loadState(tampered, null),
                        "veränderter Messwert");
                Check.equal("$.state.measurements.roadEntries", e.path(), "Pfad");
            } finally {
                controller.shutdown();
            }
        });

        r.add("Unbekannter Verweis und unbekannte Variante im Stand: Pfad bis in Journal und eingebettete Karte", () -> {
            Simulation a = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
            a.run(20);
            MapDraft d = MapDraft.of(a.network());
            d.removeRoads(List.of("C2-Z"));
            a.applyMapChange(d.build());
            a.submit(new SandboxCommands.SetWeather(Weather.SNOW));
            String text = JsonWriter.pretty(StateCodec.capture(a, "t"));
            String brokenCommand = text.replace("\"command\": \"SetWeather\"", "\"command\": \"FlyAway\"");
            StorageException e1 = Check.throwsException(StorageException.class, () -> StateCodec.read(JsonParser.parse(brokenCommand)), "Variante");
            Check.equal("$.pendingCommands[0].command.command", e1.path(), "Pfad der Variante");
            Check.contains(e1.getMessage(), "erlaubt: AddVehicle", "erlaubte Befehle genannt");
            int journal = text.indexOf("\"journal\"");
            int to = text.indexOf("\"to\": \"", journal);
            int valueEnd = text.indexOf('"', to + "\"to\": \"".length());
            String brokenMap = text.substring(0, to) + "\"to\": \"NIRGENDWO\"" + text.substring(valueEnd + 1);
            StorageException e2 = Check.throwsException(StorageException.class, () -> StateCodec.read(JsonParser.parse(brokenMap)), "Karte");
            Check.contains(e2.path(), "$.journal[0].map.edges[", "Pfad in der eingebetteten Karte");
            Check.contains(e2.getMessage(), "NIRGENDWO", "Wert genannt");
            String wrongTick = text.replaceFirst("\"tick\": 20,", "\"tick\": 21,");
            Check.throwsException(StorageException.class, () -> StateCodec.read(JsonParser.parse(wrongTick)), "Kopf und Abbild passen nicht");
        });

        r.add("Nicht speicherbar: Lauf ohne Szenario und Befehle, die keine Bedienbefehle sind", () -> {
            Simulation free = new Simulation(ScenarioLibrary.starter().network(), ScenarioLibrary.starter().config());
            Check.contains(Check.throwsException(StorageException.class, () -> StateCodec.capture(free, "t"), "ohne Szenario").getMessage(),
                    "ohne Szenario", "Grund");
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            sim.submit(s -> { });
            sim.step();
            Check.contains(Check.throwsException(StorageException.class, () -> StateCodec.capture(sim, "t"), "Lambda").getMessage(),
                    "kein speicherbarer Bedienbefehl", "Grund");
        });

        r.add("Zustandsdatei enthält Karte mit Revision, Parameter, Tick, IDs, Fahrzeuge mit Heckbelegung, Fahrten, Signale, Zufall", () -> {
            Simulation a = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
            a.run(400);
            JsonValue.Obj doc = StateCodec.capture(a, "2026-11-20T12:00:00+01:00");
            JsonValue.Obj state = (JsonValue.Obj) doc.get("state");
            for (String field : List.of("tick", "subStepCounter", "map", "ids", "random", "vehicles", "occupancy", "trips", "parking",
                    "reservations", "signals", "jams", "environment", "events", "transit", "pedestrians", "crossings", "stats",
                    "tripRecords", "cancelRecords", "timeSeries", "log")) {
                Check.isTrue(state.get(field) != null, "Abbild enthält " + field);
            }
            Check.equal(5, ((JsonValue.Arr) state.get("random")).items().size(), "fünf Zufallsströme");
            Check.isTrue(((JsonValue.Arr) state.get("occupancy")).items().size() >= 1, "Heckbelegung vorhanden");
            Check.equal("referenzstadt", ((JsonValue.Str) ((JsonValue.Obj) ((JsonValue.Obj) doc.get("scenario")).get("map")).get("id")).value(),
                    "eingebettete Karte");
            Check.equal("2026-11-20T12:00:00+01:00", ((JsonValue.Str) doc.get("savedAt")).value(), "Erstellungszeit im Kopf, nicht im Abbild");
        });
    }

    private static Simulation controllerSim(SimulationController controller) throws Exception {
        java.lang.reflect.Field f = SimulationController.class.getDeclaredField("simulation");
        f.setAccessible(true);
        return (Simulation) f.get(controller);
    }
}
