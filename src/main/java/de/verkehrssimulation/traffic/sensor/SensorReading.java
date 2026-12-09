package de.verkehrssimulation.traffic.sensor;

import de.verkehrssimulation.common.Units;

import java.util.List;

/**
 * Messwert eines Sensors für eine Modellsekunde. Ein Ausfall meldet „unbekannt“
 * ({@code healthy = false}); eine gesunde Meldung von null Fahrzeugen ist ein gültiger Messwert.
 *
 * @param vehicleIds erkannte Fahrzeuge (nur Radar/Kamera), aufsteigend
 * @param occupied   Belegung des Messfelds zum Sekundenende (nur Schleife)
 * @param impulses   Einfahrtsimpulse in der vergangenen Sekunde (nur Schleife)
 * @param rangeM     wirksame Reichweite (Radar/Kamera)
 */
public record SensorReading(Sensor sensor, boolean healthy, List<Integer> vehicleIds, boolean occupied, int impulses,
                            double rangeM) {

    public SensorReading {
        vehicleIds = List.copyOf(vehicleIds);
    }

    public String describe() {
        if (!healthy) {
            return sensor.type().label() + ": unbekannt (Ausfall)";
        }
        if (sensor.type() == SensorType.LOOP) {
            return sensor.type().label() + ": " + (occupied ? "belegt" : "frei") + ", " + impulses + " Einfahrt"
                    + (impulses == 1 ? "" : "en") + " (Fahrzeuge nicht einzeln erkennbar)";
        }
        return Units.format("%s bis %.0f m: %d Fz.", sensor.type().label(), rangeM, vehicleIds.size());
    }
}
