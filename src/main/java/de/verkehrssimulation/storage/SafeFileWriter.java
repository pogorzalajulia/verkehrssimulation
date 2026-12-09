package de.verkehrssimulation.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sicheres Ersetzen einer Projektdatei nach der Speicherentscheidung zu Frage 101 (S14, Abschnitt 8.5):
 * <ol>
 *   <li>Jeder Auftrag schreibt in eine eigene temporäre Datei im Zielordner; Aufträge für dasselbe Ziel laufen
 *       nacheinander.</li>
 *   <li>Die temporäre Datei wird geschlossen, mit dem Projektleser erneut gelesen und fachlich geprüft.</li>
 *   <li>Ist das vorhandene Original gültig, wird es als geprüfte letzte Version gesichert ({@link #backupOf}); die
 *       Sicherung wird dabei ihrerseits über eine temporäre Datei atomar ersetzt. Ein beschädigtes Original ersetzt
 *       nie eine gültige Sicherung.</li>
 *   <li>Die geprüfte Datei ersetzt das Ziel atomar. Unterstützt das Dateisystem das nicht, bricht der Auftrag mit
 *       erhaltenem Original und konkreter Meldung ab.</li>
 * </ol>
 * Bei jedem Fehler bleibt das Original unverändert, die temporäre Datei wird entfernt, und der Auftrag endet mit
 * einer {@link StorageException} – eine misslungene Speicherung erscheint nie als Erfolg. Zu jedem Zeitpunkt liegt
 * damit am Ziel entweder die alte oder die neue gültige Fassung und daneben eine gültige Sicherung.
 */
public final class SafeFileWriter {

    /** Dateizugriffe (austauschbar, damit Tests Schreibfehler reproduzierbar erzwingen können). */
    public interface FileOps {
        /** Legt eine neue, leere temporäre Datei im Ordner an. */
        Path createTemp(Path directory, String prefix) throws IOException;

        /** Schreibt alle Bytes und erzwingt das Ablegen auf dem Datenträger. */
        void write(Path file, byte[] content) throws IOException;

        byte[] read(Path file) throws IOException;

        /** Atomarer Austausch; ersetzt ein vorhandenes Ziel. */
        void moveAtomic(Path from, Path to) throws IOException;

        void deleteIfExists(Path file) throws IOException;

        boolean exists(Path file);

        boolean isDirectory(Path directory);
    }

    /** Prüft eine Datei mit dem Projektleser (Syntax, Format, fachliche Verweise). */
    @FunctionalInterface
    public interface Validator {
        void validate(byte[] content) throws StorageException;
    }

    /**
     * Ergebnis eines erfolgreichen Auftrags.
     *
     * @param backup     Pfad der Sicherung, falls sie in diesem Auftrag aktualisiert wurde, sonst {@code null}
     * @param notes      Hinweise, z. B. dass ein beschädigtes Original nicht gesichert wurde
     */
    public record Outcome(Path target, Path backup, long bytes, List<String> notes) {
    }

    /** Standardzugriffe über {@code java.nio.file}. */
    public static final FileOps SYSTEM = new FileOps() {
        @Override
        public Path createTemp(Path directory, String prefix) throws IOException {
            // Nicht Files.createTempFile: Das legt unter POSIX die Rechte 600 an, die nach dem Verschieben an der
            // Zieldatei blieben. Files.createFile verwendet die üblichen Rechte des Benutzers (umask).
            java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
            for (int attempt = 0; ; attempt++) {
                Path candidate = directory.resolve(prefix + Long.toUnsignedString(random.nextLong(), 36) + ".tmp");
                try {
                    return Files.createFile(candidate);
                } catch (java.nio.file.FileAlreadyExistsException e) {
                    if (attempt >= 20) {
                        throw e;
                    }
                }
            }
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            try (FileChannel ch = FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buf = ByteBuffer.wrap(content);
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
                ch.force(true);
            }
        }

        @Override
        public byte[] read(Path file) throws IOException {
            return Files.readAllBytes(file);
        }

        @Override
        public void moveAtomic(Path from, Path to) throws IOException {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }

        @Override
        public void deleteIfExists(Path file) throws IOException {
            Files.deleteIfExists(file);
        }

        @Override
        public boolean exists(Path file) {
            return Files.exists(file);
        }

        @Override
        public boolean isDirectory(Path directory) {
            return Files.isDirectory(directory);
        }
    };

    private static final ConcurrentHashMap<Path, Object> LOCKS = new ConcurrentHashMap<>();
    private final FileOps ops;

    public SafeFileWriter(FileOps ops) {
        this.ops = ops;
    }

    public SafeFileWriter() {
        this(SYSTEM);
    }

    /** Sicherung zu einer Datei: {@code name.json} → {@code name.sicherung.json} im selben Ordner. */
    public static Path backupOf(Path target) {
        String name = target.getFileName().toString();
        String base = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
        return target.resolveSibling(base + ".sicherung.json");
    }

    /** Schreibt {@code content} sicher nach {@code target}; {@code validator} prüft neue Datei und Original. */
    public Outcome write(Path target, byte[] content, Validator validator) throws StorageException {
        Path absolute = target.toAbsolutePath().normalize();
        Object lock = LOCKS.computeIfAbsent(absolute, k -> new Object());
        synchronized (lock) {
            return writeSerial(absolute, content, validator);
        }
    }

    private Outcome writeSerial(Path target, byte[] content, Validator validator) throws StorageException {
        String file = target.getFileName().toString();
        Path dir = target.getParent();
        if (dir == null || !ops.isDirectory(dir)) {
            throw new StorageException(StorageException.Kind.IO, file, null, "Zielordner " + dir + " existiert nicht");
        }
        List<String> notes = new ArrayList<>();
        Path temp = null;
        Path backupTemp = null;
        Path backupUpdated = null;
        try {
            temp = step(() -> ops.createTemp(dir, "." + file + "."), file, "temporäre Datei anlegen");
            final Path t = temp;
            step(() -> {
                ops.write(t, content);
                return null;
            }, file, "temporäre Datei schreiben");
            byte[] written = step(() -> ops.read(t), file, "temporäre Datei zur Prüfung lesen");
            try {
                validator.validate(written);
            } catch (StorageException ex) {
                throw new StorageException(ex.kind(), file, ex.path(), "geschriebene Datei besteht die Prüfung nicht – Original bleibt "
                        + "unverändert: " + ex.detail(), ex);
            }
            if (ops.exists(target)) {
                byte[] original = step(() -> ops.read(target), file, "vorhandene Datei lesen");
                boolean originalValid;
                try {
                    validator.validate(original);
                    originalValid = true;
                } catch (StorageException ex) {
                    originalValid = false;
                    notes.add("Die vorhandene Datei war ungültig (" + ex.getMessage() + ") und wurde nicht als Sicherung übernommen; "
                            + "eine bestehende Sicherung bleibt erhalten.");
                }
                if (originalValid) {
                    Path backup = backupOf(target);
                    backupTemp = step(() -> ops.createTemp(dir, "." + backup.getFileName() + "."), file, "Sicherung vorbereiten");
                    final Path bt = backupTemp;
                    step(() -> {
                        ops.write(bt, original);
                        return null;
                    }, file, "Sicherung schreiben");
                    byte[] check = step(() -> ops.read(bt), file, "Sicherung prüfen");
                    if (!java.util.Arrays.equals(check, original)) {
                        throw new StorageException(StorageException.Kind.IO, file, null, "Sicherung weicht nach dem Schreiben vom Original ab");
                    }
                    atomic(bt, backup, file, "Sicherung ersetzen");
                    backupTemp = null;
                    backupUpdated = backup;
                }
            }
            atomic(t, target, file, "Datei ersetzen");
            temp = null;
            return new Outcome(target, backupUpdated, content.length, List.copyOf(notes));
        } finally {
            cleanup(temp);
            cleanup(backupTemp);
        }
    }

    private void atomic(Path from, Path to, String file, String what) throws StorageException {
        try {
            ops.moveAtomic(from, to);
        } catch (AtomicMoveNotSupportedException ex) {
            throw new StorageException(StorageException.Kind.IO, file, null, what + ": sicherer (atomarer) Austausch ist auf diesem "
                    + "Dateisystem nicht möglich – Speichern abgebrochen, die gültige Fassung bleibt erhalten", ex);
        } catch (IOException ex) {
            throw new StorageException(StorageException.Kind.IO, file, null, what + " fehlgeschlagen (" + describe(ex)
                    + ") – die gültige Fassung bleibt erhalten", ex);
        }
    }

    private interface Step<T> {
        T run() throws IOException;
    }

    private static <T> T step(Step<T> s, String file, String what) throws StorageException {
        try {
            return s.run();
        } catch (IOException ex) {
            throw new StorageException(StorageException.Kind.IO, file, null, what + " fehlgeschlagen (" + describe(ex)
                    + ") – die gültige Fassung bleibt erhalten", ex);
        }
    }

    private static String describe(IOException ex) {
        if (ex instanceof NoSuchFileException) {
            return "Datei oder Ordner nicht gefunden: " + ex.getMessage();
        }
        if (ex instanceof java.nio.file.AccessDeniedException) {
            return "Zugriff verweigert: " + ex.getMessage();
        }
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    private void cleanup(Path p) {
        if (p != null) {
            try {
                ops.deleteIfExists(p);
            } catch (IOException ignored) {
                // Aufräumen ist nachrangig; die Meldung des eigentlichen Fehlers hat Vorrang.
            }
        }
    }
}
