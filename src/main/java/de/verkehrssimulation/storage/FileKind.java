package de.verkehrssimulation.storage;

import de.verkehrssimulation.storage.json.JsonValue;

/**
 * Die drei Dokumentarten nach Abschnitt 8.3 mit ihrem Dateikennzeichen {@code kind}. Jede Datei beginnt mit
 * {@code "kind"} und {@code "schemaVersion"}; diese Programmversion liest und schreibt Version {@value #SCHEMA_VERSION}.
 */
public enum FileKind {
    MAP("map", "Karte"),
    STATE("state", "Simulationsstand"),
    RESULT("result", "Ergebnis");

    /** Unterstützte Formatversion. */
    public static final int SCHEMA_VERSION = 1;

    private final String key;
    private final String label;

    FileKind(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    /**
     * Prüft Dateikennzeichen und Version, bevor der Inhalt gelesen wird. Eine höhere Version wird mit gelieferter und
     * unterstützter Nummer abgewiesen; eine Migration früherer Versionen ist in Version 1 noch nicht nötig.
     */
    public static FileKind check(JsonValue root, FileKind expected) throws StorageException {
        if (!(root instanceof JsonValue.Obj obj)) {
            throw new StorageException(StorageException.Kind.SCHEMA, null, "$", "Dokument muss ein JSON-Objekt sein");
        }
        JsonValue kind = obj.get("kind");
        if (!(kind instanceof JsonValue.Str s)) {
            throw new StorageException(StorageException.Kind.VERSION, null, "$.kind",
                    "Dateikennzeichen fehlt (erwartet \"" + expected.key + "\")");
        }
        FileKind found = null;
        for (FileKind k : values()) {
            if (k.key.equals(s.value())) {
                found = k;
            }
        }
        if (found != expected) {
            throw new StorageException(StorageException.Kind.VERSION, null, "$.kind", "Datei ist "
                    + (found == null ? "von unbekannter Art \"" + s.value() + "\"" : "ein(e) " + found.label)
                    + ", erwartet wird ein(e) " + expected.label + " (\"" + expected.key + "\")");
        }
        JsonValue version = obj.get("schemaVersion");
        Long v = version instanceof JsonValue.Num n ? n.asLongOrNull() : null;
        if (v == null) {
            throw new StorageException(StorageException.Kind.VERSION, null, "$.schemaVersion", "Formatversion fehlt oder ist keine ganze Zahl");
        }
        if (v != SCHEMA_VERSION) {
            throw new StorageException(StorageException.Kind.VERSION, null, "$.schemaVersion", "Formatversion " + v
                    + " wird nicht unterstützt (geliefert: " + v + ", unterstützt: " + SCHEMA_VERSION + ")");
        }
        return found;
    }
}
