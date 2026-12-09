package de.verkehrssimulation.events;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.environment.Weather;

import java.util.List;
import java.util.Optional;
import java.util.function.DoubleSupplier;

/**
 * Zufallsunfall je Straßenrichtung (Abschnitt 6.6.1, Interviewpunkt 34). Alle 60 simulierten
 * Sekunden gibt es je Straßenrichtung höchstens einen vorbereiteten Versuch:
 * <pre>
 *   D = belegte Längsmeter auf befahrbaren Spuren / deren verfügbare Spurlänge, begrenzt auf [0, 1]
 *   p = min(0,02; 0,004 × D × Wetterfaktor)
 *   Auslösung, wenn der vorbereitete Wert u aus [0, 1) kleiner als p ist
 * </pre>
 * Ohne belegte Länge, ohne befahrbare Spurlänge oder ohne geeignetes Fahrzeug (fährt mit mindestens
 * 2 m/s, Front auf einer Spur dieser Straße) entsteht an dieser Stelle kein Versuch und es wird nichts
 * gezogen. Jeder gültige Versuch zieht genau drei Werte aus dem Ereignisstrom: u, die Fahrzeugwahl und
 * die Schwere (60 % leicht, 30 % mittel, 10 % schwer). Die Zahl der Ziehungen hängt damit nur vom
 * Simulationszustand ab, nie von der Bildrate. Aus diesen Modellwerten lassen sich keine Aussagen über
 * reale Unfallraten ableiten.
 */
public final class RandomAccidentModel {

    public static final long CHECK_INTERVAL_S = 60;
    public static final double BASE_RATE = 0.004;
    public static final double MAX_PROBABILITY = 0.02;
    public static final double MIN_CANDIDATE_SPEED_MPS = 2.0;
    public static final int DRAWS_PER_ATTEMPT = 3;

    /** Ein festgehaltener Versuch. */
    public record Attempt(String roadId, long tick, double density, double weatherFactor, double probability,
                          double u, boolean triggered, int vehicleId, Severity severity) {

        public String describe() {
            return Units.format("Zufallsversuch %s bei t = %d s: D = %.3f, Wetterfaktor %.1f, p = %.5f, u = %.5f → %s",
                    roadId, tick, density, weatherFactor, probability, u,
                    triggered ? "Unfall V" + vehicleId + " (" + severity.label() + ")" : "kein Unfall");
        }
    }

    private RandomAccidentModel() {
    }

    public static boolean isCheckTick(long tick) {
        return tick > 0 && tick % CHECK_INTERVAL_S == 0;
    }

    /** D = belegt / verfügbar, begrenzt auf [0, 1]; 0 ohne verfügbare Spurlänge. */
    public static double density(double occupiedM, double availableM) {
        if (!(availableM > 0.0) || !(occupiedM > 0.0)) {
            return 0.0;
        }
        return Math.min(1.0, occupiedM / availableM);
    }

    /** p = min(0,02; 0,004 × D × Wetterfaktor). */
    public static double probability(double density, double weatherFactor) {
        if (density < 0.0 || density > 1.0 || !(weatherFactor > 0.0)) {
            throw new IllegalArgumentException("Ungültige Werte D = " + density + ", Wetterfaktor = " + weatherFactor);
        }
        return Math.min(MAX_PROBABILITY, BASE_RATE * density * weatherFactor);
    }

    /** Auslösung genau dann, wenn u &lt; p. */
    public static boolean triggers(double u, double probability) {
        return u < probability;
    }

    /**
     * Führt einen Versuch aus, sofern er gültig ist.
     *
     * @param candidateIds geeignete Fahrzeuge der Straßenrichtung, aufsteigend nach ID
     * @param values       vorbereitete Werte aus [0, 1), im Lauf der Ereignis-Zufallsstrom
     */
    public static Optional<Attempt> attempt(String roadId, long tick, double density, Weather weather,
                                            List<Integer> candidateIds, DoubleSupplier values) {
        if (density <= 0.0 || candidateIds.isEmpty()) {
            return Optional.empty();
        }
        double p = probability(density, weather.accidentFactor());
        double u = values.getAsDouble();
        double pick = values.getAsDouble();
        double severityValue = values.getAsDouble();
        boolean triggered = triggers(u, p);
        int vehicleId = candidateIds.get(Math.min(candidateIds.size() - 1, (int) Math.floor(pick * candidateIds.size())));
        Severity severity = Severity.fromUnit(severityValue);
        return Optional.of(new Attempt(roadId, tick, density, weather.accidentFactor(), p, u, triggered,
                triggered ? vehicleId : 0, triggered ? severity : null));
    }
}
