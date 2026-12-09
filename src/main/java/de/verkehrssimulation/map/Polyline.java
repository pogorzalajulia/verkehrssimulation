package de.verkehrssimulation.map;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Unveränderlicher Linienzug in Fahrtrichtung. Liefert zu einer Entfernung entlang des Verlaufs
 * (Bogenlänge in Metern) die Weltposition und Ausrichtung. Kurven werden als fein abgetastete
 * Linienzüge dargestellt, sodass Bewegung und Zeichnung dieselbe Geometrie verwenden.
 */
public final class Polyline {

    private final List<Vec2> points;
    private final double[] cumulative;

    public Polyline(List<Vec2> points) {
        if (points == null || points.size() < 2) {
            throw new IllegalArgumentException("Ein Linienzug braucht mindestens zwei Punkte.");
        }
        List<Vec2> cleaned = new ArrayList<>();
        for (Vec2 p : points) {
            if (cleaned.isEmpty() || cleaned.get(cleaned.size() - 1).distanceTo(p) > 1e-9) {
                cleaned.add(p);
            }
        }
        if (cleaned.size() < 2) {
            throw new IllegalArgumentException("Linienzug hat die Länge null.");
        }
        this.points = Collections.unmodifiableList(cleaned);
        this.cumulative = new double[cleaned.size()];
        for (int i = 1; i < cleaned.size(); i++) {
            cumulative[i] = cumulative[i - 1] + cleaned.get(i - 1).distanceTo(cleaned.get(i));
        }
    }

    public static Polyline of(Vec2... points) {
        return new Polyline(List.of(points));
    }

    /** Kubische Bézierkurve, abgetastet mit {@code samples} Teilstücken. */
    public static Polyline cubicBezier(Vec2 p0, Vec2 p1, Vec2 p2, Vec2 p3, int samples) {
        List<Vec2> pts = new ArrayList<>(samples + 1);
        for (int i = 0; i <= samples; i++) {
            double t = (double) i / samples;
            double u = 1.0 - t;
            double b0 = u * u * u;
            double b1 = 3 * u * u * t;
            double b2 = 3 * u * t * t;
            double b3 = t * t * t;
            pts.add(new Vec2(
                    b0 * p0.x() + b1 * p1.x() + b2 * p2.x() + b3 * p3.x(),
                    b0 * p0.y() + b1 * p1.y() + b2 * p2.y() + b3 * p3.y()));
        }
        return new Polyline(pts);
    }

    public double length() {
        return cumulative[cumulative.length - 1];
    }

    public List<Vec2> points() {
        return points;
    }

    public Vec2 start() {
        return points.get(0);
    }

    public Vec2 end() {
        return points.get(points.size() - 1);
    }

    /** Position und Richtung bei Bogenlänge {@code s}; Werte außerhalb werden auf [0, Länge] begrenzt. */
    public Pose poseAt(double s) {
        double clamped = Math.max(0.0, Math.min(length(), s));
        int i = segmentIndex(clamped);
        Vec2 a = points.get(i);
        Vec2 b = points.get(i + 1);
        double segLen = cumulative[i + 1] - cumulative[i];
        double t = segLen == 0.0 ? 0.0 : (clamped - cumulative[i]) / segLen;
        return new Pose(a.lerp(b, t), b.minus(a).heading());
    }

    public Vec2 pointAt(double s) {
        return poseAt(s).position();
    }

    public double startHeading() {
        return points.get(1).minus(points.get(0)).heading();
    }

    public double endHeading() {
        int n = points.size();
        return points.get(n - 1).minus(points.get(n - 2)).heading();
    }

    private int segmentIndex(double s) {
        int lo = 0;
        int hi = cumulative.length - 2;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (cumulative[mid] <= s) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    /**
     * Seitlich versetzter Linienzug. Positive Werte verschieben nach rechts in Fahrtrichtung.
     * An Knickpunkten wird die gemittelte Normale verwendet (für die flachen Winkel der Karten ausreichend).
     */
    public Polyline offset(double lateralMeters) {
        if (lateralMeters == 0.0) {
            return this;
        }
        List<Vec2> result = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            Vec2 dirIn = i > 0 ? points.get(i).minus(points.get(i - 1)).normalized() : null;
            Vec2 dirOut = i < points.size() - 1 ? points.get(i + 1).minus(points.get(i)).normalized() : null;
            Vec2 normal;
            if (dirIn == null) {
                normal = dirOut.rightNormal();
            } else if (dirOut == null) {
                normal = dirIn.rightNormal();
            } else {
                Vec2 sum = dirIn.rightNormal().plus(dirOut.rightNormal());
                double len = sum.length();
                if (len < 1e-6) {
                    normal = dirIn.rightNormal();
                } else {
                    normal = sum.times(1.0 / len);
                    double cos = normal.dot(dirIn.rightNormal());
                    normal = normal.times(1.0 / Math.max(0.5, cos));
                }
            }
            result.add(points.get(i).plus(normal.times(lateralMeters)));
        }
        return new Polyline(result);
    }

