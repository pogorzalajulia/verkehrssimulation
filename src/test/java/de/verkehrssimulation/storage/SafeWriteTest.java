package de.verkehrssimulation.storage;

import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * S14: Speicherentscheidung zu Frage 101 – temporäre Datei, Prüfung, Sicherung, atomarer Austausch. Schreibfehler
 * werden mit absichtlich fehlschlagenden Dateizugriffen im temporären Testverzeichnis erzwungen; der Test hängt
 * damit nicht von persönlichen Ordnerrechten ab.
 */
public final class SafeWriteTest {

    private SafeWriteTest() {
    }

    /** Dateizugriffe, die an einer gewählten Stelle scheitern. */
    static final class FailingOps implements SafeFileWriter.FileOps {
        enum Fail { NONE, WRITE_HALFWAY, MOVE_UNSUPPORTED, MOVE_IO, CREATE }

        Fail fail = Fail.NONE;
        final AtomicInteger writes = new AtomicInteger();

        @Override
        public Path createTemp(Path directory, String prefix) throws IOException {
            if (fail == Fail.CREATE) {
                throw new java.nio.file.AccessDeniedException(directory.toString());
            }
            return SafeFileWriter.SYSTEM.createTemp(directory, prefix);
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            writes.incrementAndGet();
            if (fail == Fail.WRITE_HALFWAY) {
                Files.write(file, Arrays.copyOf(content, content.length / 2));
                throw new IOException("Datenträger voll (erzwungen)");
            }
            SafeFileWriter.SYSTEM.write(file, content);
        }

        @Override
        public byte[] read(Path file) throws IOException {
            return SafeFileWriter.SYSTEM.read(file);
        }

        @Override
        public void moveAtomic(Path from, Path to) throws IOException {
            if (fail == Fail.MOVE_UNSUPPORTED && !to.getFileName().toString().contains(".sicherung.")) {
                throw new AtomicMoveNotSupportedException(from.toString(), to.toString(), "erzwungen");
            }
            if (fail == Fail.MOVE_IO && !to.getFileName().toString().contains(".sicherung.")) {
                throw new IOException("Ziel gesperrt (erzwungen)");
            }
            SafeFileWriter.SYSTEM.moveAtomic(from, to);
        }

        @Override
        public void deleteIfExists(Path file) throws IOException {
            SafeFileWriter.SYSTEM.deleteIfExists(file);
        }

        @Override
        public boolean exists(Path file) {
            return SafeFileWriter.SYSTEM.exists(file);
        }

        @Override
        public boolean isDirectory(Path directory) {
            return SafeFileWriter.SYSTEM.isDirectory(directory);
        }
    }

    static byte[] mapBytes(RoadNetwork n) {
        return JsonWriter.prettyUtf8(MapCodec.toJson(n));
    }

    static final SafeFileWriter.Validator MAP = bytes -> MapCodec.fromJson(ProjectFiles.parse(bytes));

