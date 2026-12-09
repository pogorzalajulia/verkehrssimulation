package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.map.Road;

/**
 * Grundmodell der Kantenkosten (Interviewpunkt 07, Abschnitt 5.5):
 * {@code Länge / (min(Fahrzeuglimit, Straßenlimit) × Wetterfaktor) + Stau + Signal}.
 * Stau- und Signalanteile kommen in S08/S09 über eigene Schätzer hinzu.
 */
public final class FreeFlowTravelTimeEstimator implements TravelTimeEstimator {

    private final double weatherSpeedFactor;

    public FreeFlowTravelTimeEstimator() {
        this(1.0);
    }

    public FreeFlowTravelTimeEstimator(double weatherSpeedFactor) {
        Require.positiveFinite(weatherSpeedFactor, "Wetterfaktor");
        if (weatherSpeedFactor > 1.0) {
            throw new IllegalArgumentException("Wetterfaktor darf höchstens 1 sein.");
        }
        this.weatherSpeedFactor = weatherSpeedFactor;
    }

    @Override
    public double roadSeconds(Road road, TravelerProfile profile) {
        return seconds(road.lengthM(), profile.maxSpeedMps(), road.speedLimitMps(),
                profile.respectRoadLimits(), weatherSpeedFactor, 0.0, 0.0);
    }

    /** Die im Auftrag vorgegebene Rechenvorschrift mit vollständiger Eingabeprüfung. */
    public static double seconds(double lengthMeters, double vehicleMaxMps, double roadLimitMps,
                                 boolean respectRoadLimit, double weatherSpeedFactor,
                                 double queueDelaySeconds, double signalDelaySeconds) {
        Require.positiveFinite(lengthMeters, "Straßenlänge");
        Require.positiveFinite(vehicleMaxMps, "Fahrzeuglimit");
        Require.positiveFinite(roadLimitMps, "Straßenlimit");
        Require.positiveFinite(weatherSpeedFactor, "Wetterfaktor");
        if (weatherSpeedFactor > 1.0) {
            throw new IllegalArgumentException("Wetterfaktor darf höchstens 1 sein.");
        }
        Require.nonNegativeFinite(queueDelaySeconds, "Stauverzögerung");
        Require.nonNegativeFinite(signalDelaySeconds, "Ampelverzögerung");
        double speedLimit = respectRoadLimit ? Math.min(vehicleMaxMps, roadLimitMps) : vehicleMaxMps;
        double effectiveSpeed = Require.positiveFinite(speedLimit * weatherSpeedFactor, "Wirksame Geschwindigkeit");
        double cost = lengthMeters / effectiveSpeed + queueDelaySeconds + signalDelaySeconds;
        return Require.positiveFinite(cost, "Kantenkosten");
    }

    @Override
    public String describe() {
        return Units.format("Freifahrt, Wetterfaktor %.2f", weatherSpeedFactor);
    }
}
