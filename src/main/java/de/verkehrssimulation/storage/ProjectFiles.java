package de.verkehrssimulation.storage;

import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.storage.json.JsonParser;
import de.verkehrssimulation.storage.json.JsonSyntaxException;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.storage.json.JsonWriter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.LongConsumer;

/**
 * Speichern und Laden der drei Dokumentarten (S14). Lesen erfolgt immer zuerst in geprüfte Datenobjekte; eine
 * fehlerhafte Datei ändert nichts am aktiven Lauf. Schreiben läuft über {@link SafeFileWriter}. Ist eine Hauptdatei
 * defekt, beschreibt {@link #describeBackup} die geprüfte Sicherung, damit die Oberfläche sie zum Öffnen anbieten kann.
 */
public final class ProjectFiles {

    private final SafeFileWriter writer;

    public ProjectFiles(SafeFileWriter writer) {
        this.writer = writer;
    }

    public ProjectFiles() {
        this(new SafeFileWriter());
    }

    // ===== Karte ========================================================================

    public SafeFileWriter.Outcome saveMap(Path target, RoadNetwork network) throws StorageException {
        return writer.write(target, JsonWriter.prettyUtf8(MapCodec.toJson(network)), bytes -> MapCodec.fromJson(parse(bytes)));
    }

    public RoadNetwork loadMap(Path file) throws StorageException {
        return named(file, () -> MapCodec.fromJson(parse(read(file))));
    }

    // ===== Simulationsstand =============================================================

    /**
     * Speichert einen erfassten Stand ({@link StateCodec#capture}). Mit {@code verifyReplay} wird die geschriebene
     * Datei vor dem Austausch vollständig nachgerechnet und verglichen (stärkste Prüfung; dauert so lange wie das
     * Nachrechnen), sonst nur Format und Verweise geprüft.
     */
    public SafeFileWriter.Outcome saveState(Path target, JsonValue.Obj document, boolean verifyReplay) throws StorageException {
        boolean[] first = {true};
        return writer.write(target, JsonWriter.prettyUtf8(document), bytes -> {
            StateCodec.Document doc = StateCodec.read(parse(bytes));
            if (verifyReplay && first[0]) {
                first[0] = false; // nur die neue Datei nachrechnen, das Original genügt der Format- und Verweisprüfung
                StateCodec.restore(doc, null);
            }
        });
    }

    /** Liest und prüft eine Zustandsdatei (ohne Nachrechnen). */
    public StateCodec.Document readState(Path file) throws StorageException {
        return named(file, () -> StateCodec.read(parse(read(file))));
    }

    /** Liest, rechnet nach und vergleicht; liefert den fortsetzbaren Lauf. */
    public Simulation loadState(Path file, LongConsumer progress) throws StorageException {
        StateCodec.Document doc = readState(file);
        return named(file, () -> StateCodec.restore(doc, progress));
    }

    // ===== Ergebnis =====================================================================

    public SafeFileWriter.Outcome saveResult(Path target, RunResult result) throws StorageException {
        return writer.write(target, JsonWriter.prettyUtf8(ResultCodec.toJson(result)), bytes -> ResultCodec.read(parse(bytes)));
    }

    public RunResult loadResult(Path file) throws StorageException {
        return named(file, () -> {
            ResultCodec.Document d = ResultCodec.read(parse(read(file)));
            if (d.single() == null) {
                throw new StorageException(StorageException.Kind.CONTENT, null, "$.comparison",
                        "Datei enthält einen Paarvergleich, erwartet wird ein Einzelergebnis");
            }
            return d.single();
        });
    }

    /** Ergebnisdatei beliebigen Inhalts (Einzellauf oder Paarvergleich). */
    public ResultCodec.Document loadResultDocument(Path file) throws StorageException {
        return named(file, () -> ResultCodec.read(parse(read(file))));
    }

    /** Speichert einen Paarvergleich als Ergebnisdatei (S15). */
    public SafeFileWriter.Outcome saveComparison(Path target, de.verkehrssimulation.statistics.Comparison comparison)
            throws StorageException {
        return writer.write(target, JsonWriter.prettyUtf8(ResultCodec.toJson(comparison)), bytes -> ResultCodec.read(parse(bytes)));
    }

    // ===== Sicherung ====================================================================

    /**
     * Beschreibt die geprüfte Sicherung zu {@code file} oder liefert {@code null}, wenn es keine gültige gibt. Für einen
     * Stand nennt die Beschreibung Szenario, Kartenrevision, Uhrzeit und Speicherzeit („welcher Stand wiederhergestellt
     * wird“).
     */
    public String describeBackup(Path file, FileKind kind) {
        Path backup = SafeFileWriter.backupOf(file);
        if (!Files.isRegularFile(backup)) {
            return null;
        }
        try {
            JsonValue root = parse(read(backup));
            return backup.getFileName() + ": " + switch (kind) {
                case MAP -> {
                    RoadNetwork n = MapCodec.fromJson(root);
                    yield "Karte " + n.name() + " (" + n.id() + ", Revision " + n.revision() + ", " + n.roads().size() + " Kanten)";
                }
                case STATE -> "Stand " + StateCodec.read(root).summary().describe();
                case RESULT -> {
                    ResultCodec.Document d = ResultCodec.read(root);
                    if (d.comparison() != null) {
                        yield "Vergleich „" + d.comparison().experimentLabel() + "“, " + d.comparison().pairs().size() + " Startwert(e)";
                    }
                    RunResult r = d.single();
                    yield "Ergebnis „" + r.run().scenarioName() + "“, Fenster " + r.window().from() + "–" + r.window().to()
                            + ", gespeichert " + r.run().savedAt();
                }
            };
        } catch (StorageException ex) {
            return null;
        }
    }

    // ===== Hilfen =======================================================================

    static byte[] read(Path file) throws StorageException {
        try {
            return Files.readAllBytes(file);
        } catch (NoSuchFileException ex) {
            throw new StorageException(StorageException.Kind.IO, file.getFileName().toString(), null, "Datei nicht gefunden");
        } catch (IOException ex) {
            throw new StorageException(StorageException.Kind.IO, file.getFileName().toString(), null,
                    "Datei nicht lesbar (" + ex.getMessage() + ")", ex);
        }
    }

    /** Syntaxprüfung getrennt von den Projektregeln. */
    public static JsonValue parse(byte[] bytes) throws StorageException {
        try {
            return JsonParser.parse(bytes);
        } catch (JsonSyntaxException ex) {
            throw new StorageException(StorageException.Kind.SYNTAX, null, null, ex.getMessage(), ex);
        }
    }

    private interface Load<T> {
        T run() throws StorageException;
    }

    private static <T> T named(Path file, Load<T> load) throws StorageException {
        try {
            return load.run();
        } catch (StorageException ex) {
            throw ex.file() == null ? ex.inFile(file.getFileName().toString()) : ex;
        }
    }
}