    static List<String> leftovers(Path dir) throws IOException {
        try (var s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".tmp")).sorted().toList();
        }
    }

    public static void register(TestRegistry r) {
        r.add("S14-Abnahme: erzwungener Schreibfehler erhält die letzte gültige Datei; keine Reste, Meldung statt Erfolg", () -> {
            Path dir = Files.createTempDirectory("vs-s14-");
            Path target = dir.resolve("karte.json");
            byte[] v1 = mapBytes(ScenarioLibrary.starter().network());
            byte[] v2 = mapBytes(ScenarioLibrary.byId(ScenarioLibrary.REFERENCE_ID).network());
            FailingOps ops = new FailingOps();
            SafeFileWriter writer = new SafeFileWriter(ops);
            writer.write(target, v1, MAP);
            for (FailingOps.Fail f : List.of(FailingOps.Fail.WRITE_HALFWAY, FailingOps.Fail.MOVE_IO, FailingOps.Fail.CREATE)) {
                ops.fail = f;
                StorageException e = Check.throwsException(StorageException.class, () -> writer.write(target, v2, MAP), f + " meldet Fehler");
                Check.equal(StorageException.Kind.IO, e.kind(), f + ": Dateizugriffsfehler");
                Check.contains(e.getMessage(), "gültige Fassung bleibt erhalten", f + ": Hinweis auf erhaltene Fassung");
                Check.isTrue(Arrays.equals(v1, Files.readAllBytes(target)), f + ": letzte gültige Datei unverändert");
                Check.equal(List.of(), leftovers(dir), f + ": keine temporären Reste");
            }
            Check.equal(ScenarioLibrary.starter().network().id(), new ProjectFiles().loadMap(target).id(), "erhaltene Datei ladbar");
        });

        r.add("Kein atomarer Austausch am Ziel möglich: Abbruch mit konkreter Meldung, gültige Fassung bleibt", () -> {
            Path dir = Files.createTempDirectory("vs-s14-");
            Path target = dir.resolve("karte.json");
            byte[] v1 = mapBytes(ScenarioLibrary.starter().network());
            FailingOps ops = new FailingOps();
            new SafeFileWriter(ops).write(target, v1, MAP);
            ops.fail = FailingOps.Fail.MOVE_UNSUPPORTED;
            StorageException e = Check.throwsException(StorageException.class,
                    () -> new SafeFileWriter(ops).write(target, mapBytes(ScenarioLibrary.byId(ScenarioLibrary.BIKE_ID).network()), MAP), "Abbruch");
            Check.contains(e.getMessage(), "atomarer) Austausch ist auf diesem Dateisystem nicht möglich", "konkrete Meldung");
            Check.isTrue(Arrays.equals(v1, Files.readAllBytes(target)), "Original erhalten");
        });

        r.add("Ersetzen sichert das gültige Original; ein beschädigtes Original ersetzt nie eine gültige Sicherung", () -> {
            Path dir = Files.createTempDirectory("vs-s14-");
            Path target = dir.resolve("karte.json");
            Path backup = SafeFileWriter.backupOf(target);
            Check.equal("karte.sicherung.json", backup.getFileName().toString(), "Name der Sicherung");
            byte[] v1 = mapBytes(ScenarioLibrary.starter().network());
            byte[] v2 = mapBytes(ScenarioLibrary.byId(ScenarioLibrary.BIKE_ID).network());
            byte[] v3 = mapBytes(ScenarioLibrary.byId(ScenarioLibrary.EMERGENCY_ID).network());
            SafeFileWriter writer = new SafeFileWriter();
            SafeFileWriter.Outcome first = writer.write(target, v1, MAP);
            Check.equal(null, first.backup(), "erste Fassung: nichts zu sichern");
            SafeFileWriter.Outcome second = writer.write(target, v2, MAP);
            Check.equal(backup, second.backup(), "Sicherung angelegt");
            Check.isTrue(Arrays.equals(v1, Files.readAllBytes(backup)), "Sicherung = vorherige gültige Fassung");
            Files.writeString(target, "{\"kind\": \"map\", \"schemaVersion\": 1, \"id\": ");
            SafeFileWriter.Outcome third = writer.write(target, v3, MAP);
            Check.equal(null, third.backup(), "beschädigtes Original nicht gesichert");
            Check.contains(String.join(" ", third.notes()), "nicht als Sicherung übernommen", "Hinweis");
            Check.isTrue(Arrays.equals(v1, Files.readAllBytes(backup)), "gültige Sicherung bleibt");
            Check.isTrue(Arrays.equals(v3, Files.readAllBytes(target)), "neue Fassung am Ziel");
        });

        r.add("Geschriebene Datei muss die Prüfung bestehen; fehlender Zielordner wird gemeldet", () -> {
            Path dir = Files.createTempDirectory("vs-s14-");
            Path target = dir.resolve("karte.json");
            byte[] v1 = mapBytes(ScenarioLibrary.starter().network());
            new SafeFileWriter().write(target, v1, MAP);
            byte[] invalid = new String(v1, java.nio.charset.StandardCharsets.UTF_8).replace("\"to\": \"N\"", "\"to\": \"ZZ\"")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            StorageException e = Check.throwsException(StorageException.class, () -> new SafeFileWriter().write(target, invalid, MAP), "Prüfung");
            Check.contains(e.getMessage(), "besteht die Prüfung nicht", "Grund");
            Check.isTrue(Arrays.equals(v1, Files.readAllBytes(target)), "Original erhalten");
            Check.equal(List.of(), leftovers(dir), "keine Reste");
            StorageException missing = Check.throwsException(StorageException.class,
                    () -> new SafeFileWriter().write(dir.resolve("fehlt").resolve("x.json"), v1, MAP), "Ordner fehlt");
            Check.contains(missing.getMessage(), "existiert nicht", "Meldung");
        });

        r.add("Defekte Hauptdatei: die geprüfte Sicherung wird mit dem wiederherzustellenden Stand beschrieben", () -> {
            Path dir = Files.createTempDirectory("vs-s14-");
            Path target = dir.resolve("stand.json");
            ProjectFiles files = new ProjectFiles();
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(90);
            files.saveState(target, StateCodec.capture(sim, "2026-11-20T10:00:00+01:00"), false);
            sim.run(30);
            files.saveState(target, StateCodec.capture(sim, "2026-11-20T10:05:00+01:00"), false);
            Files.writeString(target, "{ defekt");
            StorageException e = Check.throwsException(StorageException.class, () -> files.loadState(target, null), "defekt");
            Check.equal(StorageException.Kind.SYNTAX, e.kind(), "Syntaxfehler");
            String description = files.describeBackup(target, FileKind.STATE);
            Check.isTrue(description != null, "Sicherung angeboten");
            Check.contains(description, "Tick 90", "Stand der Sicherung");
            Check.contains(description, "gespeichert 2026-11-20T10:00:00+01:00", "Speicherzeit");
            Simulation restored = files.loadState(SafeFileWriter.backupOf(target), null);
            Check.equal(90L, restored.clock().tick(), "Sicherung lässt sich öffnen");
        });

        r.add("Gleichzeitige Aufträge für dasselbe Ziel laufen nacheinander und hinterlassen eine gültige Datei", () -> {
            Path dir = Files.createTempDirectory("vs-s14-");
            Path target = dir.resolve("karte.json");
            List<byte[]> versions = List.of(mapBytes(ScenarioLibrary.starter().network()),
                    mapBytes(ScenarioLibrary.byId(ScenarioLibrary.BIKE_ID).network()),
                    mapBytes(ScenarioLibrary.byId(ScenarioLibrary.EMERGENCY_ID).network()));
            List<Thread> threads = new java.util.ArrayList<>();
            List<Throwable> errors = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
            for (int i = 0; i < 6; i++) {
                byte[] v = versions.get(i % 3);
                Thread t = new Thread(() -> {
                    try {
                        new SafeFileWriter().write(target, v, MAP);
                    } catch (Throwable ex) {
                        errors.add(ex);
                    }
                });
                threads.add(t);
                t.start();
            }
            for (Thread t : threads) {
                t.join();
            }
            Check.equal(List.of(), errors, "keine Fehler");
            new ProjectFiles().loadMap(target);
            new ProjectFiles().loadMap(SafeFileWriter.backupOf(target));
            Check.equal(List.of(), leftovers(dir), "keine Reste");
        });
    }
}
