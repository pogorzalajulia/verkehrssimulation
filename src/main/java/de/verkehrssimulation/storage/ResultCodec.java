package de.verkehrssimulation.storage;

import de.verkehrssimulation.statistics.Comparison;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.storage.json.JsonValue;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ergebnisdatei {@code kind: "result"} (S14). Nach dem Dateikopf folgen {@code run} (Szenario, Karte mit Revision,
 * Startwert, Parameter, Ampelmodus je Kreuzung), {@code window} (Messfenster), {@code metrics} (Wert, Einheit,
 * Stichprobengröße, Definition), {@code samples} (Einzelfahrten, offene und abgebrochene Fälle), {@code series}
 * (Zeitreihen) und {@code note}. Fehlende Werte stehen als {@code null}.
 *
 * <p>Ein Paarvergleich (S15) steht in derselben Dokumentart unter {@code comparison}: Versuch, Forschungsfrage, je
 * Startwert beide vollständigen Einzelläufe ({@code fixed}, {@code adaptive}) mit den Differenzen
 * {@code adaptiv − fest} samt Vorzeichen, Prozentwert und Hinweis sowie die Zusammenfassung über alle Startwerte.</p>
 */
public final class ResultCodec {

    private static final RecordMapper MAPPER = new RecordMapper();

    private ResultCodec() {
    }

    public static JsonValue.Obj toJson(RunResult result) {
        JsonValue.Obj body = (JsonValue.Obj) MAPPER.write(result, RunResult.class);
        JsonValue.Builder o = JsonValue.object().put("kind", FileKind.RESULT.key()).put("schemaVersion", FileKind.SCHEMA_VERSION);
        for (Map.Entry<String, JsonValue> e : body.fields().entrySet()) {
            o.put(e.getKey(), e.getValue());
        }
        return o.build();
    }

    /** Inhalt einer Ergebnisdatei: genau eines von beiden ist gesetzt. */
    public record Document(RunResult single, Comparison comparison) {
        public Document {
            if ((single == null) == (comparison == null)) {
                throw new IllegalArgumentException("Ergebnisdatei enthält genau einen Lauf oder einen Vergleich.");
            }
        }
    }

    /** Vergleichsdatei: Dateikopf und {@code comparison}. */
    public static JsonValue.Obj toJson(Comparison comparison) {
        return JsonValue.object().put("kind", FileKind.RESULT.key()).put("schemaVersion", FileKind.SCHEMA_VERSION)
                .put("comparison", MAPPER.write(comparison, Comparison.class)).build();
    }

    /** Liest Einzelergebnis oder Vergleich. */
    public static Document read(JsonValue root) throws StorageException {
        FileKind.check(root, FileKind.RESULT);
        JsonValue.Obj obj = (JsonValue.Obj) root;
        if (obj.fields().containsKey("comparison")) {
            Fields f = Fields.of(root, "$");
            f.raw("kind");
            f.raw("schemaVersion");
            Comparison c = (Comparison) MAPPER.read(f.raw("comparison"), Comparison.class, "$.comparison");
            f.done();
            return new Document(null, c);
        }
        return new Document(fromJson(root), null);
    }

    public static RunResult fromJson(JsonValue root) throws StorageException {
        FileKind.check(root, FileKind.RESULT);
        Map<String, JsonValue> fields = new LinkedHashMap<>(((JsonValue.Obj) root).fields());
        fields.remove("kind");
        fields.remove("schemaVersion");
        return (RunResult) MAPPER.read(new JsonValue.Obj(fields), RunResult.class, "$");
    }
}
