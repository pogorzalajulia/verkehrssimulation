package de.verkehrssimulation.storage;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.Journal;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationCommand;
import de.verkehrssimulation.storage.json.JsonValue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Zustandsdatei {@code kind: "state"} (S14, Abschnitte 8.3–8.5).
 *
 * <p>Aufbau: Dateikopf, Programmversion, Erstellungszeit, {@code summary} (Kurzbeschreibung für Auswahl und
 * Sicherungsangebot), {@code scenario} (Startaufstellung mit eingebetteter Ausgangskarte, Konfiguration, Flotte,
 * Wetter, vorgegebenen Ereignissen und Fußverkehr), {@code journal} (angewendete Befehle mit Tick und Nummer,
 * Kartenänderungen mit vollständiger Karte), {@code pendingCommands} samt {@code nextCommandSequence} und
 * {@code state} (vollständiges Abbild des Standes, siehe {@link StateCapture}).</p>
 *
 * <p>Laden in drei Stufen: (1) Syntax, Dateikopf und Format; (2) fachliche Verweise – jede eingebettete Karte
 * besteht die Kartenprüfung, Revisionen steigen, Kopf, Journal und Abbild passen zueinander; (3) Wiederanlauf: ein
 * frischer Lauf rechnet das Journal bis zum gespeicherten Tick nach ({@link Journal#replay}), danach muss sein Abbild
 * Feld für Feld mit dem gespeicherten übereinstimmen. Erst dann ersetzt der neue Lauf den aktiven.</p>
 */
public final class StateCodec {

    private StateCodec() {
    }

    /** Kurzbeschreibung eines Standes (ohne Nachrechnen lesbar). */
    public record Summary(String scenarioId, String scenarioName, String mapId, int mapRevision, long tick, String timeOfDay,
                          int day, int fleetSize, String savedAt, String program) {

        public String describe() {
            return "„" + scenarioName + "“, Karte " + mapId + " Rev. " + mapRevision + ", Tag " + day + " " + timeOfDay
                    + " (Tick " + tick + "), " + fleetSize + " Fahrzeuge, gespeichert " + savedAt;
        }
    }

    /** Gelesene, geprüfte Datei vor dem Wiederanlauf. */
    public record Document(Summary summary, Scenario scenario, List<Journal.Entry> journal, List<Journal.PendingCommand> pending,
                           long nextCommandSequence, JsonValue.Obj state) {
    }

    // ===== Schreiben ====================================================================

    /** Erfasst den Stand als Datei; nur auf dem Simulationsthread an einer Tickgrenze aufrufen. */
    public static JsonValue.Obj capture(Simulation sim, String savedAt) throws StorageException {
        Scenario origin = sim.origin();
        if (origin == null) {
            throw new StorageException(StorageException.Kind.CONTENT, null, null,
                    "Dieser Lauf ist ohne Szenario aufgebaut worden und kann nicht gespeichert werden");
        }
        JsonValue.Obj state = StateCapture.capture(sim);
        List<JsonValue> journal = new ArrayList<>();
        for (Journal.Entry e : sim.journal()) {
            switch (e) {
                case Journal.CommandApplied c -> journal.add(JsonValue.object().put("tick", c.tick()).put("sequence", c.sequence())
                        .put("command", command(c.command(), c.sequence())).build());
                case Journal.MapChangeRequested m -> journal.add(JsonValue.object().put("tick", m.tick())
                        .put("map", MapCodec.toJson(m.network())).put("accepted", m.accepted()).build());
            }
        }
        List<JsonValue> pending = new ArrayList<>();
        for (Journal.PendingCommand p : sim.pendingCommandList()) {
            pending.add(JsonValue.object().put("targetTick", p.targetTick()).put("sequence", p.sequence())
                    .put("command", command(p.command(), p.sequence())).build());
        }
        RoadNetwork net = sim.network();
        return JsonValue.object()
                .put("kind", FileKind.STATE.key())
                .put("schemaVersion", FileKind.SCHEMA_VERSION)
                .put("program", ProgramInfo.text())
                .put("savedAt", savedAt)
                .put("summary", JsonValue.object()
                        .put("scenarioId", origin.id())
                        .put("scenarioName", origin.name())
                        .put("mapId", net.id())
                        .put("mapRevision", net.revision())
                        .put("tick", sim.clock().tick())
                        .put("timeOfDay", Units.formatTimeOfDay(sim.snapshot().secondOfDay()))
                        .put("day", sim.snapshot().day())
                        .put("fleetSize", sim.vehicles().size())
                        .build())
                .put("scenario", ScenarioCodec.toJson(origin))
                .put("journal", JsonValue.array(journal))
                .put("pendingCommands", JsonValue.array(pending))
                .put("nextCommandSequence", sim.nextCommandSequence())
                .put("state", state)
                .build();
    }

    private static JsonValue command(SimulationCommand command, long sequence) throws StorageException {
        try {
            return ScenarioCodec.commandToJson(command);
        } catch (StorageException ex) {
            throw new StorageException(ex.kind(), null, null, "Befehl #" + sequence + ": " + ex.detail());
        }
    }

    // ===== Lesen (Stufen 1 und 2) ==========================================================

    public static Document read(JsonValue root) throws StorageException {
        FileKind.check(root, FileKind.STATE);
        Fields f = Fields.of(root, "$");
        f.raw("kind");
        f.raw("schemaVersion");
        String program = f.optString("program");
        String savedAt = f.optString("savedAt");
        Fields s = f.object("summary");
        Summary summary = new Summary(s.string("scenarioId"), s.string("scenarioName"), s.string("mapId"),
                (int) s.integer("mapRevision", 1, Integer.MAX_VALUE), s.integer("tick", 0, Long.MAX_VALUE), s.string("timeOfDay"),
                (int) s.integer("day", 0, 100_000), (int) s.integer("fleetSize", 0, 10_000), savedAt == null ? "unbekannt" : savedAt,
                program == null ? "unbekannt" : program);
        s.done();
        Scenario scenario = ScenarioCodec.read(f.raw("scenario"), "$.scenario");
        if (!scenario.id().equals(summary.scenarioId())) {
            throw Fields.content("$.summary.scenarioId", "Kopf nennt '" + summary.scenarioId() + "', das Szenario heißt '" + scenario.id() + "'");
        }
        List<Journal.Entry> journal = new ArrayList<>();
        RoadNetwork current = scenario.network();
        long lastTick = 0;
        List<Fields> entries = f.objects("journal", true);
        for (Fields e : entries) {
            long tick = e.integer("tick", 0, summary.tick());
            if (tick < lastTick) {
                throw Fields.content(e.path("tick"), "Journal nicht nach Ticks geordnet (" + tick + " nach " + lastTick + ")");
            }
            lastTick = tick;
            if (e.has("command")) {
                long seq = e.integer("sequence", 0, Long.MAX_VALUE);
                SimulationCommand c = ScenarioCodec.readCommand(e.raw("command"), e.path("command"));
                if (tick >= summary.tick()) {
                    throw Fields.content(e.path("tick"), "angewendeter Befehl liegt nicht vor dem Speichertick " + summary.tick());
                }
                journal.add(new Journal.CommandApplied(tick, seq, c));
            } else {
                RoadNetwork map = MapCodec.read(e.raw("map"), e.path("map"));
                boolean accepted = e.bool("accepted");
                if (!map.id().equals(current.id())) {
                    throw Fields.content(e.path("map") + ".id", "Kartenänderung betrifft Karte '" + map.id() + "', aktiv ist '" + current.id() + "'");
                }
                if (accepted) {
                    if (map.revision() <= current.revision()) {
                        throw Fields.content(e.path("map") + ".revision", "Revision " + map.revision() + " folgt nicht auf " + current.revision());
                    }
                    current = map;
                }
                journal.add(new Journal.MapChangeRequested(tick, map, accepted));
            }
            e.done();
        }
        if (!current.id().equals(summary.mapId()) || current.revision() != summary.mapRevision()) {
            throw Fields.content("$.summary.mapRevision", "Kopf nennt Karte " + summary.mapId() + " Rev. " + summary.mapRevision()
                    + ", Szenario und Journal ergeben " + current.id() + " Rev. " + current.revision());
        }
        long next = f.integer("nextCommandSequence", 0, Long.MAX_VALUE);
        List<Journal.PendingCommand> pending = new ArrayList<>();
        for (Fields p : f.objects("pendingCommands", true)) {
            long target = p.integer("targetTick", -1, Long.MAX_VALUE);
            long seq = p.integer("sequence", 0, Long.MAX_VALUE);
            if (target >= 0 && target < summary.tick()) {
                throw Fields.content(p.path("targetTick"), "Zieltick " + target + " liegt vor dem Speichertick " + summary.tick());
            }
            if (seq >= next) {
                throw Fields.content(p.path("sequence"), "Nummer " + seq + " ist nicht kleiner als nextCommandSequence " + next);
            }
            pending.add(new Journal.PendingCommand(target, seq, ScenarioCodec.readCommand(p.raw("command"), p.path("command"))));
            p.done();
        }
        Fields st = f.object("state");
        if (st.integer("tick") != summary.tick()) {
            throw Fields.content("$.state.tick", "Abbild hat Tick " + st.integer("tick") + ", Kopf " + summary.tick());
        }
        JsonValue.Obj state = (JsonValue.Obj) f.raw("state");
        f.done();
        return new Document(summary, scenario, journal, pending, next, state);
    }

    // ===== Wiederanlauf (Stufe 3) ===========================================================

    /**
     * Bestandteile des Abbilds, die erst mit S15 hinzugekommen sind (Messprotokoll, Strecke und aktive Zeit je Sekunde).
     * Sie ändern den Ablauf nicht; fehlen sie in einer älteren Datei, werden sie beim Vergleich ausgelassen, damit
     * Zustandsdateien aus S14 weiter ladbar bleiben. Alle übrigen Teile werden unverändert verglichen.
     */
    static final List<List<String>> ADDED_LATER = List.of(List.of("measurements"), List.of("timeSeries", "columns", "DISTANCE"),
            List.of("timeSeries", "columns", "ACTIVE_TIME"), List.of("measurements", "violations"),
            List.of("stats", "speedingViolations"), List.of("stats", "redLightViolations"), List.of("stats", "redLightIntentions"));

    static JsonValue.Obj withoutLaterParts(JsonValue.Obj stored, JsonValue.Obj actual) {
        JsonValue.Obj out = actual;
        for (List<String> path : ADDED_LATER) {
            if (lookup(stored, path) == null && lookup(out, path) != null) {
                out = remove(out, path, 0);
            }
        }
        return out;
    }

    private static JsonValue lookup(JsonValue.Obj root, List<String> path) {
        JsonValue v = root;
        for (String key : path) {
            if (!(v instanceof JsonValue.Obj o)) {
                return null;
            }
            v = o.get(key);
        }
        return v;
    }

    private static JsonValue.Obj remove(JsonValue.Obj o, List<String> path, int depth) {
        java.util.LinkedHashMap<String, JsonValue> fields = new java.util.LinkedHashMap<>(o.fields());
        String key = path.get(depth);
        if (depth == path.size() - 1) {
            fields.remove(key);
        } else if (fields.get(key) instanceof JsonValue.Obj inner) {
            fields.put(key, remove(inner, path, depth + 1));
        }
        return new JsonValue.Obj(fields);
    }

    /**
     * Rechnet den Stand nach und vergleicht ihn mit dem gespeicherten Abbild. Liefert einen frischen, pausierten Lauf,
     * der sich genau wie der ununterbrochene fortsetzt.
     */
    public static Simulation restore(Document doc, LongConsumer progress) throws StorageException {
        Simulation sim;
        try {
            sim = Journal.replay(doc.scenario(), doc.journal(), doc.summary().tick(), doc.pending(), doc.nextCommandSequence(), progress);
        } catch (Journal.ReplayException ex) {
            throw new StorageException(StorageException.Kind.REPLAY, null, "$.journal", ex.getMessage());
        } catch (RuntimeException ex) {
            throw new StorageException(StorageException.Kind.REPLAY, null, "$.scenario",
                    "Nachrechnen nicht möglich: " + (ex.getMessage() == null ? ex.toString() : ex.getMessage()), ex);
        }
        JsonValue.Difference d = JsonValue.firstDifference(doc.state(), withoutLaterParts(doc.state(), StateCapture.capture(sim)), "$.state");
        if (d != null) {
            throw new StorageException(StorageException.Kind.REPLAY, null, d.path(), "nachgerechneter Stand weicht vom gespeicherten ab"
                    + " – gespeichert " + d.expected() + ", nachgerechnet " + d.actual()
                    + " (Datei verändert oder mit anderer Programmversion erstellt: " + doc.summary().program() + ")");
        }
        return sim;
    }
}
