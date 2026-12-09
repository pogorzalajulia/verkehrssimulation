package de.verkehrssimulation.storage.json;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Schreibt JSON als UTF-8 mit Einrückung (S14). Kurze Objekte und Listen (bis {@value #INLINE_LIMIT} Zeichen, z. B.
 * Koordinatenpaare oder ein Knoten) stehen in einer Zeile, alles andere eingerückt. Nicht-ASCII-Zeichen wie Umlaute
 * bleiben lesbar; maskiert werden Anführungszeichen, Rückstrich, Steuerzeichen und einzelne Ersatzzeichen (Surrogates).
 */
public final class JsonWriter {

    /** Höchstlänge einer einzeiligen Darstellung. */
    public static final int INLINE_LIMIT = 100;

    private JsonWriter() {
    }

    /** Dokument mit Einrückung und abschließendem Zeilenumbruch. */
    public static String pretty(JsonValue value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0);
        return sb.append('\n').toString();
    }

    public static byte[] prettyUtf8(JsonValue value) {
        return pretty(value).getBytes(StandardCharsets.UTF_8);
    }

    /** Einzeilige Darstellung (für Meldungen und Vergleiche). */
    public static String compact(JsonValue value) {
        StringBuilder sb = new StringBuilder();
        compact(sb, value);
        return sb.toString();
    }

    private static void write(StringBuilder sb, JsonValue value, int indent) {
        switch (value) {
            case JsonValue.Obj o -> {
                if (o.fields().isEmpty()) {
                    sb.append("{}");
                    return;
                }
                String inline = inlineOrNull(o);
                if (inline != null) {
                    sb.append(inline);
                    return;
                }
                sb.append("{\n");
                int i = 0;
                for (Map.Entry<String, JsonValue> e : o.fields().entrySet()) {
                    indent(sb, indent + 1);
                    string(sb, e.getKey());
                    sb.append(": ");
                    write(sb, e.getValue(), indent + 1);
                    sb.append(++i < o.fields().size() ? ",\n" : "\n");
                }
                indent(sb, indent);
                sb.append('}');
            }
            case JsonValue.Arr a -> {
                if (a.items().isEmpty()) {
                    sb.append("[]");
                    return;
                }
                String inline = inlineOrNull(a);
                if (inline != null) {
                    sb.append(inline);
                    return;
                }
                if (a.items().stream().allMatch(v -> !(v instanceof JsonValue.Obj) && !(v instanceof JsonValue.Arr))) {
                    wrapScalars(sb, a, indent);
                    return;
                }
                sb.append("[\n");
                for (int i = 0; i < a.items().size(); i++) {
                    indent(sb, indent + 1);
                    write(sb, a.items().get(i), indent + 1);
                    sb.append(i + 1 < a.items().size() ? ",\n" : "\n");
                }
                indent(sb, indent);
                sb.append(']');
            }
            default -> compact(sb, value);
        }
    }

    /** Lange Listen einfacher Werte (z. B. Zeitreihen) mehrere Werte je Zeile, umbrochen bei der Zeilenbreite. */
    private static void wrapScalars(StringBuilder sb, JsonValue.Arr a, int indent) {
        sb.append("[\n");
        indent(sb, indent + 1);
        int column = 2 * (indent + 1);
        for (int i = 0; i < a.items().size(); i++) {
            String item = compact(a.items().get(i)) + (i + 1 < a.items().size() ? "," : "");
            if (column > 2 * (indent + 1) && column + 1 + item.length() > INLINE_LIMIT + 2 * (indent + 1)) {
                sb.append('\n');
                indent(sb, indent + 1);
                column = 2 * (indent + 1);
            } else if (column > 2 * (indent + 1)) {
                sb.append(' ');
                column++;
            }
            sb.append(item);
            column += item.length();
        }
        sb.append('\n');
        indent(sb, indent);
        sb.append(']');
    }

    /** Einzeilig, wenn kurz genug und höchstens eine Ebene Verschachtelung enthalten ist. */
    private static String inlineOrNull(JsonValue value) {
        if (nesting(value) > 2) {
            return null;
        }
        String s = compact(value);
        return s.length() <= INLINE_LIMIT ? s : null;
    }

    private static int nesting(JsonValue value) {
        int inner = 0;
        if (value instanceof JsonValue.Obj o) {
            for (JsonValue v : o.fields().values()) {
                inner = Math.max(inner, nesting(v));
            }
            return inner + 1;
        }
        if (value instanceof JsonValue.Arr a) {
            for (JsonValue v : a.items()) {
                inner = Math.max(inner, nesting(v));
            }
            return inner + 1;
        }
        return 0;
    }

    private static void compact(StringBuilder sb, JsonValue value) {
        switch (value) {
            case JsonValue.Obj o -> {
                sb.append('{');
                int i = 0;
                for (Map.Entry<String, JsonValue> e : o.fields().entrySet()) {
                    if (i++ > 0) {
                        sb.append(", ");
                    }
                    string(sb, e.getKey());
                    sb.append(": ");
                    compact(sb, e.getValue());
                }
                sb.append('}');
            }
            case JsonValue.Arr a -> {
                sb.append('[');
                for (int i = 0; i < a.items().size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    compact(sb, a.items().get(i));
                }
                sb.append(']');
            }
            case JsonValue.Str s -> string(sb, s.value());
            case JsonValue.Num n -> sb.append(n.text());
            case JsonValue.Bool b -> sb.append(b.value());
            case JsonValue.Null ignored -> sb.append("null");
        }
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    boolean loneSurrogate = Character.isSurrogate(c) && !(Character.isHighSurrogate(c) && i + 1 < s.length()
                            && Character.isLowSurrogate(s.charAt(i + 1)));
                    if (Character.isHighSurrogate(c) && !loneSurrogate) {
                        sb.append(c).append(s.charAt(++i));
                    } else if (c < 0x20 || loneSurrogate) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    private static void indent(StringBuilder sb, int level) {
        sb.append("  ".repeat(level));
    }
}
