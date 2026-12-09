package de.verkehrssimulation.experiment;

import java.util.List;

/** Festlegungen des Versuchsplans „fest gegen adaptiv“ (Abschnitt 9.3). */
public final class ExperimentPlan {

    /** Startuhrzeit 06:00 Uhr in Sekunden nach Mitternacht. */
    public static final int START_SECOND_OF_DAY = 6 * 3600;
    /** Aufwärmzeit vor dem Messfenster (s). */
    public static final long WARMUP_S = 600;
    /** Länge des Messfensters (s); gemessen wird [06:10, 07:10). */
    public static final long WINDOW_S = 3600;
    /** Ende des Fensters in Ticks seit Laufbeginn. */
    public static final long END_TICK = WARMUP_S + WINDOW_S;
    /** Startwert des ersten vollständigen Paarvergleichs. */
    public static final long REFERENCE_SEED = 42;
    /** Startwerte der Gegenprobe über mehrere Ausgangslagen, für beide Steuerungen gleich. */
    public static final List<Long> REPETITION_SEEDS = List.of(42L, 43L, 44L, 45L, 46L);
    /** Vergleichskreuzung der Referenzstadt: Hauptachse A2–A3–A4, Nebenrichtung B2–A3–C1. */
    public static final String FOCUS_INTERSECTION = "A3";
    /** Aufenthalt am Ziel zwischen zwei Versuchsfahrten (s), ausdrücklich konfiguriert. */
    public static final long STAY_S = 30;
    /** Zusatz zum Startwert für die Ziehung des Fahrtenplans (eigener Strom, vor beiden Läufen festgelegt). */
    public static final long DEMAND_STREAM_OFFSET = 7_000_019L;
    /** Forschungsfrage. */
    public static final String QUESTION = "Wie verändert sich die verkehrsbedingte Wartezeit je abgeschlossener Fahrt, wenn unter "
            + "identischer vorbereiteter Nachfrage die Ampelsteuerung von fest auf adaptiv wechselt? Haupt- und Nebenrichtung an "
            + FOCUS_INTERSECTION + " getrennt.";

    private ExperimentPlan() {
    }
}
