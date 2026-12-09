package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;

/**
 * Modelluhr aus ganzen Sekunden und Subschrittindizes (Abschnitt 4.1). Die Uhrzeit wird nie per
 * Fließkommaaddition aufgebaut: {@link #tick()} zählt vollständig simulierte Sekunden seit Laufbeginn,
 * die Tageszeit ergibt sich daraus und aus der Startzeit. Laufzeit und Tageszeit bleiben getrennt.
 */
public final class SimulationClock {

    private final int startSecondOfDay;
    private final int subStepsPerSecond;
    private long tick;

    public SimulationClock(int startSecondOfDay, int subStepsPerSecond) {
        this.startSecondOfDay = startSecondOfDay;
        this.subStepsPerSecond = subStepsPerSecond;
    }

    /** Vollständig simulierte Sekunden seit Laufbeginn; der nächste Tick ist das Intervall [tick, tick + 1). */
    public long tick() {
        return tick;
    }

    public int subStepsPerSecond() {
        return subStepsPerSecond;
    }

    public double subStepSeconds() {
        return 1.0 / subStepsPerSecond;
    }

    public int startSecondOfDay() {
        return startSecondOfDay;
    }

    /** Absolute Sekunde seit Mitternacht des ersten Tages. */
    public long absoluteSecond() {
        return startSecondOfDay + tick;
    }

    /** Sekunde des aktuellen Tages, 0–86 399. */
    public int secondOfDay() {
        return (int) (absoluteSecond() % 86_400L);
    }

    /** Laufender Tag, beginnend bei 1. */
    public int day() {
        return (int) (absoluteSecond() / 86_400L) + 1;
    }

    public String timeOfDayText() {
        return Units.formatTimeOfDay(secondOfDay());
    }

    /** Wird ausschließlich vom Simulationskern am Ende eines vollständigen Ticks aufgerufen. */
    void advance() {
        tick++;
    }

    /** Für die Fortsetzung eines gespeicherten Laufs (S14). */
    void restore(long savedTick) {
        if (savedTick < 0) {
            throw new IllegalArgumentException("Tick darf nicht negativ sein.");
        }
        this.tick = savedTick;
    }
}
