package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.traffic.SignalMode;

import java.util.Map;
import java.util.TreeMap;

/**
 * Vor einem Lauf wählbare Szenariowerte (Abschnitt „Standardkonfiguration“). Unveränderlich; jede
 * Änderung erzeugt über die {@code with…}-Methoden eine neue, erneut geprüfte Konfiguration.
 * Dieselbe Prüfung gilt für Anzeige, Speicherung und Simulationskern.
 *
 * @param seed               Startwert aller Zufallsströme (Standard 42)
 * @param subStepsPerSecond  Bewegungsintervalle je simulierter Sekunde (Standard 10, erlaubt 1–100)
 * @param startSecondOfDay   Startuhrzeit in Sekunden nach Mitternacht (Standard 06:00 = 21 600)
 * @param respectRoadLimits  Straßenlimits beachten (Standard ja); das Fahrzeuglimit gilt immer
 * @param standstillGapM     Standabstand s₀ in m (Standard 2, erlaubt 0,5–10)
 * @param timeGapS           Zeitabstand T in s (Standard 2, erlaubt 0,5–5)
 * @param reactionTimeS      Reaktionszeit der Vorausschau in s (Standard 1,0, erlaubt 0,3–3)
 * @param parkingProfile     Parkprofil (Standard: begrenzt, wie in der Referenzstadt)
 * @param rerouteThresholdS  Mindestzeitersparnis einer Stauumleitung in ganzen Sekunden (Standard 45, erlaubt 30–60)
 * @param signalMode         stadtweite Ampelvorgabe fest/adaptiv (Standard fest)
 * @param signalOverrides    Modus je Kreuzung, der die Stadtvorgabe überschreibt (Standard keine)
 * @param randomAccidents    Zufallsunfälle nach Abschnitt 6.6.1 (Standard an; Tests mit vorgegebenen
 *                           Unfällen schalten sie aus)
 * @param closureStrategy    Verhalten bei Sperrung auf der Route (Standard „Umleiten“)
 * @param hearingRangeM      Hörabstand des Martinshorns entlang des Fahrwegs in m (Standard 300, erlaubt 50–1000)
 * @param accidentDraws      Herkunft der Zufallswerte für Zufallsunfälle (Standard Ereignisstrom; für Vergleichspaare
 *                           vorbereitete Werte je Straße und Versuchszeitpunkt, S15)
 */
public record SimulationConfig(long seed, int subStepsPerSecond, int startSecondOfDay, boolean respectRoadLimits,
                               double standstillGapM, double timeGapS, double reactionTimeS,
                               ParkingProfile parkingProfile, int rerouteThresholdS, SignalMode signalMode,
                               Map<String, SignalMode> signalOverrides, boolean randomAccidents,
                               ClosureStrategy closureStrategy, double hearingRangeM, AccidentDraws accidentDraws) {

    public static final long DEFAULT_SEED = 42L;
    public static final int DEFAULT_SUB_STEPS = 10;
    public static final int MIN_SUB_STEPS = 1;
    public static final int MAX_SUB_STEPS = 100;
    public static final int DEFAULT_START_SECOND_OF_DAY = 6 * 3600;
    public static final double DEFAULT_STANDSTILL_GAP_M = 2.0;
    public static final double DEFAULT_TIME_GAP_S = 2.0;
    public static final double DEFAULT_REACTION_TIME_S = 1.0;
    /** Abstand der Front zur Haltelinie bzw. zum Ankunftspunkt beim Anhalten in m. */
    public static final double STOP_LINE_MARGIN_M = 0.5;
    public static final int DEFAULT_REROUTE_THRESHOLD_S = 45;
    public static final double DEFAULT_HEARING_RANGE_M = 300.0;

    public SimulationConfig {
        Require.inRange(subStepsPerSecond, MIN_SUB_STEPS, MAX_SUB_STEPS, "Subschritte je Sekunde");
        Require.inRange(startSecondOfDay, 0, 86_399, "Startzeit (Sekunde des Tages)");
        Require.inRange(standstillGapM, 0.5, 10.0, "Standabstand (m)");
        Require.inRange(timeGapS, 0.5, 5.0, "Zeitabstand (s)");
        Require.inRange(reactionTimeS, 0.3, 3.0, "Reaktionszeit (s)");
        Require.notNull(parkingProfile, "Parkprofil");
        Require.inRange(rerouteThresholdS, 30, 60, "Mindestzeitersparnis Stauumleitung (s)");
        Require.notNull(signalMode, "Ampelmodus");
        Require.notNull(signalOverrides, "Ampelmodus je Kreuzung");
        Require.notNull(closureStrategy, "Verhalten bei Sperrung");
        Require.inRange(hearingRangeM, 50.0, 1000.0, "Hörabstand Martinshorn (m)");
        Require.notNull(accidentDraws, "Zufallswerte für Unfälle");
        signalOverrides = java.util.Collections.unmodifiableMap(new TreeMap<>(signalOverrides));
    }

    public static SimulationConfig defaults() {
        return new SimulationConfig(DEFAULT_SEED, DEFAULT_SUB_STEPS, DEFAULT_START_SECOND_OF_DAY, true,
                DEFAULT_STANDSTILL_GAP_M, DEFAULT_TIME_GAP_S, DEFAULT_REACTION_TIME_S, ParkingProfile.LIMITED,
                DEFAULT_REROUTE_THRESHOLD_S, SignalMode.FIXED, Map.of(), true, ClosureStrategy.DETOUR,
                DEFAULT_HEARING_RANGE_M, AccidentDraws.STREAM);
    }

    public SimulationConfig withSeed(long value) {
        return new SimulationConfig(value, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withSubStepsPerSecond(int value) {
        return new SimulationConfig(seed, value, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withStartSecondOfDay(int value) {
        return new SimulationConfig(seed, subStepsPerSecond, value, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withRespectRoadLimits(boolean value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, value, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withGaps(double standstill, double timeGap) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstill, timeGap, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withParkingProfile(ParkingProfile value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, value, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withRerouteThresholdS(int value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, value, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withSignalMode(SignalMode value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, value, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    /** Überschreibt den Modus einer Kreuzung ({@code null} entfernt die Überschreibung). */
    public SimulationConfig withSignalOverride(String intersectionId, SignalMode value) {
        Map<String, SignalMode> copy = new TreeMap<>(signalOverrides);
        if (value == null) {
            copy.remove(intersectionId);
        } else {
            copy.put(intersectionId, value);
        }
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, copy, randomAccidents, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withRandomAccidents(boolean value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, value, closureStrategy, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withClosureStrategy(ClosureStrategy value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, value, hearingRangeM, accidentDraws);
    }

    public SimulationConfig withHearingRangeM(double value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, value, accidentDraws);
    }

    public SimulationConfig withAccidentDraws(AccidentDraws value) {
        return new SimulationConfig(seed, subStepsPerSecond, startSecondOfDay, respectRoadLimits, standstillGapM, timeGapS, reactionTimeS, parkingProfile, rerouteThresholdS, signalMode, signalOverrides, randomAccidents, closureStrategy, hearingRangeM, value);
    }

    /** Dauer eines Subschritts in Sekunden (1 / Teilung). */
    public double subStepSeconds() {
        return 1.0 / subStepsPerSecond;
    }
}
