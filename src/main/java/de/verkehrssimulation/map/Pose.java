package de.verkehrssimulation.map;

/** Position und Ausrichtung (Bogenmaß, 0 = Osten, positiv = im Uhrzeigersinn bei y nach Süden). */
public record Pose(Vec2 position, double headingRadians) {

    public Pose {
        if (position == null || !Double.isFinite(headingRadians)) {
            throw new IllegalArgumentException("Ungültige Pose.");
        }
    }

    public Vec2 direction() {
        return Vec2.ofHeading(headingRadians);
    }
}
