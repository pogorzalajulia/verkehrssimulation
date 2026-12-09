package de.verkehrssimulation.map;

/**
 * Zulässige Fahrbeziehung über eine Kreuzungsfläche von einer Eingangsspur zu einer Ausgangsspur.
 * Ihre Geometrie ist eine Bézierkurve vom Spurende (Haltelinie) zum Spuranfang der Ausfahrt.
 * Welche Fahrbeziehungen sich räumlich schneiden, hält {@link RoadNetwork#conflictsOf(String)} fest.
 */
public final class Movement implements PathSegment {

    /** Modellannahme: zulässige Querbeschleunigung beim Abbiegen in m/s². */
    public static final double LATERAL_ACCELERATION_MPS2 = 2.0;
    /** Untergrenze der Abbiegegeschwindigkeit in m/s, damit sehr enge Kurven befahrbar bleiben. */
    public static final double MIN_TURN_SPEED_MPS = 2.0;

    private final String id;
    private final String intersectionId;
    private final Lane fromLane;
    private final Lane toLane;
    private final Polyline geometry;
    private final TurnType turnType;
    private final double speedLimitMps;
    private final double curveSpeedMps;

    Movement(String id, String intersectionId, Lane fromLane, Lane toLane) {
        this.id = id;
        this.intersectionId = intersectionId;
        this.fromLane = fromLane;
        this.toLane = toLane;
        Pose start = fromLane.poseAt(fromLane.lengthM());
        Pose end = toLane.poseAt(0.0);
        double chord = start.position().distanceTo(end.position());
        this.turnType = TurnType.classify(start.headingRadians(), end.headingRadians());
        if (chord < 1e-6) {
            // Spuren stoßen direkt aneinander (Knoten ohne Fläche): ein kurzes gerades Verbindungsstück.
            Vec2 dir = start.direction();
            this.geometry = Polyline.of(start.position(), start.position().plus(dir.times(0.01)));
        } else {
            double handle = chord * (turnType == TurnType.U_TURN ? 0.9 : 0.45);
            Vec2 p1 = start.position().plus(start.direction().times(handle));
            Vec2 p2 = end.position().minus(end.direction().times(handle));
            this.geometry = Polyline.cubicBezier(start.position(), p1, p2, end.position(), 16);
        }
        double roadLimit = Math.min(fromLane.speedLimitMps(), toLane.speedLimitMps());
        if (turnType == TurnType.STRAIGHT) {
            this.curveSpeedMps = Double.POSITIVE_INFINITY;
        } else {
            // v = sqrt(a_quer × r) mit r ≈ Bogenlänge / Richtungsänderung
            double angle = Math.abs(TurnType.normalize(end.headingRadians() - start.headingRadians()));
            double radius = geometry.length() / Math.max(angle, 1e-3);
            this.curveSpeedMps = Math.max(MIN_TURN_SPEED_MPS, Math.sqrt(LATERAL_ACCELERATION_MPS2 * radius));
        }
        this.speedLimitMps = Math.min(roadLimit, curveSpeedMps);
    }

    @Override
    public String id() {
        return id;
    }

    public String intersectionId() {
        return intersectionId;
    }

    public Lane fromLane() {
        return fromLane;
    }

    public Lane toLane() {
        return toLane;
    }

    public TurnType turnType() {
        return turnType;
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
        return speedLimitMps;
    }

    /** Physikalische Kurvengeschwindigkeit; gilt auch bei abgeschaltetem Straßenlimit. Geradeaus: unendlich. */
    public double curveSpeedMps() {
        return curveSpeedMps;
    }

    @Override
    public boolean allows(AccessClass access) {
        return fromLane.allows(access) && toLane.allows(access);
    }

    @Override
    public String toString() {
        return "Fahrbeziehung " + fromLane.id() + " → " + toLane.id() + " (" + turnType.label() + ")";
    }
}
