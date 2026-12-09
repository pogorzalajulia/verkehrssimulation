package de.verkehrssimulation.vehicle;

/**
 * Intelligent Driver Model (IDM, Treiber/Hennecke/Helbing 2000) als Fahrzeugfolgemodell.
 *
 * <pre>
 *   a = a_max · [ 1 − (v / v₀)^δ − (s* / s)² ]
 *   s* = s₀ + max(0, v·T + v·Δv / (2·√(a_max·b)))
 * </pre>
 *
 * <p>Der gewünschte Abstand im Gleichgewicht ist {@code s₀ + v·T}, also genau die Regel des Auftrags
 * „Standabstand + eigene Geschwindigkeit × Zeitabstand“ (2 m + 10 m/s × 2 s = 22 m). Δv ist die
 * Annäherungsgeschwindigkeit an das Hindernis. Ohne Hindernis bleibt nur der freie Term.</p>
 */
public final class IntelligentDriverModel implements CarFollowingModel {

    /** Beschleunigungsexponent δ des IDM. */
    public static final double DELTA = 4.0;

    @Override
    public double acceleration(Situation s) {
        double v = s.speedMps();
        double v0 = Math.max(0.1, s.desiredSpeedMps());
        double a = s.maxAccelerationMps2();
        double b = s.comfortableDecelerationMps2();
        double free = freeRoadTerm(v, v0, a, b);
        if (!Double.isFinite(s.gapM())) {
            return free;
        }
        if (s.gapM() <= 0.0) {
            return Double.NEGATIVE_INFINITY;
        }
        double approach = v - s.obstacleSpeedMps();
        double desiredGap = s.standstillGapM()
                + Math.max(0.0, v * s.timeGapS() + v * approach / (2.0 * Math.sqrt(a * b)));
        double ratio = desiredGap / s.gapM();
        return free - a * ratio * ratio;
    }

    /**
     * Freier Term. Oberhalb des Wunschtempos (z. B. vor einer engen Kurve oder nach einem
     * Limitwechsel) wird die Variante des „Improved IDM“ (Treiber/Kesting 2013) verwendet:
     * {@code −b · (1 − (v₀/v)^(a·δ/b))}. Sie verzögert höchstens mit der Betriebsbremsung b,
     * während der klassische Term {@code a·(1 − (v/v₀)^δ)} dort unbegrenzt stark bremsen würde.
     */
    static double freeRoadTerm(double v, double v0, double a, double b) {
        if (v <= v0) {
            return a * (1.0 - Math.pow(v / v0, DELTA));
        }
        return -b * (1.0 - Math.pow(v0 / v, a * DELTA / b));
    }

    @Override
    public String name() {
        return "IDM";
    }
}
