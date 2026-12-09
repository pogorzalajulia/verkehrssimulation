package de.verkehrssimulation.storage;

import de.verkehrssimulation.storage.json.JsonValue;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Bildet unveränderliche Fachdaten (Java-Records) auf JSON ab und zurück (S14). Ein Record wird zu einem Objekt mit
 * den Namen seiner Bestandteile, eine Aufzählung zu ihrem Namen (z. B. {@code CAR}), Listen zu Listen und Zuordnungen
 * zu Objekten mit nach Schlüssel sortierten Feldern. Ist der deklarierte Typ eine Schnittstelle (z. B. ein
 * vorgegebenes Ereignis oder ein Befehl), steht die Variante in einem eigenen Feld (Standard {@value #VARIANT_FIELD},
 * für Befehle {@code command}, für vorgegebene Ereignisse {@code event}).
 *
 * <p>Beim Lesen läuft jeder Wert durch den Konstruktor des Records; dessen Prüfungen (Wertebereiche, Pflichtwerte)
 * gelten damit beim Laden genauso wie beim Bau im Programm. Unbekannte und fehlende Felder werden mit Pfad
 * abgewiesen. Ein fehlender Zahlenwert ({@code NaN}) wird als {@code null} geschrieben, ein unbegrenzter Wert als
 * Zeichenkette {@code "Infinity"} bzw. {@code "-Infinity"}.</p>
 */
public final class RecordMapper {

    /** Standardfeld mit dem Variantennamen bei Schnittstellentypen. */
    public static final String VARIANT_FIELD = "variant";

    private final Map<Class<?>, List<Class<?>>> variants = new LinkedHashMap<>();
    private final Map<Class<?>, String> variantFields = new LinkedHashMap<>();

    /** Erlaubt für die Schnittstelle {@code base} die angegebenen Record-Varianten (bei versiegelten Typen automatisch). */
    public RecordMapper variants(Class<?> base, List<Class<?>> allowed) {
        variants.put(base, List.copyOf(allowed));
        return this;
    }

    /** Name des Variantenfelds für {@code base}, z. B. {@code "command"} für Befehle. */
    public RecordMapper variantField(Class<?> base, String field) {
        variantFields.put(base, field);
        return this;
    }

    private String variantField(Class<?> base) {
        return variantFields.getOrDefault(base, VARIANT_FIELD);
    }

    // ===== Schreiben ====================================================================

    /** Schreibt einen Wert; {@code declared} entscheidet, ob ein Variantenfeld nötig ist. */
    public JsonValue write(Object value, Type declared) {
        if (value == null) {
            return JsonValue.NULL;
        }
        Class<?> raw = rawClass(declared);
        if (value instanceof String s) {
            return JsonValue.of(s);
        }
        if (value instanceof Boolean b) {
            return JsonValue.of(b);
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return JsonValue.of(((Number) value).longValue());
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (Double.isInfinite(d)) {
                return JsonValue.of(d > 0 ? "Infinity" : "-Infinity");
            }
            return JsonValue.ofNullable(d);
        }
        if (value instanceof Enum<?> e) {
            return JsonValue.of(e.name());
        }
        if (value instanceof Map<?, ?> m) {
            Type valueType = typeArgument(declared, 1);
            List<Map.Entry<?, ?>> entries = new ArrayList<>(m.entrySet());
            entries.sort((a, b) -> compareKeys(a.getKey(), b.getKey()));
            JsonValue.Builder o = JsonValue.object();
            for (Map.Entry<?, ?> e : entries) {
                o.put(keyText(e.getKey()), write(e.getValue(), valueType));
            }
            return o.build();
        }
        if (value instanceof Collection<?> c) {
            Type element = typeArgument(declared, 0);
            List<Object> items = new ArrayList<>(c);
            if (c instanceof Set<?> && !(c instanceof SortedSet<?>) && !(c instanceof EnumSet<?>)) {
                items.sort(RecordMapper::compareKeys);
            }
            List<JsonValue> out = new ArrayList<>(items.size());
            for (Object item : items) {
                out.add(write(item, element));
            }
            return JsonValue.array(out);
        }
        if (value instanceof Record r) {
            JsonValue.Builder o = JsonValue.object();
            if (raw.isInterface() || raw == Object.class) {
                o.put(variantField(raw), r.getClass().getSimpleName());
            }
            for (RecordComponent rc : r.getClass().getRecordComponents()) {
                try {
                    o.put(rc.getName(), write(rc.getAccessor().invoke(r), rc.getGenericType()));
                } catch (IllegalAccessException | InvocationTargetException ex) {
                    throw new IllegalStateException("Bestandteil " + rc.getName() + " von " + r.getClass().getSimpleName()
                            + " nicht lesbar", ex);
                }
            }
            return o.build();
        }
        throw new IllegalArgumentException("Typ " + value.getClass().getName() + " ist nicht als JSON abbildbar");
    }

    private static String keyText(Object key) {
        return key instanceof Enum<?> e ? e.name() : String.valueOf(key);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int compareKeys(Object a, Object b) {
        if (a instanceof Comparable ca && b != null && a.getClass() == b.getClass()) {
            return ca.compareTo(b);
        }
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    // ===== Lesen ========================================================================

    /** Liest einen Wert des Typs {@code type}; {@code path} erscheint in Fehlermeldungen. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Object read(JsonValue value, Type type, String path) throws StorageException {
        Class<?> raw = rawClass(type);
        if (value instanceof JsonValue.Null) {
            if (raw == double.class || raw == Double.class) {
                return Double.NaN;
            }
            if (raw.isPrimitive()) {
                throw Fields.schema(path, "Wert fehlt (null ist hier nicht erlaubt)");
            }
            return null;
        }
        if (raw == String.class) {
            if (value instanceof JsonValue.Str s) {
                return s.value();
            }
            throw Fields.schema(path, "Zeichenkette erwartet, gefunden " + Fields.describe(value));
        }
        if (raw == boolean.class || raw == Boolean.class) {
            if (value instanceof JsonValue.Bool b) {
                return b.value();
            }
            throw Fields.schema(path, "true oder false erwartet, gefunden " + Fields.describe(value));
        }
        if (raw == int.class || raw == Integer.class) {
            long l = Fields.toLong(value, path);
            if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) {
                throw Fields.schema(path, "Zahl " + l + " ist zu groß");
            }
            return (int) l;
        }
        if (raw == long.class || raw == Long.class) {
            return Fields.toLong(value, path);
        }
        if (raw == double.class || raw == Double.class) {
            if (value instanceof JsonValue.Str s && (s.value().equals("Infinity") || s.value().equals("-Infinity"))) {
                return s.value().startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            }
            return Fields.toDouble(value, path);
        }
        if (raw.isEnum()) {
            return Fields.toEnum(value, path, (Class<? extends Enum>) raw);
        }
        if (List.class.isAssignableFrom(raw) || Set.class.isAssignableFrom(raw) || Collection.class == raw) {
            if (!(value instanceof JsonValue.Arr a)) {
                throw Fields.schema(path, "Liste erwartet, gefunden " + Fields.describe(value));
            }
            Type element = typeArgument(type, 0);
            List<Object> items = new ArrayList<>();
            for (int i = 0; i < a.items().size(); i++) {
                items.add(read(a.items().get(i), element, path + "[" + i + "]"));
            }
            if (Set.class.isAssignableFrom(raw)) {
                Class<?> el = rawClass(element);
                Set out = el.isEnum() ? EnumSet.noneOf((Class<Enum>) el) : new TreeSet<>();
                for (Object item : items) {
                    if (!out.add(item)) {
                        throw Fields.schema(path, "Wert " + item + " doppelt in der Menge");
                    }
                }
                return out;
            }
            return items;
        }
        if (Map.class.isAssignableFrom(raw)) {
            if (!(value instanceof JsonValue.Obj o)) {
                throw Fields.schema(path, "Objekt erwartet, gefunden " + Fields.describe(value));
            }
            Class<?> keyType = rawClass(typeArgument(type, 0));
            Type valueType = typeArgument(type, 1);
            Map out = keyType.isEnum() ? new EnumMap(keyType) : new TreeMap<>();
            for (Map.Entry<String, JsonValue> e : o.fields().entrySet()) {
                Object key;
                if (keyType.isEnum()) {
                    key = Fields.toEnum(JsonValue.of(e.getKey()), path + "." + e.getKey(), (Class<? extends Enum>) keyType);
                } else if (keyType == Integer.class) {
                    try {
                        key = Integer.parseInt(e.getKey());
                    } catch (NumberFormatException ex) {
                        throw Fields.schema(path + "." + e.getKey(), "Schlüssel muss eine ganze Zahl sein");
                    }
                } else {
                    key = e.getKey();
                }
                out.put(key, read(e.getValue(), valueType, path + "." + e.getKey()));
            }
            return out;
        }
        if (raw.isRecord() || raw.isInterface()) {
            return readRecord(value, raw, path);
        }
        throw new IllegalArgumentException("Typ " + raw.getName() + " ist nicht aus JSON lesbar");
    }

    private Object readRecord(JsonValue value, Class<?> declared, String path) throws StorageException {
        Fields f = Fields.of(value, path);
        Class<?> target = declared;
        if (declared.isInterface()) {
            String field = variantField(declared);
            String name = f.string(field);
            List<Class<?>> allowed = variants.containsKey(declared) ? variants.get(declared)
                    : declared.isSealed() ? List.of(declared.getPermittedSubclasses()) : List.of();
            target = null;
            StringBuilder names = new StringBuilder();
            for (Class<?> c : allowed) {
                names.append(names.isEmpty() ? "" : ", ").append(c.getSimpleName());
                if (c.getSimpleName().equals(name)) {
                    target = c;
                }
            }
            if (target == null || !target.isRecord()) {
                throw Fields.schema(f.path(field), "unbekannte Variante \"" + name + "\" (erlaubt: " + names + ")");
            }
        }
        RecordComponent[] components = target.getRecordComponents();
        Object[] args = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        for (int i = 0; i < components.length; i++) {
            RecordComponent rc = components[i];
            types[i] = rc.getType();
            args[i] = read(f.raw(rc.getName()), rc.getGenericType(), f.path(rc.getName()));
        }
        f.done();
        try {
            Constructor<?> ctor = target.getDeclaredConstructor(types);
            return ctor.newInstance(args);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            throw new StorageException(StorageException.Kind.CONTENT, null, path,
                    cause.getMessage() == null ? cause.toString() : cause.getMessage());
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Record " + target.getName() + " nicht erzeugbar", ex);
        }
    }

    // ===== Typhilfen ====================================================================

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> c) {
            return c;
        }
        if (type instanceof ParameterizedType p) {
            return (Class<?>) p.getRawType();
        }
        return Object.class;
    }

    private static Type typeArgument(Type type, int index) {
        if (type instanceof ParameterizedType p && p.getActualTypeArguments().length > index) {
            Type arg = p.getActualTypeArguments()[index];
            if (arg instanceof java.lang.reflect.WildcardType w) {
                return w.getUpperBounds()[0];
            }
            return arg;
        }
        return Object.class;
    }
}
