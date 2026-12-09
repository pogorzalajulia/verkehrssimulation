package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.common.Require;

/**
 * Schwellenregel der Stauumleitung (Interviewpunkt 85, Abschnitt 5.4): Ein Fahrzeug wechselt nur,
 * wenn die verbleibende Fahrzeit der Alternative ab demselben Bezugspunkt um <b>mindestens</b> die
 * gewählte Schwelle kürzer ist. Mit 45 s und 145 s für die Alternative bleibt ein Fahrzeug bei
 * 189 s Rest auf dem alten Weg (44 s Ersparnis) und wechselt bei 190 s (45 s).
 *
 * @param oldRemainingS Restfahrzeit auf der bisherigen Route (s)
 * @param newRemainingS Restfahrzeit auf der Alternative (s)
 * @param thresholdS    gewählte Mindestersparnis in ganzen Sekunden (30–60)
 * @param switchRoute   {@code true}, wenn gewechselt wird
 */
public record RerouteDecision(double oldRemainingS, double newRemainingS, int thresholdS, boolean switchRoute) {

    /** Toleranz gegen Rundungsfehler beim Summieren von Kantenzeiten (s). */
    static final double EPSILON_S = 1e-6;

    public static RerouteDecision decide(double oldRemainingS, double newRemainingS, int thresholdS) {
        Require.nonNegativeFinite(oldRemainingS, "Restfahrzeit alte Route");
        Require.nonNegativeFinite(newRemainingS, "Restfahrzeit Alternative");
        Require.inRange(thresholdS, 30, 60, "Mindestzeitersparnis (s)");
        boolean switchRoute = oldRemainingS - newRemainingS >= thresholdS - EPSILON_S;
        return new RerouteDecision(oldRemainingS, newRemainingS, thresholdS, switchRoute);
    }

    /**
     * Sperrung des alten Weges (Abschnitt 5.4.1): Im Modus „Umleiten“ gilt jede verfügbare legale
     * Ersatzroute unabhängig von der Ersparnis; die alte Restfahrzeit ist unbegrenzt.
     */
    public static RerouteDecision forClosure(double newRemainingS, int thresholdS) {
        Require.nonNegativeFinite(newRemainingS, "Restfahrzeit Alternative");
        return new RerouteDecision(Double.POSITIVE_INFINITY, newRemainingS, thresholdS, true);
    }

    public boolean closure() {
        return Double.isInfinite(oldRemainingS);
    }

    public double savingsS() {
        return oldRemainingS - newRemainingS;
    }

    public String describe() {
        if (closure()) {
            return Units.format("alter Weg gesperrt, neu %.0f s → Umleitung ohne Ersparnisschwelle", newRemainingS);
        }
        return Units.format("alt %.0f s, neu %.0f s, Ersparnis %.0f s %s Schwelle %d s → %s", oldRemainingS,
                newRemainingS, savingsS(), switchRoute ? "≥" : "<", thresholdS, switchRoute ? "Umleitung" : "bleibt");
    }
}
