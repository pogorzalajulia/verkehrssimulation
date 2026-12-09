package de.verkehrssimulation.statistics;

import java.util.Arrays;

/**
 * Messwerte je vollendeter Modellsekunde (S14, Abschnitt 9.1 „Zeitreihen“). Der Eintrag mit Zeitstempel t beschreibt
 * den Stand am Ende der Sekunde [t − 1, t). Gespeichert wird spaltenweise in wachsenden Feldern, damit auch ein
 * zehnstündiger Lauf (36.000 Einträge) wenig Speicher braucht. Fehlende Werte (z. B. Durchschnittsgeschwindigkeit ohne
 * fahrendes Fahrzeug) sind {@code NaN} und werden nie als 0 ausgegeben.
 */
public final class TimeSeries {

    /** Spalten mit Namen und Einheit, wie sie auch in der Ergebnisdatei stehen. */
    public enum Column {
        DRIVING("fahrende Fahrzeuge", "Anzahl"),
        AVERAGE_SPEED("Durchschnittsgeschwindigkeit fahrender Fahrzeuge", "km/h"),
        WAITING("wartende Fahrzeuge (unter 0,5 m/s)", "Anzahl"),
        ACTIVE_JAMS("aktive Staus", "Anzahl"),
        JAM_LENGTH("Staulänge gesamt", "m"),
        COMPLETED_TRIPS("abgeschlossene Fahrten (kumuliert)", "Anzahl"),
        PEDESTRIANS("Personen zu Fuß", "Anzahl"),
        DISTANCE("zurückgelegte Strecke aller aktiven Fahrzeuge", "m"),
        ACTIVE_TIME("aktive Fahrzeugzeit im Netz (ohne Halt an Haltestellen)", "Fahrzeug-s");

        private final String label;
        private final String unit;

        Column(String label, String unit) {
            this.label = label;
            this.unit = unit;
        }

        public String label() {
            return label;
        }

        public String unit() {
            return unit;
        }
    }

    private long firstTick = -1;
    private int size;
    private double[][] values = new double[Column.values().length][256];

    /** Hängt die Werte der Sekunde mit Zeitstempel {@code tick} an; Zeitstempel müssen lückenlos aufsteigen. */
    public void record(long tick, int driving, double averageSpeedKmh, int waiting, int activeJams, double jamLengthM,
                       long completedTrips, int pedestrians, double distanceM, double activeSeconds) {
        if (size == 0) {
            firstTick = tick;
        } else if (tick != firstTick + size) {
            throw new IllegalStateException("Zeitreihe: Tick " + tick + " folgt nicht auf " + (firstTick + size - 1) + ".");
        }
        if (size == values[0].length) {
            for (int c = 0; c < values.length; c++) {
                values[c] = Arrays.copyOf(values[c], size * 2);
            }
        }
        values[Column.DRIVING.ordinal()][size] = driving;
        values[Column.AVERAGE_SPEED.ordinal()][size] = averageSpeedKmh;
        values[Column.WAITING.ordinal()][size] = waiting;
        values[Column.ACTIVE_JAMS.ordinal()][size] = activeJams;
        values[Column.JAM_LENGTH.ordinal()][size] = jamLengthM;
        values[Column.COMPLETED_TRIPS.ordinal()][size] = completedTrips;
        values[Column.PEDESTRIANS.ordinal()][size] = pedestrians;
        values[Column.DISTANCE.ordinal()][size] = distanceM;
        values[Column.ACTIVE_TIME.ordinal()][size] = activeSeconds;
        size++;
    }

    public int size() {
        return size;
    }

    /** Zeitstempel des ersten Eintrags oder −1 ohne Einträge. */
    public long firstTick() {
        return firstTick;
    }

    public double value(Column column, int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Zeitreihe hat " + size + " Einträge, verlangt " + index);
        }
        return values[column.ordinal()][index];
    }

    /** Werte einer Spalte für die Zeitstempel im halboffenen Fenster [fromTick, toTick). */
    public double[] window(Column column, long fromTick, long toTick) {
        if (size == 0) {
            return new double[0];
        }
        long from = Math.max(fromTick, firstTick);
        long to = Math.min(toTick, firstTick + size);
        if (to <= from) {
            return new double[0];
        }
        return Arrays.copyOfRange(values[column.ordinal()], (int) (from - firstTick), (int) (to - firstTick));
    }
}
