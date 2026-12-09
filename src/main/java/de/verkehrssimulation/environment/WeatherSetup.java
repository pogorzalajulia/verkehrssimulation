package de.verkehrssimulation.environment;

import java.util.ArrayList;
import java.util.List;

/**
 * Wetter eines Szenarios: Startwetter, Modus und – im Planmodus – die Folge der Wechsel.
 *
 * @param plan Einträge (Sekunde seit Laufbeginn, Wetter), streng aufsteigend; nur im Planmodus erlaubt
 */
public record WeatherSetup(Weather initial, WeatherMode mode, List<PlanEntry> plan) {

    /** Ein planmäßiger Wechsel zur Sekunde {@code atSecond} seit Laufbeginn. */
    public record PlanEntry(long atSecond, Weather weather) {
        public PlanEntry {
            if (atSecond < 0) {
                throw new IllegalArgumentException("Wetterplan: Zeitpunkt " + atSecond + " liegt vor dem Laufbeginn.");
            }
            if (weather == null) {
                throw new IllegalArgumentException("Wetterplan: Wetter fehlt bei " + atSecond + " s.");
            }
        }
    }

    public WeatherSetup {
        if (initial == null || mode == null) {
            throw new IllegalArgumentException("Wetter: Startwetter und Modus sind Pflicht.");
        }
        plan = List.copyOf(plan);
        if (mode != WeatherMode.PLAN && !plan.isEmpty()) {
            throw new IllegalArgumentException("Wetter: Ein Plan ist nur im Planmodus zulässig.");
        }
        for (int i = 1; i < plan.size(); i++) {
            if (plan.get(i).atSecond() <= plan.get(i - 1).atSecond()) {
                throw new IllegalArgumentException("Wetterplan nicht streng aufsteigend: " + plan.get(i - 1).atSecond()
                        + " s vor " + plan.get(i).atSecond() + " s (höchstens ein Eintrag je Zeitpunkt).");
            }
        }
    }

    /** Referenzstadt: klar, manuell. */
    public static WeatherSetup clear() {
        return new WeatherSetup(Weather.CLEAR, WeatherMode.MANUAL, List.of());
    }

    public static WeatherSetup random(Weather initial) {
        return new WeatherSetup(initial, WeatherMode.RANDOM, List.of());
    }

    /** Planmodus aus Paaren (Sekunde, Wetter). */
    public static WeatherSetup plan(Weather initial, Object... secondWeatherPairs) {
        List<PlanEntry> entries = new ArrayList<>();
        for (int i = 0; i + 1 < secondWeatherPairs.length; i += 2) {
            entries.add(new PlanEntry(((Number) secondWeatherPairs[i]).longValue(), (Weather) secondWeatherPairs[i + 1]));
        }
        return new WeatherSetup(initial, WeatherMode.PLAN, entries);
    }
}
