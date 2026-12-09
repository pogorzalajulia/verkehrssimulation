package de.verkehrssimulation.common;

import java.util.regex.Pattern;

/**
 * Gemeinsame Eingabeprüfungen. Alle Methoden werfen bei Verstoß eine
 * {@link IllegalArgumentException} mit deutscher, auf das Feld bezogener Meldung.
 */
public final class Require {

    /** Erlaubte Zeichen stabiler IDs: Buchstaben, Ziffern sowie {@code - _ . :}. */
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}");

    private Require() {
    }

    public static double positiveFinite(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " muss positiv und endlich sein (war " + value + ").");
        }
        return value;
    }

    public static double nonNegativeFinite(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " darf nicht negativ sein und muss endlich sein (war " + value + ").");
        }
        return value;
    }

    public static double finite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " muss endlich sein (war " + value + ").");
        }
        return value;
    }

    public static double inRange(double value, double min, double max, String name) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " muss zwischen " + min + " und " + max + " liegen (war " + value + ").");
        }
        return value;
    }

    public static int inRange(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " muss zwischen " + min + " und " + max + " liegen (war " + value + ").");
        }
        return value;
    }

    public static String id(String value, String name) {
        if (value == null || !ID_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " ist keine gültige ID: '" + value
                    + "' (erlaubt: Buchstaben, Ziffern, - _ . :, höchstens 64 Zeichen).");
        }
        return value;
    }

    public static boolean isValidId(String value) {
        return value != null && ID_PATTERN.matcher(value).matches();
    }

    public static <T> T notNull(T value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " fehlt.");
        }
        return value;
    }
}
