package de.verkehrssimulation.storage;

import de.verkehrssimulation.storage.json.JsonValue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Typgeprüfter Zugriff auf ein JSON-Objekt mit Pfadangabe (S14). Jedes gelesene Feld wird vermerkt;
 * {@link #done()} weist danach jedes nicht vorgesehene Feld mit Pfad zurück – so erzeugt ein Tippfehler wie
 * {@code speedLimitKh} keine stillschweigend andere Simulation (Abschnitt 8.5, Version 1).
 */
public final class Fields {

    private final JsonValue.Obj object;
    private final String path;
    private final Set<String> used = new HashSet<>();

    private Fields(JsonValue.Obj object, String path) {
        this.object = object;
        this.path = path;
    }

    /** Zugriff auf einen Wert, der ein Objekt sein muss. */
    public static Fields of(JsonValue value, String path) throws StorageException {
        if (!(value instanceof JsonValue.Obj o)) {
            throw schema(path, "Objekt erwartet, gefunden " + describe(value));
        }
        return new Fields(o, path);
    }

    public String path() {
        return path;
    }

    public String path(String name) {
        return path + "." + name;
    }

    public boolean has(String name) {
        return object.fields().containsKey(name);
    }

    /** Pflichtfeld als Rohwert. */
    public JsonValue raw(String name) throws StorageException {
        used.add(name);
        JsonValue v = object.get(name);
        if (v == null) {
            throw schema(path(name), "Pflichtfeld fehlt");
        }
        return v;
    }

    /** Optionales Feld als Rohwert oder {@code null}, wenn es fehlt. */
    public JsonValue optRaw(String name) {
        used.add(name);
        return object.get(name);
    }

    public String string(String name) throws StorageException {
        JsonValue v = raw(name);
        if (v instanceof JsonValue.Str s) {
            return s.value();
        }
        throw schema(path(name), "Zeichenkette erwartet, gefunden " + describe(v));
    }

    /** Zeichenkette oder {@code null} (fehlendes Feld oder JSON {@code null}). */
    public String optString(String name) throws StorageException {
        JsonValue v = optRaw(name);
        if (v == null || v instanceof JsonValue.Null) {
            return null;
        }
        if (v instanceof JsonValue.Str s) {
            return s.value();
        }
        throw schema(path(name), "Zeichenkette erwartet, gefunden " + describe(v));
    }

    /** Stabile ID nach Projektregel (Buchstaben, Ziffern, Bindestrich, Unterstrich, Punkt). */
    public String id(String name) throws StorageException {
        String s = string(name);
        if (!de.verkehrssimulation.common.Require.isValidId(s)) {
            throw content(path(name), "ungültige ID '" + s + "'");
        }
        return s;
    }

    public double number(String name) throws StorageException {
        return toDouble(raw(name), path(name));
    }

    /** Zahl im geschlossenen Bereich [min, max]. */
    public double number(String name, double min, double max, String unit) throws StorageException {
        double d = number(name);
        if (d < min || d > max) {
            throw schema(path(name), "Wert " + JsonValue.of(d).text() + " " + unit + " liegt außerhalb von "
                    + JsonValue.of(min).text() + "–" + JsonValue.of(max).text() + " " + unit);
        }
        return d;
    }

    /** Zahl oder {@code NaN}, wenn das Feld fehlt oder {@code null} ist. */
    public double optNumber(String name) throws StorageException {
        JsonValue v = optRaw(name);
        return v == null || v instanceof JsonValue.Null ? Double.NaN : toDouble(v, path(name));
    }

    public long integer(String name) throws StorageException {
        return toLong(raw(name), path(name));
    }

    public long integer(String name, long min, long max) throws StorageException {
        long v = integer(name);
        if (v < min || v > max) {
            throw schema(path(name), "Wert " + v + " liegt außerhalb von " + min + "–" + max);
        }
        return v;
    }

    public long optInteger(String name, long fallback) throws StorageException {
        JsonValue v = optRaw(name);
        return v == null ? fallback : toLong(v, path(name));
    }

    public boolean bool(String name) throws StorageException {
        JsonValue v = raw(name);
        if (v instanceof JsonValue.Bool b) {
            return b.value();
        }
        throw schema(path(name), "true oder false erwartet, gefunden " + describe(v));
    }

    public boolean optBool(String name, boolean fallback) throws StorageException {
        JsonValue v = optRaw(name);
        if (v == null) {
            return fallback;
        }
        if (v instanceof JsonValue.Bool b) {
            return b.value();
        }
        throw schema(path(name), "true oder false erwartet, gefunden " + describe(v));
    }

    public <E extends Enum<E>> E enumValue(String name, Class<E> type) throws StorageException {
        return toEnum(raw(name), path(name), type);
    }

    public <E extends Enum<E>> E optEnum(String name, Class<E> type, E fallback) throws StorageException {
        JsonValue v = optRaw(name);
        return v == null ? fallback : toEnum(v, path(name), type);
    }

    public Fields object(String name) throws StorageException {
        return of(raw(name), path(name));
    }

    /** Pflichtliste. */
    public List<JsonValue> array(String name) throws StorageException {
        JsonValue v = raw(name);
        if (v instanceof JsonValue.Arr a) {
            return a.items();
        }
        throw schema(path(name), "Liste erwartet, gefunden " + describe(v));
    }

    /** Optionale Liste; ein fehlendes Feld wird in Version 1 als leere Liste gelesen (Abschnitt 8.5). */
    public List<JsonValue> optArray(String name) throws StorageException {
        JsonValue v = optRaw(name);
        if (v == null) {
            return List.of();
        }
        if (v instanceof JsonValue.Arr a) {
            return a.items();
        }
        throw schema(path(name), "Liste erwartet, gefunden " + describe(v));
    }

    /** Liste von Objekten; Pfade lauten {@code …name[i]}. */
    public List<Fields> objects(String name, boolean required) throws StorageException {
        List<JsonValue> items = required ? array(name) : optArray(name);
        List<Fields> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            out.add(of(items.get(i), path(name) + "[" + i + "]"));
        }
        return out;
    }

    /** Liste von Zeichenketten. */
    public List<String> strings(String name, boolean required) throws StorageException {
        List<JsonValue> items = required ? array(name) : optArray(name);
        List<String> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            if (!(items.get(i) instanceof JsonValue.Str s)) {
                throw schema(path(name) + "[" + i + "]", "Zeichenkette erwartet, gefunden " + describe(items.get(i)));
            }
            out.add(s.value());
        }
        return out;
    }

    /** Weist Felder zurück, die das Format an dieser Stelle nicht kennt. */
    public void done() throws StorageException {
        for (String name : object.fields().keySet()) {
            if (!used.contains(name)) {
                throw schema(path(name), "unbekanntes Feld '" + name + "' (in Formatversion " + FileKind.SCHEMA_VERSION
                        + " nicht vorgesehen; Tippfehler?)");
            }
        }
    }

    // ===== Umwandlungen =================================================================

    static double toDouble(JsonValue v, String path) throws StorageException {
        if (v instanceof JsonValue.Num n) {
            double d = n.asDouble();
            if (!Double.isFinite(d)) {
                throw schema(path, "Zahl " + n.text() + " ist zu groß");
            }
            return d;
        }
        throw schema(path, "Zahl erwartet, gefunden " + describe(v));
    }

    static long toLong(JsonValue v, String path) throws StorageException {
        if (v instanceof JsonValue.Num n) {
            Long l = n.asLongOrNull();
            if (l == null) {
                throw schema(path, "ganze Zahl erwartet, gefunden " + n.text());
            }
            return l;
        }
        throw schema(path, "ganze Zahl erwartet, gefunden " + describe(v));
    }

    static <E extends Enum<E>> E toEnum(JsonValue v, String path, Class<E> type) throws StorageException {
        if (v instanceof JsonValue.Str s) {
            for (E e : type.getEnumConstants()) {
                if (e.name().equals(s.value())) {
                    return e;
                }
            }
            StringBuilder allowed = new StringBuilder();
            for (E e : type.getEnumConstants()) {
                allowed.append(allowed.isEmpty() ? "" : ", ").append(e.name());
            }
            throw schema(path, "unbekannter Wert \"" + s.value() + "\" (erlaubt: " + allowed + ")");
        }
        throw schema(path, "Aufzählungswert als Zeichenkette erwartet, gefunden " + describe(v));
    }

    static String describe(JsonValue v) {
        return switch (v) {
            case JsonValue.Obj o -> "ein Objekt";
            case JsonValue.Arr a -> "eine Liste";
            case JsonValue.Str s -> "die Zeichenkette \"" + s.value() + "\"";
            case JsonValue.Num n -> "die Zahl " + n.text();
            case JsonValue.Bool b -> "den Wahrheitswert " + b.value();
            case JsonValue.Null n -> "null";
        };
    }

    static StorageException schema(String path, String detail) {
        return new StorageException(StorageException.Kind.SCHEMA, null, path, detail);
    }

    static StorageException content(String path, String detail) {
        return new StorageException(StorageException.Kind.CONTENT, null, path, detail);
    }
}
