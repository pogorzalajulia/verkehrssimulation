package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Require;

/**
 * Knoten des Straßennetzes (Kreuzung, Einmündung, Kartenrand). Unveränderlich.
 *
 * <p>{@code radiusM} ist der Rückversatz der Haltelinien vom Knotenmittelpunkt. Er wird beim Bau
 * des Netzes aus den Breiten der angeschlossenen Straßen bestimmt; ein Kartenrand hat Radius 0.</p>
 */
public final class Intersection {

    private final String id;
    private final String name;
    private final Vec2 position;
    private final IntersectionControl control;
    private final double radiusM;

    public Intersection(String id, String name, Vec2 position, IntersectionControl control, double radiusM) {
        this.id = Require.id(id, "Knoten-ID");
        this.name = name == null || name.isBlank() ? id : name;
        this.position = Require.notNull(position, "Knotenposition");
        this.control = Require.notNull(control, "Regelungsart");
        this.radiusM = Require.nonNegativeFinite(radiusM, "Knotenradius");
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Vec2 position() {
        return position;
    }

    public IntersectionControl control() {
        return control;
    }

    public double radiusM() {
        return radiusM;
    }

    @Override
    public String toString() {
        return "Knoten " + id;
    }
}
