package de.verkehrssimulation.traffic.sensor;

/**
 * Virtuelle Sensorarten (Abschnitt 6.3.1, Interviewpunkt 11). Die Daten stammen aus der Simulation;
 * jede Art sieht nur ihren Messbereich vor der Haltelinie.
 *
 * <ul>
 *   <li><b>Induktionsschleife:</b> 2 m langes Messfeld von 5 m bis 3 m vor der Linie; meldet Belegung
 *       und Überfahrtsimpulse, erkennt Fahrzeuge aber nicht einzeln. Nebel wirkt nicht.</li>
 *   <li><b>Radar:</b> bewegte und wartende Fahrzeuge bis 80 m vor der Linie, bei Nebel 60 m.</li>
 *   <li><b>Kamera:</b> bis 100 m, bei Nebel nur 30 m.</li>
 * </ul>
 */
public enum SensorType {
    LOOP("Induktionsschleife", "S", 0.0, 0.0),
    RADAR("Radar", "R", 80.0, 60.0),
    CAMERA("Kamera", "K", 100.0, 30.0);

    private final String label;
    private final String code;
    private final double clearRangeM;
    private final double fogRangeM;

    SensorType(String label, String code, double clearRangeM, double fogRangeM) {
        this.label = label;
        this.code = code;
        this.clearRangeM = clearRangeM;
        this.fogRangeM = fogRangeM;
    }

    public String label() {
        return label;
    }

    /** Kurzzeichen für Kennungen und Karte (S, R, K). */
    public String code() {
        return code;
    }

    /** {@code true} für Sensoren, die einzelne Fahrzeuge mit Abstand und Tempo erkennen. */
    public boolean identifiesVehicles() {
        return this != LOOP;
    }

    /** Reichweite vor der Haltelinie in m; die Schleife misst nur in ihrem Messfeld. */
    public double rangeM(boolean fog) {
        return fog ? fogRangeM : clearRangeM;
    }
}
