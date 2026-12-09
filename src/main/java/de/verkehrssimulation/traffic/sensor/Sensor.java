package de.verkehrssimulation.traffic.sensor;

/**
 * Eine Messstelle an einer Zufahrtsspur eines Ampelknotens.
 *
 * @param id             Kennung „Spur:Kürzel“, z. B. {@code A2-A3-0:R}
 * @param intersectionId Knoten, dessen Haltelinie die Spur beendet
 * @param laneId         Zufahrtsspur
 * @param type           Sensorart
 */
public record Sensor(String id, String intersectionId, String laneId, SensorType type) {

    public static Sensor of(String intersectionId, String laneId, SensorType type) {
        return new Sensor(laneId + ":" + type.code(), intersectionId, laneId, type);
    }
}