    /** Teilstück zwischen den Bogenlängen {@code from} und {@code to} (beide begrenzt). */
    public Polyline sub(double from, double to) {
        double a = Math.max(0.0, Math.min(length(), from));
        double b = Math.max(0.0, Math.min(length(), to));
        if (b - a <= 1e-9) {
            throw new IllegalArgumentException("Teilstück hat keine positive Länge (" + from + " bis " + to + ").");
        }
        List<Vec2> pts = new ArrayList<>();
        pts.add(pointAt(a));
        for (int i = 1; i < points.size() - 1; i++) {
            if (cumulative[i] > a && cumulative[i] < b) {
                pts.add(points.get(i));
            }
        }
        pts.add(pointAt(b));
        return new Polyline(pts);
    }

    public Polyline reversed() {
        List<Vec2> rev = new ArrayList<>(points);
        Collections.reverse(rev);
        return new Polyline(rev);
    }

    /** Kürzester Abstand eines Punktes zum Linienzug sowie die zugehörige Bogenlänge. */
    public double[] project(Vec2 p) {
        double bestDist = Double.POSITIVE_INFINITY;
        double bestS = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            Vec2 a = points.get(i);
            Vec2 ab = points.get(i + 1).minus(a);
            double len2 = ab.dot(ab);
            double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, p.minus(a).dot(ab) / len2));
            Vec2 q = a.plus(ab.times(t));
            double d = q.distanceTo(p);
            if (d < bestDist) {
                bestDist = d;
                bestS = cumulative[i] + t * Math.sqrt(len2);
            }
        }
        return new double[] {bestDist, bestS};
    }

    /** Prüft, ob sich zwei Linienzüge schneiden; Berührungen innerhalb {@code endTolerance} an den Enden zählen nicht. */
    public boolean intersects(Polyline other, double endTolerance) {
        for (int i = 0; i < points.size() - 1; i++) {
            for (int j = 0; j < other.points.size() - 1; j++) {
                Vec2 hit = segmentIntersection(points.get(i), points.get(i + 1), other.points.get(j), other.points.get(j + 1));
                if (hit != null) {
                    boolean nearEndA = hit.distanceTo(start()) < endTolerance || hit.distanceTo(end()) < endTolerance;
                    boolean nearEndB = hit.distanceTo(other.start()) < endTolerance || hit.distanceTo(other.end()) < endTolerance;
                    if (!(nearEndA && nearEndB)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Erster Schnittpunkt mit einem anderen Linienzug als Bogenlängen {s auf diesem, s auf dem anderen}
     * oder {@code null}.
     */
    public double[] firstCrossing(Polyline other) {
        for (int i = 0; i < points.size() - 1; i++) {
            for (int j = 0; j < other.points.size() - 1; j++) {
                Vec2 hit = segmentIntersection(points.get(i), points.get(i + 1), other.points.get(j), other.points.get(j + 1));
                if (hit != null) {
                    return new double[] {cumulative[i] + hit.distanceTo(points.get(i)),
                            other.cumulative[j] + hit.distanceTo(other.points.get(j))};
                }
            }
        }
        return null;
    }

    private static Vec2 segmentIntersection(Vec2 p, Vec2 p2, Vec2 q, Vec2 q2) {
        Vec2 r = p2.minus(p);
        Vec2 s = q2.minus(q);
        double denom = r.cross(s);
        if (Math.abs(denom) < 1e-12) {
            return null;
        }
        Vec2 qp = q.minus(p);
        double t = qp.cross(s) / denom;
        double u = qp.cross(r) / denom;
        if (t < 0 || t > 1 || u < 0 || u > 1) {
            return null;
        }
        return p.plus(r.times(t));
    }
}
