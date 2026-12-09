package de.verkehrssimulation.editor;

import de.verkehrssimulation.map.Vec2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Geometrie gebogener Abschnitte für Editor und Generator (S13, Abschnitt 5.1 und 8.2.1).
 *
 * <p>Eine Kurve wird als quadratische Bézierkurve von Start über einen Kontrollpunkt zum Ziel beschrieben
 * und in gleich viele Parameterabschnitte zerlegt, sodass jeder Abschnitt höchstens etwa
 * {@value #SAMPLE_SPACING_M} m lang ist. Die entstehende Polylinie ist die Mittellinie der Straße: Länge,
 * Position entlang der Bogenlänge, Ausrichtung und der seitliche Versatz der Spuren werden daraus von
 * {@code Polyline} bzw. {@code Lane} berechnet – also gemeinsam für Geometrie, Länge und Verbindungen.
 * Die Gegenrichtung erhält dieselben Punkte in umgekehrter Reihenfolge.</p>
 */
public final class CurveGeometry {

    /** Größter Abstand zweier Stützpunkte auf einer Kurve (m). */
    public static final double SAMPLE_SPACING_M = 4.0;
    /** Rundung der Stützpunkte (m), damit Hin- und Rückrichtung exakt übereinstimmen. */
    private static final double ROUND = 1e-3;

    private CurveGeometry() {
    }

    /** Punkt der quadratischen Bézierkurve zum Parameter t ∈ [0, 1]. */
    public static Vec2 bezier(Vec2 a, Vec2 c, Vec2 b, double t) {
        double u = 1.0 - t;
        return new Vec2(u * u * a.x() + 2 * u * t * c.x() + t * t * b.x(), u * u * a.y() + 2 * u * t * c.y() + t * t * b.y());
    }

    /**
     * Abgetastete Kurve von {@code a} über den Kontrollpunkt {@code c} nach {@code b}; erster und letzter
     * Punkt sind exakt {@code a} und {@code b}.
     */
    public static List<Vec2> quadratic(Vec2 a, Vec2 c, Vec2 b) {
        double rough = 0.0;
        Vec2 prev = a;
        for (int i = 1; i <= 64; i++) {
            Vec2 p = bezier(a, c, b, i / 64.0);
            rough += p.distanceTo(prev);
            prev = p;
        }
        int n = Math.max(4, (int) Math.ceil(rough / SAMPLE_SPACING_M));
        List<Vec2> pts = new ArrayList<>(n + 1);
        pts.add(a);
        for (int i = 1; i < n; i++) {
            pts.add(round(bezier(a, c, b, (double) i / n)));
        }
        pts.add(b);
        return List.copyOf(pts);
    }

    /**
     * Kreisbogen um {@code center} von {@code fromAngle} nach {@code toAngle} (Bogenmaß, Bildschirmwinkel:
     * y nach Süden); Anfangs- und Endpunkt werden durch {@code start} bzw. {@code end} exakt gesetzt.
     */
    public static List<Vec2> arc(Vec2 center, double radius, double fromAngle, double toAngle, Vec2 start, Vec2 end) {
        double sweep = Math.abs(toAngle - fromAngle) * radius;
        int n = Math.max(4, (int) Math.ceil(sweep / SAMPLE_SPACING_M));
        List<Vec2> pts = new ArrayList<>(n + 1);
        pts.add(start);
        for (int i = 1; i < n; i++) {
            double a = fromAngle + (toAngle - fromAngle) * i / n;
            pts.add(round(new Vec2(center.x() + radius * Math.cos(a), center.y() + radius * Math.sin(a))));
        }
        pts.add(end);
        return List.copyOf(pts);
    }

    /** Länge einer Polylinie (m). */
    public static double length(List<Vec2> pts) {
        double sum = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            sum += pts.get(i).distanceTo(pts.get(i - 1));
        }
        return sum;
    }

    /** Dieselben Punkte in umgekehrter Reihenfolge (Gegenrichtung). */
    public static List<Vec2> reversed(List<Vec2> pts) {
        List<Vec2> copy = new ArrayList<>(pts);
        Collections.reverse(copy);
        return List.copyOf(copy);
    }

    private static Vec2 round(Vec2 p) {
        return new Vec2(Math.round(p.x() / ROUND) * ROUND, Math.round(p.y() / ROUND) * ROUND);
    }
}
