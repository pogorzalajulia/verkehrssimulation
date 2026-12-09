package de.verkehrssimulation.storage.json;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Unveränderlicher JSON-Wert nach RFC 8259 (S14, Abschnitt 8.4). Objekte behalten die Reihenfolge ihrer Felder,
 * damit geschriebene Dateien stabil und gut lesbar bleiben. Zahlen behalten ihren Text; so geht beim Lesen und
 * Schreiben keine Stelle verloren, und erst die Fachschicht entscheidet, ob eine ganze Zahl verlangt ist.
 */
public sealed interface JsonValue permits JsonValue.Obj, JsonValue.Arr, JsonValue.Str, JsonValue.Num, JsonValue.Bool,
        JsonValue.Null {

    /** Objekt mit Feldern in Einfügereihenfolge; Feldnamen sind eindeutig. */
    record Obj(Map<String, JsonValue> fields) implements JsonValue {
        public Obj {
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        }

        public JsonValue get(String name) {
            return fields.get(name);
        }
    }

    /** Liste. */
    record Arr(List<JsonValue> items) implements JsonValue {
        public Arr {
            items = List.copyOf(items);
        }
    }

    /** Zeichenkette (bereits entschlüsselt). */
    record Str(String value) implements JsonValue {
        public Str {
            if (value == null) {
                throw new IllegalArgumentException("Zeichenkette darf nicht null sein (dafür gibt es JSON null)");
            }
        }
    }

    /** Zahl mit ihrem Text nach JSON-Grammatik. */
    record Num(String text) implements JsonValue {
        public Num {
            if (!JsonParser.isNumberLiteral(text)) {
                throw new IllegalArgumentException("keine gültige JSON-Zahl: " + text);
            }
        }

        public double asDouble() {
            return Double.parseDouble(text);
        }

        /** Ganze Zahl ohne Nachkommaanteil im Wertebereich von {@code long}, sonst {@code null}. */
        public Long asLongOrNull() {
            try {
                BigDecimal d = new BigDecimal(text);
                return d.stripTrailingZeros().scale() <= 0 ? d.longValueExact() : null;
            } catch (ArithmeticException ex) {
                return null;
            }
        }

        public BigDecimal asDecimal() {
            return new BigDecimal(text);
        }
    }

    /** Wahrheitswert. */
    record Bool(boolean value) implements JsonValue {
    }

    /** JSON {@code null}. */
    record Null() implements JsonValue {
    }

    /** Das einzige benötigte {@code null}-Exemplar. */
    Null NULL = new Null();

    // ===== Fabriken =====================================================================

    static Str of(String value) {
        return new Str(value);
    }

    static Bool of(boolean value) {
        return new Bool(value);
    }

    static Num of(long value) {
        return new Num(Long.toString(value));
    }

    /**
     * Gleitkommazahl verlustfrei: ganze Werte ohne Nachkommastellen, sonst die kürzeste Darstellung, die beim
     * Einlesen exakt denselben {@code double} ergibt. {@code -0.0} bleibt erhalten. Nicht endliche Werte sind in
     * JSON nicht darstellbar und werden abgewiesen.
     */
    static Num of(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("nicht endliche Zahl " + value + " ist in JSON nicht darstellbar");
        }
        if (value == Math.rint(value) && Math.abs(value) < 1e15 && !(value == 0.0 && 1.0 / value < 0)) {
            return new Num(Long.toString((long) value));
        }
        return new Num(Double.toString(value));
    }

    /** Wie {@link #of(double)}, aber ein fehlender Wert ({@code NaN}) wird zu {@code null}. */
    static JsonValue ofNullable(double value) {
        return Double.isNaN(value) ? NULL : of(value);
    }

    static Arr array(List<? extends JsonValue> items) {
        return new Arr(new ArrayList<>(items));
    }

    static Builder object() {
        return new Builder();
    }

    /** Schreibhilfe für Objekte in fester Feldreihenfolge. */
    final class Builder {
        private final LinkedHashMap<String, JsonValue> fields = new LinkedHashMap<>();

        public Builder put(String name, JsonValue value) {
            if (fields.containsKey(name)) {
                throw new IllegalArgumentException("Feld '" + name + "' doppelt");
            }
            fields.put(name, value == null ? NULL : value);
            return this;
        }

        public Builder put(String name, String value) {
            return put(name, value == null ? NULL : of(value));
        }

        public Builder put(String name, long value) {
            return put(name, of(value));
        }

        public Builder put(String name, double value) {
            return put(name, of(value));
        }

        public Builder put(String name, boolean value) {
            return put(name, of(value));
        }

        /** Feld nur schreiben, wenn {@code condition} gilt (optionale Felder mit Standardwert). */
        public Builder putIf(boolean condition, String name, JsonValue value) {
            return condition ? put(name, value) : this;
        }

        public Obj build() {
            return new Obj(fields);
        }
    }

    // ===== Vergleich ====================================================================

    /** Erste Abweichung zweier Werte: Pfad und beide Werte in einzeiliger Darstellung. */
    record Difference(String path, String expected, String actual) {
    }

    /**
     * Fachlicher Vergleich zweier Werte: Zahlen nach Wert ({@code 1.50} = {@code 1.5}), Objekte unabhängig von der
     * Feldreihenfolge. Liefert {@code null} bei Gleichheit, sonst die erste Abweichung in Dokumentreihenfolge.
     */
    static Difference firstDifference(JsonValue expected, JsonValue actual, String path) {
        if (expected instanceof Num a && actual instanceof Num b) {
            return a.asDecimal().compareTo(b.asDecimal()) == 0 ? null : new Difference(path, a.text(), b.text());
        }
        if (expected instanceof Obj a && actual instanceof Obj b) {
            for (Map.Entry<String, JsonValue> e : a.fields().entrySet()) {
                JsonValue other = b.get(e.getKey());
                if (other == null) {
                    return new Difference(path + "." + e.getKey(), JsonWriter.compact(e.getValue()), "(fehlt)");
                }
                Difference d = firstDifference(e.getValue(), other, path + "." + e.getKey());
                if (d != null) {
                    return d;
                }
            }
            for (Map.Entry<String, JsonValue> e : b.fields().entrySet()) {
                if (!a.fields().containsKey(e.getKey())) {
                    return new Difference(path + "." + e.getKey(), "(fehlt)", JsonWriter.compact(e.getValue()));
                }
            }
            return null;
        }
        if (expected instanceof Arr a && actual instanceof Arr b) {
            int n = Math.min(a.items().size(), b.items().size());
            for (int i = 0; i < n; i++) {
                Difference d = firstDifference(a.items().get(i), b.items().get(i), path + "[" + i + "]");
                if (d != null) {
                    return d;
                }
            }
            return a.items().size() == b.items().size() ? null
                    : new Difference(path, a.items().size() + " Einträge", b.items().size() + " Einträge");
        }
        return expected.equals(actual) ? null : new Difference(path, shorten(JsonWriter.compact(expected)), shorten(JsonWriter.compact(actual)));
    }

    private static String shorten(String s) {
        return s.length() <= 160 ? s : s.substring(0, 157) + "…";
    }
}
