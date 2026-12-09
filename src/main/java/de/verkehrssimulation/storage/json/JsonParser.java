package de.verkehrssimulation.storage.json;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Strenger JSON-Leser nach RFC 8259 mit Positionsangaben (S14, Abschnitt 8.4). Er prüft nur die Syntax;
 * Projektregeln (Pflichtfelder, Typen, Verweise) prüft die Fachschicht getrennt davon. Abgewiesen werden u. a.
 * doppelte Feldnamen, führende Nullen, Steuerzeichen in Zeichenketten, unvollständige Escapes, Kommentare,
 * nachgestellte Kommas und Inhalt nach dem Dokument. Ein vorangestelltes Byte-Order-Mark wird ignoriert.
 */
public final class JsonParser {

    /** Größte Schachtelungstiefe; schützt vor Stapelüberlauf bei absichtlich tiefen Dateien. */
    public static final int MAX_DEPTH = 200;
    private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    private final String text;
    private int pos;

    private JsonParser(String text) {
        this.text = text;
        this.pos = text.startsWith("﻿") ? 1 : 0;
    }

    /** Liest ein vollständiges Dokument aus UTF-8-Bytes; ungültige Bytefolgen werden mit Byteposition gemeldet. */
    public static JsonValue parse(byte[] utf8) throws JsonSyntaxException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        String decoded;
        try {
            decoded = decoder.decode(ByteBuffer.wrap(utf8)).toString();
        } catch (MalformedInputException ex) {
            throw new JsonSyntaxException("ungültige UTF-8-Bytefolge an Byte " + firstMalformedByte(utf8), -1, -1);
        } catch (CharacterCodingException ex) {
            throw new JsonSyntaxException("Datei ist kein gültiges UTF-8 (" + ex.getMessage() + ")", -1, -1);
        }
        return parse(decoded);
    }

    /** Liest ein vollständiges Dokument aus Text. */
    public static JsonValue parse(String text) throws JsonSyntaxException {
        JsonParser p = new JsonParser(text);
        p.skipWhitespace();
        if (p.pos >= text.length()) {
            throw p.error("leeres Dokument");
        }
        JsonValue value = p.value(0, "$");
        p.skipWhitespace();
        if (p.pos < text.length()) {
            throw p.error("unerwarteter Inhalt nach dem Dokumentende: '" + p.preview() + "'");
        }
        return value;
    }

    static boolean isNumberLiteral(String s) {
        return s != null && NUMBER.matcher(s).matches();
    }

    private static int firstMalformedByte(byte[] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer in = ByteBuffer.wrap(bytes);
        CharBuffer out = CharBuffer.allocate(bytes.length + 1);
        var result = decoder.decode(in, out, true);
        return result.isError() ? in.position() : bytes.length;
    }

    private JsonValue value(int depth, String path) throws JsonSyntaxException {
        if (depth > MAX_DEPTH) {
            throw error("Schachtelung tiefer als " + MAX_DEPTH + " Ebenen");
        }
        if (pos >= text.length()) {
            throw error("Dokument endet unerwartet (Wert erwartet)");
        }
        char c = text.charAt(pos);
        return switch (c) {
            case '{' -> object(depth, path);
            case '[' -> array(depth, path);
            case '"' -> new JsonValue.Str(string());
            case 't' -> literal("true", JsonValue.of(true));
            case 'f' -> literal("false", JsonValue.of(false));
            case 'n' -> literal("null", JsonValue.NULL);
            default -> {
                if (c == '-' || (c >= '0' && c <= '9')) {
                    yield number();
                }
                throw error("unerwartetes Zeichen '" + printable(c) + "' (Wert erwartet)");
            }
        };
    }

    private JsonValue.Obj object(int depth, String path) throws JsonSyntaxException {
        pos++; // {
        LinkedHashMap<String, JsonValue> fields = new LinkedHashMap<>();
        skipWhitespace();
        if (peek() == '}') {
            pos++;
            return new JsonValue.Obj(fields);
        }
        while (true) {
            skipWhitespace();
            if (peek() != '"') {
                throw error(peek() == '}' ? "nachgestelltes Komma vor '}'" : "Feldname in Anführungszeichen erwartet");
            }
            int keyPos = pos;
            String key = string();
            if (fields.containsKey(key)) {
                throw new JsonSyntaxException("doppeltes Feld '" + key + "' in " + path, lineAt(keyPos), columnAt(keyPos));
            }
            skipWhitespace();
            expect(':', "':' nach dem Feldnamen erwartet");
            skipWhitespace();
            fields.put(key, value(depth + 1, path + "." + key));
            skipWhitespace();
            char c = peek();
            if (c == ',') {
                pos++;
                continue;
            }
            if (c == '}') {
                pos++;
                return new JsonValue.Obj(fields);
            }
            throw error("',' oder '}' erwartet");
        }
    }

    private JsonValue.Arr array(int depth, String path) throws JsonSyntaxException {
        pos++; // [
        List<JsonValue> items = new ArrayList<>();
        skipWhitespace();
        if (peek() == ']') {
            pos++;
            return new JsonValue.Arr(items);
        }
        while (true) {
            skipWhitespace();
            if (peek() == ']') {
                throw error("nachgestelltes Komma vor ']'");
            }
            items.add(value(depth + 1, path + "[" + items.size() + "]"));
            skipWhitespace();
            char c = peek();
            if (c == ',') {
                pos++;
                continue;
            }
            if (c == ']') {
                pos++;
                return new JsonValue.Arr(items);
            }
            throw error("',' oder ']' erwartet");
        }
    }

    private String string() throws JsonSyntaxException {
        int start = pos;
        pos++; // "
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= text.length()) {
                throw new JsonSyntaxException("Zeichenkette ab Zeile " + lineAt(start) + ", Spalte " + columnAt(start) + " nicht beendet",
                        line(), column());
            }
            char c = text.charAt(pos);
            if (c == '"') {
                pos++;
                return sb.toString();
            }
            if (c < 0x20) {
                throw error("Steuerzeichen U+" + String.format("%04X", (int) c) + " in Zeichenkette (muss maskiert werden)");
            }
            if (c != '\\') {
                sb.append(c);
                pos++;
                continue;
            }
            if (pos + 1 >= text.length()) {
                throw error("unvollständige Escape-Sequenz");
            }
            char e = text.charAt(pos + 1);
            switch (e) {
                case '"' -> sb.append('"');
                case '\\' -> sb.append('\\');
                case '/' -> sb.append('/');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    if (pos + 6 > text.length()) {
                        throw error("unvollständige Escape-Sequenz \\u");
                    }
                    String hex = text.substring(pos + 2, pos + 6);
                    if (!hex.matches("[0-9a-fA-F]{4}")) {
                        throw error("ungültige Escape-Sequenz \\u" + hex);
                    }
                    sb.append((char) Integer.parseInt(hex, 16));
                    pos += 4;
                }
                default -> throw error("ungültige Escape-Sequenz \\" + printable(e));
            }
            pos += 2;
        }
    }

    private JsonValue.Num number() throws JsonSyntaxException {
        int start = pos;
        while (pos < text.length() && "+-0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
            pos++;
        }
        String literal = text.substring(start, pos);
        if (!isNumberLiteral(literal)) {
            pos = start;
            throw error("ungültige Zahl '" + literal + "'"
                    + (literal.matches("-?0[0-9].*") ? " (führende Null)" : ""));
        }
        return new JsonValue.Num(literal);
    }

    private JsonValue literal(String word, JsonValue value) throws JsonSyntaxException {
        if (!text.startsWith(word, pos)) {
            throw error("unbekanntes Wort '" + preview() + "' (erlaubt: true, false, null)");
        }
        pos += word.length();
        return value;
    }

    private void expect(char c, String message) throws JsonSyntaxException {
        if (peek() != c) {
            throw error(message);
        }
        pos++;
    }

    private char peek() {
        return pos < text.length() ? text.charAt(pos) : '\0';
    }

    private void skipWhitespace() throws JsonSyntaxException {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else if (c == '/' && pos + 1 < text.length() && (text.charAt(pos + 1) == '/' || text.charAt(pos + 1) == '*')) {
                throw error("Kommentare sind in JSON nicht erlaubt");
            } else {
                return;
            }
        }
    }

    private String preview() {
        int end = Math.min(text.length(), pos + 12);
        return text.substring(pos, end).replace('\n', ' ');
    }

    private static String printable(char c) {
        return c < 0x20 ? String.format("U+%04X", (int) c) : String.valueOf(c);
    }

    private int line() {
        return lineAt(pos);
    }

    private int column() {
        return columnAt(pos);
    }

    /** Zeile (1-basiert) einer Position; nur für Fehlermeldungen berechnet. */
    private int lineAt(int p) {
        int line = 1;
        for (int i = 0; i < p && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private int columnAt(int p) {
        if (p == 0) {
            return 1;
        }
        int lineStart = text.lastIndexOf('\n', Math.min(text.length(), p) - 1);
        return p - lineStart;
    }

    private JsonSyntaxException error(String message) {
        return new JsonSyntaxException(message, line(), column());
    }
}
