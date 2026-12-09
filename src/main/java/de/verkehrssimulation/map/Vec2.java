package de.verkehrssimulation.map;

/**
 * Punkt bzw. Richtung in Weltkoordinaten (Meter). x wächst nach Osten, y nach Süden
 * (Abschnitt 5.1.1). Unveränderlich.
 */
public record Vec2(double x, double y) {

    public static final Vec2 ZERO = new Vec2(0.0, 0.0);

    public Vec2 {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Koordinaten müssen endlich sein: (" + x + ", " + y + ")");
        }
    }

    public Vec2 plus(Vec2 o) {
        return new Vec2(x + o.x, y + o.y);
    }

    public Vec2 minus(Vec2 o) {
        return new Vec2(x - o.x, y - o.y);
    }

    public Vec2 times(double f) {
        return new Vec2(x * f, y * f);
    }

    public double length() {
        return Math.hypot(x, y);
    }

    public double distanceTo(Vec2 o) {
        return Math.hypot(x - o.x, y - o.y);
    }

    public double dot(Vec2 o) {
        return x * o.x + y * o.y;
    }

    /** z-Komponente des Kreuzprodukts; positiv bedeutet bei y nach Süden eine Rechtsdrehung. */
    public double cross(Vec2 o) {
        return x * o.y - y * o.x;
    }

    public Vec2 normalized() {
        double len = length();
        if (len == 0.0) {
            throw new IllegalStateException("Nullvektor hat keine Richtung.");
        }
        return new Vec2(x / len, y / len);
    }

    /**
     * Rechte Seite in Fahrtrichtung. Mit y nach Süden ist das {@code (-dy, dx)}:
     * Fahrt nach Osten (1,0) hat rechts Süden (0,1).
     */
    public Vec2 rightNormal() {
        return new Vec2(-y, x);
    }

    public Vec2 lerp(Vec2 o, double t) {
        return new Vec2(x + (o.x - x) * t, y + (o.y - y) * t);
    }

    public static Vec2 ofHeading(double headingRadians) {
        return new Vec2(Math.cos(headingRadians), Math.sin(headingRadians));
    }

    public double heading() {
        return Math.atan2(y, x);
    }
}
