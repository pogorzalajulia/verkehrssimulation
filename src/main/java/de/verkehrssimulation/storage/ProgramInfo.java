package de.verkehrssimulation.storage;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Properties;

/** Programmname und -version für Dateiköpfe; Zeitstempel der Dateierstellung (nicht Teil eines Vergleichs). */
public final class ProgramInfo {

    private static final String TEXT = load();

    private ProgramInfo() {
    }

    private static String load() {
        Properties p = new Properties();
        try (InputStream in = ProgramInfo.class.getResourceAsStream("/de/verkehrssimulation/app/version.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (IOException ignored) {
            // ohne Versionsangabe
        }
        return p.getProperty("name", "Verkehrssimulation") + " " + p.getProperty("version", "unbekannt");
    }

    /** z. B. „Verkehrssimulation 1.0.0“. */
    public static String text() {
        return TEXT;
    }

    /** Aktuelle Ortszeit nach ISO 8601 auf Sekunden, z. B. {@code 2026-11-20T21:30:05+01:00}. */
    public static String now() {
        return OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
