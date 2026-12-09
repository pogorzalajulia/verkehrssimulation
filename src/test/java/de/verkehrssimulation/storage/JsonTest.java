package de.verkehrssimulation.storage;

import de.verkehrssimulation.storage.json.JsonParser;
import de.verkehrssimulation.storage.json.JsonSyntaxException;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;

/** S14: JSON-Leser und -Schreiber der Standardbibliothek – Syntax getrennt von Projektregeln, mit Positionen. */
public final class JsonTest {

    private JsonTest() {
    }

    static JsonSyntaxException syntaxError(String text) {
        return Check.throwsException(JsonSyntaxException.class, () -> JsonParser.parse(text), "Syntaxfehler erwartet: " + text);
    }

    public static void register(TestRegistry r) {
        r.add("Zeichenketten mit Umlauten, Anführungszeichen, Rückstrich, Steuerzeichen und Emoji überstehen den Rundlauf", () -> {
            String original = "Größenweg \"Süd\" \\ Tab\tZeile\nEnde ½ – „Brücke“ 😀 \u0001";
            JsonValue v = JsonValue.object().put("name", original).build();
            String text = JsonWriter.pretty(v);
            Check.contains(text, "Größenweg \\\"Süd\\\" \\\\ Tab\\tZeile\\nEnde", "lesbar maskiert, Umlaute bleiben");
            Check.contains(text, "\\u0001", "Steuerzeichen als \\u-Folge");
            JsonValue back = JsonParser.parse(text.getBytes(StandardCharsets.UTF_8));
            Check.equal(original, ((JsonValue.Str) ((JsonValue.Obj) back).get("name")).value(), "identisch nach dem Rundlauf");
            JsonValue escaped = JsonParser.parse("\"\\u00e4\\u00F6\\/\\ud83d\\ude00\"");
            Check.equal("äö/😀", ((JsonValue.Str) escaped).value(), "\\u-Folgen einschließlich Ersatzpaar");
            Check.contains(JsonWriter.compact(JsonValue.of("x\uD800y")), "\\ud800", "einzelnes Ersatzzeichen wird maskiert");
        });

        r.add("Zahlen: ganze Werte ohne Nachkommastellen, Gleitkommazahlen bitgenau, -0.0 bleibt, NaN ist nicht darstellbar", () -> {
            Check.equal("50", JsonValue.of(50.0).text(), "ganzer Wert");
            Check.equal("-0.0", JsonValue.of(-0.0).text(), "negative Null");
            Random random = new Random(14);
            for (int i = 0; i < 2000; i++) {
                double d = (random.nextDouble() - 0.5) * Math.pow(10, random.nextInt(30) - 15);
                String text = JsonWriter.compact(JsonValue.of(d));
                double back = ((JsonValue.Num) JsonParser.parse(text)).asDouble();
                Check.isTrue(Double.doubleToRawLongBits(d) == Double.doubleToRawLongBits(back), "bitgenau: " + d);
            }
            Check.equal(15.0, ((JsonValue.Num) JsonParser.parse("1.5e1")).asDouble(), "Exponent");
            Check.equal(null, ((JsonValue.Num) JsonParser.parse("2.5")).asLongOrNull(), "2,5 ist keine ganze Zahl");
            Check.equal(3L, ((JsonValue.Num) JsonParser.parse("3.0")).asLongOrNull(), "3.0 ist ganzzahlig");
            Check.throwsException(IllegalArgumentException.class, () -> JsonValue.of(Double.NaN), "NaN abgewiesen");
            Check.equal(JsonValue.NULL, JsonValue.ofNullable(Double.NaN), "fehlender Wert als null");
        });

        r.add("Syntaxfehler nennen Zeile und Spalte: Zeichenkette, Zahl, Komma, Klammer, Wort, Kommentar, Restinhalt", () -> {
            JsonSyntaxException e = syntaxError("{\n  \"a\": 1,\n  \"b\": \"offen\n}");
            Check.equal(3, e.line(), "Zeile des Steuerzeichens");
            Check.contains(e.getMessage(), "Steuerzeichen U+000A", "Zeilenumbruch in Zeichenkette");
            Check.contains(syntaxError("{\"a\": 01}").getMessage(), "führende Null", "führende Null");
            Check.contains(syntaxError("[1, 2,]").getMessage(), "nachgestelltes Komma", "Komma vor ]");
            Check.contains(syntaxError("{\"a\": 1,}").getMessage(), "nachgestelltes Komma", "Komma vor }");
            Check.contains(syntaxError("{\"a\": tru}").getMessage(), "unbekanntes Wort", "Wort");
            Check.contains(syntaxError("// x\n{}").getMessage(), "Kommentare", "Kommentar");
            Check.contains(syntaxError("{} {}").getMessage(), "nach dem Dokumentende", "Restinhalt");
            Check.contains(syntaxError("{\"a\" 1}").getMessage(), "':'", "Doppelpunkt fehlt");
            Check.contains(syntaxError("\"\\x\"").getMessage(), "ungültige Escape-Sequenz", "Escape");
            Check.contains(syntaxError("\"\\u12g4\"").getMessage(), "\\u12g4", "unvollständige \\u-Folge");
            Check.contains(syntaxError("").getMessage(), "leeres Dokument", "leer");
            Check.contains(syntaxError("[1.]").getMessage(), "ungültige Zahl", "Zahl ohne Nachkommaziffer");
            JsonSyntaxException col = syntaxError("{\"a\": [1, 2 3]}");
            Check.equal(1, col.line(), "Zeile");
            Check.equal(13, col.column(), "Spalte der fehlenden Trennung");
        });

        r.add("Doppelte Feldnamen werden mit Pfad und Position abgewiesen, tiefe Schachtelung begrenzt", () -> {
            JsonSyntaxException e = syntaxError("{\"edges\": [{\"id\": \"AB\",\n \"id\": \"BA\"}]}");
            Check.contains(e.getMessage(), "doppeltes Feld 'id' in $.edges[0]", "Pfad des Objekts");
            Check.equal(2, e.line(), "Zeile des zweiten Feldes");
            String deep = "[".repeat(JsonParser.MAX_DEPTH + 5) + "]".repeat(JsonParser.MAX_DEPTH + 5);
            Check.contains(syntaxError(deep).getMessage(), "Schachtelung", "Tiefe begrenzt");
        });

        r.add("Ungültige UTF-8-Bytes werden mit Byteposition gemeldet; ein Byte-Order-Mark wird ignoriert", () -> {
            byte[] bad = {'{', '"', 'a', '"', ':', '"', (byte) 0xC3, (byte) 0x28, '"', '}'};
            JsonSyntaxException e = Check.throwsException(JsonSyntaxException.class, () -> JsonParser.parse(bad), "UTF-8");
            Check.contains(e.getMessage(), "Byte 6", "Position der fehlerhaften Folge");
            byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '[', ']'};
            Check.equal(List.of(), ((JsonValue.Arr) JsonParser.parse(bom)).items(), "BOM ignoriert");
        });

