package de.verkehrssimulation.vehicle;

/**
 * Reine Bewegungsrechnung für einen Subschritt mit konstanter Beschleunigung (Abschnitt 4.3).
 *
 * <p>Die Strecke ergibt sich aus der mittleren Geschwindigkeit. Erreicht ein bremsendes Fahrzeug
 * innerhalb des Schritts die Geschwindigkeit null, endet die Bewegung zu diesem Zeitpunkt; es fährt
 * nicht rückwärts. Fahrbahngrenzen, Freigaben und Kollisionen liegen nicht hier, sondern im
 * Simulationskern.</p>
 */
public final class MotionModel {

    /** Ergebnis eines Subschritts: zurückgelegte Strecke und neue Geschwindigkeit. */
    public record Step(double distanceM, double newSpeedMps) {
    }

    private MotionModel() {
    }

    /**
     * @param speedMps          Geschwindigkeit zu Beginn des Schritts (≥ 0)
     * @param accelerationMps2  konstante Beschleunigung im Schritt (negativ = Bremsen)
     * @param stepSeconds       Dauer des Schritts (> 0)
     */
    public static Step advance(double speedMps, double accelerationMps2, double stepSeconds) {
        if (!Double.isFinite(speedMps) || speedMps < 0.0
                || !Double.isFinite(accelerationMps2)
                || !Double.isFinite(stepSeconds) || stepSeconds <= 0.0) {
            throw new IllegalArgumentException("Ungültige Bewegungswerte: v=" + speedMps
                    + ", a=" + accelerationMps2 + ", dt=" + stepSeconds);
        }
        double movingSeconds = stepSeconds;
        if (accelerationMps2 < 0.0) {
            double timeToStop = speedMps / -accelerationMps2;
            movingSeconds = Math.min(stepSeconds, timeToStop);
        }
        double endSpeed = Math.max(0.0, speedMps + accelerationMps2 * movingSeconds);
        double meanSpeed = speedMps / 2.0 + endSpeed / 2.0;
        double distance = meanSpeed * movingSeconds;
        if (!Double.isFinite(endSpeed) || !Double.isFinite(distance)) {
            throw new IllegalArgumentException("Bewegung außerhalb des Zahlenbereichs.");
        }
        return new Step(distance, endSpeed);
    }

    /** Anhalteweg aus Reaktionsweg und Bremsweg: {@code v × t_R + v² / (2 × b)}. */
    public static double stoppingDistance(double speedMps, double reactionSeconds, double decelerationMps2) {
        return speedMps * reactionSeconds + speedMps * speedMps / (2.0 * decelerationMps2);
    }

    /**
     * Höchste Geschwindigkeit, mit der auf {@code distanceM} noch angehalten werden kann
     * (Umkehrung von {@link #stoppingDistance}).
     */
    public static double maxSpeedToStopWithin(double distanceM, double reactionSeconds, double decelerationMps2) {
        if (distanceM <= 0.0) {
            return 0.0;
        }
        double b = decelerationMps2;
        double t = reactionSeconds;
        return b * (-t + Math.sqrt(t * t + 2.0 * distanceM / b));
    }
}
