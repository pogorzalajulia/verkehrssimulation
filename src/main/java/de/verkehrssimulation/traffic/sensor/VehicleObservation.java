package de.verkehrssimulation.traffic.sensor;

/**
 * Lage eines Fahrzeugs auf einer Zufahrtsspur aus der Simulation – das, was ein Sensor im Messbereich
 * sehen könnte. Abstände beziehen sich auf die Haltelinie am Spurende.
 *
 * @param frontToLineM       Abstand der Front zur Haltelinie (m)
 * @param rearToLineM        Abstand des Hecks zur Haltelinie (m), ≥ frontToLineM
 * @param intendedMovementId beabsichtigte Fahrbeziehung an diesem Knoten (Spur und Blinker), sonst {@code null}
 */
public record VehicleObservation(int vehicleId, String laneId, double frontToLineM, double rearToLineM,
                                 double speedMps, String intendedMovementId) {
}
