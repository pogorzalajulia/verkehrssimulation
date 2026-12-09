package de.verkehrssimulation.tests;

import java.util.Objects;

/** Explizite Prüfmethoden; sie wirken unabhängig davon, ob {@code -ea} gesetzt ist. */
public final class Check {

    private Check() {
    }

    public static void isTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void isFalse(boolean condition, String message) {
        isTrue(!condition, message);
    }

    public static void equal(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + " – erwartet <" + expected + ">, war <" + actual + ">");
        }
    }

    public static void near(double expected, double actual, double tolerance, String message) {
        if (!(Math.abs(expected - actual) <= tolerance)) {
            throw new AssertionError(message + " – erwartet " + expected + " ± " + tolerance + ", war " + actual);
        }
    }

    public static void contains(String haystack, String needle, String message) {
        if (haystack == null || !haystack.contains(needle)) {
            throw new AssertionError(message + " – Text enthält nicht <" + needle + ">: " + haystack);
        }
    }

    /** Erwartet eine Ausnahme des angegebenen Typs und gibt sie zur weiteren Prüfung zurück. */
    public static <T extends Throwable> T throwsException(Class<T> type, TestRegistry.TestBody body, String message) {
        try {
            body.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
            throw new AssertionError(message + " – falsche Ausnahme: " + t, t);
        }
        throw new AssertionError(message + " – keine Ausnahme vom Typ " + type.getSimpleName());
    }
}
