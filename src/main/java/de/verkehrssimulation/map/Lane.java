package de.verkehrssimulation.map;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Fahrstreifen einer gerichteten Straße. Index 0 ist die rechte Spur in Fahrtrichtung.
 * Die Geometrie beginnt hinter der Kreuzungsfläche des Startknotens und endet an der Haltelinie
 * vor der Kreuzungsfläche des Zielknotens. Unveränderlich; Sperrungen sind Zustand der Simulation.
 */
public final class Lane implements PathSegment {

    private final String id;
    private final Road road;
    private final int index;
    private final double widthM;
    private final double lateralOffsetM;
    private final Set<AccessClass> allowed;
    private final Polyline geometry;

    Lane(Road road, int index, double widthM, double lateralOffsetM, Set<AccessClass> allowed, Polyline geometry) {
        this.id = road.id() + "-" + index;
        this.road = road;
        this.index = index;
        this.widthM = widthM;
        this.lateralOffsetM = lateralOffsetM;
        this.allowed = Collections.unmodifiableSet(EnumSet.copyOf(allowed));
        this.geometry = geometry;
    }

    @Override
    public String id() {
        return id;
    }

    public Road road() {
        return road;
    }

    public int index() {
        return index;
    }

    public double widthM() {
        return widthM;
    }

    /** Seitlicher Abstand der Spurmitte zur Straßenmittellinie, positiv = rechts in Fahrtrichtung. */
    public double lateralOffsetM() {
        return lateralOffsetM;
    }

    public Set<AccessClass> allowedClasses() {
        return allowed;
    }

    @Override
    public boolean allows(AccessClass access) {
        return allowed.contains(access);
    }

    @Override
    public Polyline geometry() {
        return geometry;
    }

    @Override
    public double lengthM() {
        return geometry.length();
    }

    @Override
    public double speedLimitMps() {
        return road.speedLimitMps();
    }

    @Override
    public String toString() {
        return "Spur " + id;
    }
}
