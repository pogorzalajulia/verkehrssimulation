package de.verkehrssimulation.map;

/** Art einer Fahrbeziehung, bestimmt aus der Richtungsänderung zwischen Ein- und Ausfahrt. */
public enum TurnType {
    STRAIGHT("geradeaus"), RIGHT("rechts"), LEFT("links"), U_TURN("wenden");

    /** Grenzwinkel zwischen „geradeaus“ und Abbiegen. */
    static final double STRAIGHT_LIMIT_RAD = Math.toRadians(30);
    static final double U_TURN_LIMIT_RAD = Math.toRadians(150);

    private final String label;

    TurnType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * Klassifiziert eine Richtungsänderung. Bei y nach Süden ist eine positive Änderung eine
     * Drehung im Uhrzeigersinn, also ein Rechtsabbiegen.
     */
    public static TurnType classify(double headingIn, double headingOut) {
        double delta = normalize(headingOut - headingIn);
        double abs = Math.abs(delta);
        if (abs < STRAIGHT_LIMIT_RAD) {
            return STRAIGHT;
        }
        if (abs > U_TURN_LIMIT_RAD) {
            return U_TURN;
        }
        return delta > 0 ? RIGHT : LEFT;
    }

    static double normalize(double angle) {
        double a = angle;
        while (a <= -Math.PI) {
            a += 2 * Math.PI;
        }
        while (a > Math.PI) {
            a -= 2 * Math.PI;
        }
        return a;
    }
}
