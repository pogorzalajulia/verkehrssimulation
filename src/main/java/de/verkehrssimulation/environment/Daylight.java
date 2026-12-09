package de.verkehrssimulation.environment;

/**
 * Umgebungshelligkeit der Referenzdarstellung (Abschnitt 6.6.1, Katalog G7): Nachts 0, tagsüber 1;
 * stufenlose Übergänge morgens 06:00–08:00 und abends 18:00–20:00. Getrennt vom Wetter.
 */
public final class Daylight {

    private Daylight() {
    }

    /** Helligkeit 0 (Nacht) bis 1 (Tag) für eine Sekunde des Tages. */
    public static double brightness(int secondOfDay) {
        int s = Math.floorMod(secondOfDay, 86_400);
        if (s < 6 * 3600 || s >= 20 * 3600) {
            return 0.0;
        }
        if (s < 8 * 3600) {
            return (s - 6 * 3600) / 7200.0;
        }
        if (s < 18 * 3600) {
            return 1.0;
        }
        return 1.0 - (s - 18 * 3600) / 7200.0;
    }
}
