package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.Require;

/**
 * Zeiten der Signalsteuerung in Sekunden (Interviewpunkte 14–17, Abschnitt 6.2/6.3).
 *
 * @param mainGreenS     festes Grün der Hauptrichtung (Standard 40)
 * @param sideGreenS     festes Grün der Nebenrichtung (Standard 20)
 * @param yellowS        Gelb bei jedem regulären Wechsel (fest 3)
 * @param allRedS        Alles-Rot danach (fest 2)
 * @param adaptiveMinS   adaptives Mindestgrün (fest 15, ab S09)
 * @param adaptiveMaxS   adaptives Höchstgrün (fest 50, ab S09)
 */
public record SignalTiming(int mainGreenS, int sideGreenS, int yellowS, int allRedS, int adaptiveMinS, int adaptiveMaxS) {

    public static final SignalTiming DEFAULT = new SignalTiming(40, 20, 3, 2, 15, 50);

    public SignalTiming {
        Require.inRange(mainGreenS, 5, 120, "Hauptgrün (s)");
        Require.inRange(sideGreenS, 5, 120, "Nebengrün (s)");
        if (yellowS != 3 || allRedS != 2) {
            throw new IllegalArgumentException("Gelb (3 s) und Alles-Rot (2 s) sind feste Projektvorgaben.");
        }
        if (adaptiveMinS != 15 || adaptiveMaxS != 50) {
            throw new IllegalArgumentException("Adaptives Grün 15–50 s ist eine feste Projektvorgabe.");
        }
    }

    /** Dauer des Übergangs zwischen zwei Grünphasen (Gelb + Alles-Rot). */
    public int clearanceS() {
        return yellowS + allRedS;
    }
}
