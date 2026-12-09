package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.map.Vec2;

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;

/**
 * Wandelt Weltkoordinaten (Meter, y nach Süden) in Bildschirmpixel um. Zoom und Verschiebung
 * verändern ausschließlich die Darstellung, nie das Modell.
 */
public final class Camera {

    public static final double MIN_SCALE = 0.2;
    public static final double MAX_SCALE = 60.0;

    private double scale = 3.0;
    private double centerX;
    private double centerY;

    /** Pixel je Meter. */
    public double scale() {
        return scale;
    }

    public Vec2 center() {
        return new Vec2(centerX, centerY);
    }

    public void set(Vec2 center, double newScale) {
        this.centerX = center.x();
        this.centerY = center.y();
        this.scale = clamp(newScale);
    }

    public AffineTransform worldToScreen(int width, int height) {
        AffineTransform t = new AffineTransform();
        t.translate(width / 2.0, height / 2.0);
        t.scale(scale, scale);
        t.translate(-centerX, -centerY);
        return t;
    }

    public Point2D toScreen(Vec2 world, int width, int height) {
        return new Point2D.Double((world.x() - centerX) * scale + width / 2.0, (world.y() - centerY) * scale + height / 2.0);
    }

    public Vec2 toWorld(double sx, double sy, int width, int height) {
        return new Vec2((sx - width / 2.0) / scale + centerX, (sy - height / 2.0) / scale + centerY);
    }

    /** Zoomt so, dass der Weltpunkt unter dem Mauszeiger an derselben Bildschirmstelle bleibt. */
    public void zoomAt(double sx, double sy, double factor, int width, int height) {
        Vec2 anchor = toWorld(sx, sy, width, height);
        scale = clamp(scale * factor);
        centerX = anchor.x() - (sx - width / 2.0) / scale;
        centerY = anchor.y() - (sy - height / 2.0) / scale;
    }

    public void panPixels(double dx, double dy) {
        centerX -= dx / scale;
        centerY -= dy / scale;
    }

    /** Passt den Ausschnitt an ein Begrenzungsrechteck {minX, minY, maxX, maxY} mit Rand an. */
    public void fit(double[] bounds, int width, int height, double marginPx) {
        double w = Math.max(1.0, bounds[2] - bounds[0]);
        double h = Math.max(1.0, bounds[3] - bounds[1]);
        double sx = (width - 2 * marginPx) / w;
        double sy = (height - 2 * marginPx) / h;
        scale = clamp(Math.min(sx, sy));
        centerX = (bounds[0] + bounds[2]) / 2.0;
        centerY = (bounds[1] + bounds[3]) / 2.0;
    }

    private static double clamp(double s) {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, s));
    }
}
