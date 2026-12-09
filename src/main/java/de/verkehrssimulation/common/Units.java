package de.verkehrssimulation.common;

/**
 * Umrechnungen an den Ein- und Ausgabegrenzen.
 *
 * <p>Im Modell gilt durchgehend: Strecke in Metern, Geschwindigkeit in m/s, Beschleunigung in m/s².
 * km/h tauchen nur in Katalogdaten, Karten-Dateien und der Anzeige auf.</p>
 */
public final class Units {

    /** Feste Zahlendarstellung für alle Texte (Dezimalkomma), unabhängig von der Systemsprache. */
    public static final java.util.Locale TEXT_LOCALE = java.util.Locale.GERMANY;

    /**
     * {@link String#format} mit deutscher Zahlendarstellung. Protokoll, Anzeige und Tests liefern so auf
     * jedem Rechner denselben Text (sonst hinge „17,5“ oder „17.5“ von der Systemsprache ab).
     */
    public static String format(String pattern, Object... args) {
        return String.format(TEXT_LOCALE, pattern, args);
    }

    /** 1 m/s entspricht 3,6 km/h. */
    public static final double KMH_PER_MPS = 3.6;

    private Units() {
    }

    public static double kmhToMps(double kmh) {
        return kmh / KMH_PER_MPS;
    }

    public static double mpsToKmh(double metersPerSecond) {
        return metersPerSecond * KMH_PER_MPS;
    }

    /** Formatiert eine Tageszeit in Sekunden als {@code hh:mm:ss}. */
    public static String formatTimeOfDay(long secondOfDay) {
        long s = Math.floorMod(secondOfDay, 86_400L);
        return format("%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    /** Formatiert eine Dauer in Sekunden als {@code m:ss} bzw. {@code h:mm:ss}. */
    public static String formatDuration(double seconds) {
        if (!Double.isFinite(seconds)) {
            return "–";
        }
        long total = Math.round(seconds);
        long h = total / 3600;
        long m = (total / 60) % 60;
        long s = total % 60;
        return h > 0 ? format("%d:%02d:%02d", h, m, s) : format("%d:%02d", m, s);
    }
}
