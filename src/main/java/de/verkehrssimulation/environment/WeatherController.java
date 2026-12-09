package de.verkehrssimulation.environment;

import de.verkehrssimulation.common.RandomStream;

import java.util.ArrayList;
import java.util.List;

/**
 * Wetterzustand eines Laufs (Abschnitt 6.6/6.6.1). Wird einmal je Modellsekunde zu Tickbeginn nach den
 * Befehlen ausgewertet:
 * <ul>
 *   <li><b>manuell:</b> keine automatische Änderung;</li>
 *   <li><b>Plan:</b> Ein Eintrag für die Sekunde {@code t} gilt ab {@code t};</li>
 *   <li><b>Zufall:</b> bei {@code t = 900, 1800, …} ein vorbereiteter Wert aus Strom 4 entscheidet
 *       (Wechsel bei u &lt; 0,30), ein zweiter wählt gleichwahrscheinlich eine der vier anderen Arten. Je
 *       Prüfung werden stets genau zwei Werte gezogen.</li>
 * </ul>
 * Ein manueller Eingriff stellt den Modus ab seiner Befehlsgrenze auf „manuell“; da Befehle vor der
 * automatischen Auswertung angewendet werden, verdrängt er einen Planeintrag derselben Sekunde.
 */
public final class WeatherController {

    public static final int RANDOM_CHECK_INTERVAL_S = 900;
    public static final double RANDOM_CHANGE_PROBABILITY = 0.30;

    /** Ein Wetterwechsel für Protokoll und Ereignisliste. */
    public record Change(long tick, Weather from, Weather to, String cause) {
    }

    private final RandomStream random;
    private final List<WeatherSetup.PlanEntry> plan;
    private Weather current;
    private WeatherMode mode;
    private int nextPlan;
    private final List<Change> history = new ArrayList<>();

    public WeatherController(WeatherSetup setup, RandomStream random) {
        this.random = random;
        this.current = setup.initial();
        this.mode = setup.mode();
        this.plan = setup.plan();
    }

    /** Automatische Auswertung zu Tickbeginn; liefert einen Wechsel oder {@code null}. */
    public Change update(long tick) {
        switch (mode) {
            case MANUAL -> {
                return null;
            }
            case PLAN -> {
                Weather target = null;
                while (nextPlan < plan.size() && plan.get(nextPlan).atSecond() <= tick) {
                    target = plan.get(nextPlan).weather();
                    nextPlan++;
                }
                return target == null ? null : change(tick, target, "Wetterplan");
            }
            case RANDOM -> {
                if (tick == 0 || tick % RANDOM_CHECK_INTERVAL_S != 0) {
                    return null;
                }
                double u = random.nextUnit();
                double pick = random.nextUnit();
                if (u >= RANDOM_CHANGE_PROBABILITY) {
                    return null;
                }
                List<Weather> others = new ArrayList<>();
                for (Weather w : Weather.values()) {
                    if (w != current) {
                        others.add(w);
                    }
                }
                return change(tick, others.get(Math.min(others.size() - 1, (int) Math.floor(pick * others.size()))), "Zufallswechsel");
            }
        }
        return null;
    }

    /** Manueller Eingriff: setzt das Wetter und schaltet ab sofort auf „manuell“. */
    public Change setManual(long tick, Weather weather) {
        mode = WeatherMode.MANUAL;
        return change(tick, weather, "manuell");
    }

    private Change change(long tick, Weather target, String cause) {
        if (target == current) {
            return null;
        }
        Change c = new Change(tick, current, target, cause);
        current = target;
        history.add(c);
        return c;
    }

    public Weather current() {
        return current;
    }

    public WeatherMode mode() {
        return mode;
    }

    public List<Change> history() {
        return List.copyOf(history);
    }

    /** Zahl der bisher gezogenen Werte (Wiederherstellung). */
    public long draws() {
        return random.drawCount();
    }
}
