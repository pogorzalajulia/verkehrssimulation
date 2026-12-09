package de.verkehrssimulation.map;

/**
 * Ein befahrbares Stück, auf dem sich die Front eines Teilnehmers befinden kann: entweder eine
 * {@link Lane} (Spur einer gerichteten Straße) oder eine {@link Movement} (Fahrbeziehung über die
 * Kreuzungsfläche). Positionen sind Bogenlängen in Metern ab dem Anfang des Stücks.
 */
public sealed interface PathSegment permits Lane, Movement {

    String id();

    /** Positive, endliche Länge in Metern. */
    double lengthM();

    /** Weltposition und Richtung bei Bogenlänge {@code s}. */
    default Pose poseAt(double s) {
        return geometry().poseAt(s);
    }

    Polyline geometry();

    /** Zulässige Höchstgeschwindigkeit auf diesem Stück in m/s (ohne Wetter und Fahrzeuglimit). */
    double speedLimitMps();

    boolean allows(AccessClass access);
}