        r.add("Vergleich nach Wert: 1.50 = 1.5, Feldreihenfolge egal, erste Abweichung mit Pfad", () -> {
            JsonValue a = JsonParser.parse("{\"x\": 1.50, \"l\": [1, {\"y\": \"a\"}]}");
            JsonValue b = JsonParser.parse("{\"l\": [1, {\"y\": \"a\"}], \"x\": 1.5}");
            Check.equal(null, JsonValue.firstDifference(a, b, "$"), "gleich");
            JsonValue c = JsonParser.parse("{\"x\": 1.5, \"l\": [1, {\"y\": \"b\"}]}");
            JsonValue.Difference d = JsonValue.firstDifference(a, c, "$");
            Check.equal("$.l[1].y", d.path(), "Pfad");
            Check.equal("\"a\"", d.expected(), "erwartet");
            Check.equal("\"b\"", d.actual(), "gefunden");
        });

        r.add("Schreiber: kurze Objekte einzeilig, lange eingerückt; Ausgabe ist wieder lesbar", () -> {
            JsonValue.Builder big = JsonValue.object();
            for (int i = 0; i < 20; i++) {
                big.put("feld" + i, i);
            }
            JsonValue doc = JsonValue.object().put("klein", JsonValue.object().put("id", "A").put("xM", 0).build())
                    .put("gross", big.build()).build();
            String text = JsonWriter.pretty(doc);
            Check.contains(text, "\"klein\": {\"id\": \"A\", \"xM\": 0}", "einzeilig");
            Check.contains(text, "\"gross\": {\n    \"feld0\": 0,", "eingerückt");
            Check.equal(null, JsonValue.firstDifference(doc, JsonParser.parse(text), "$"), "lesbar");
        });
    }
}
