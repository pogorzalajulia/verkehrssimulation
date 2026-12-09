package de.verkehrssimulation.storage;

/**
 * Fehler beim Lesen, Prüfen oder Schreiben einer Projektdatei (S14, Abschnitt 8.4). Die Meldung nennt Datei,
 * Pfad im Dokument (z. B. {@code $.edges[1].to}) bzw. Zeile und Spalte und den konkreten Befund. Eine
 * {@code StorageException} verändert nie eine aktive Simulation.
 */
public final class StorageException extends Exception {

    private static final long serialVersionUID = 1L;

    /** Art des Fehlers für Anzeige und Tests. */
    public enum Kind {
        /** Datei nicht lesbar oder nicht schreibbar. */
        IO("Dateizugriffsfehler"),
        /** JSON-Syntax oder UTF-8-Kodierung. */
        SYNTAX("Syntaxfehler"),
        /** Dateikennzeichen oder Version passt nicht. */
        VERSION("Versionsfehler"),
        /** Pflichtfeld, Typ, Wertebereich, unbekanntes Feld. */
        SCHEMA("Formatfehler"),
        /** Verweis, Geometrie oder Fachregel (z. B. Kartenprüfung). */
        CONTENT("Inhaltsfehler"),
        /** Nachgerechneter Stand weicht vom gespeicherten Abbild ab. */
        REPLAY("Fortsetzungsfehler");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final Kind kind;
    private final String file;
    private final String path;
    private final String detail;

    public StorageException(Kind kind, String file, String path, String detail) {
        super(compose(kind, file, path, detail));
        this.kind = kind;
        this.file = file;
        this.path = path;
        this.detail = detail;
    }

    public StorageException(Kind kind, String file, String path, String detail, Throwable cause) {
        this(kind, file, path, detail);
        initCause(cause);
    }

    private static String compose(Kind kind, String file, String path, String detail) {
        StringBuilder sb = new StringBuilder(kind.label());
        if (file != null) {
            sb.append(" in ").append(file);
        }
        if (path != null) {
            sb.append(" bei ").append(path);
        }
        return sb.append(": ").append(detail).toString();
    }

    public Kind kind() {
        return kind;
    }

    public String file() {
        return file;
    }

    /** Pfad im Dokument oder {@code null} (z. B. bei Syntaxfehlern mit Zeile/Spalte im Text). */
    public String path() {
        return path;
    }

    public String detail() {
        return detail;
    }

    /** Dieselbe Meldung mit Dateinamen (der Leser kennt die Datei erst beim Aufruf). */
    public StorageException inFile(String fileName) {
        StorageException e = new StorageException(kind, fileName, path, detail);
        if (getCause() != null) {
            e.initCause(getCause());
        }
        return e;
    }
}
