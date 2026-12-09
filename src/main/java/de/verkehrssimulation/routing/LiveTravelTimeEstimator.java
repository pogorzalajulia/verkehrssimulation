package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Road;

/**
 * Fahrzeitschätzer mit Verkehrslage (Abschnitt 5.4/5.5, Interviewpunkt 87):
 * <pre>
 *   Straße:   Länge / (min(Fahrzeuglimit, Straßenlimit) × Wetter) + Auflagenzuschlag + 2 s × wartende Fahrzeuge
 *   Übergang: geschätzte Zeit bis zum nächsten passenden Grün (0 s bei aktuellem Grün)
 * </pre>
 * Die Abflusszeit einer Warteschlange gehört zur Straße, der Signalanteil genau einmal zur
 * Fahrbeziehung am Knoten. So wird dieselbe Wartezeit nicht doppelt angesetzt: Die Zeit bis Grün
 * deckt das Warten des ersten Fahrzeugs ab, die 2 s je Fahrzeug nur den Zusatzaufwand der
 * voranstehenden.
 *
 * <p>Die Datenerfassung ist über {@link TrafficState} entkoppelt; der Simulationskern liefert den für
 * die Suche eingefrorenen Stand, Tests können ihn frei vorgeben.</p>
 */
public final class LiveTravelTimeEstimator implements TravelTimeEstimator {

    /** Zusätzliche Abflusszeit je wartendem Fahrzeug im Referenzmodell (s). */
    public static final double QUEUE_DISCHARGE_S_PER_VEHICLE = 2.0;

    /** Beobachtete Verkehrslage, wie sie der Schätzer liest. */
    public interface TrafficState {

        /** Zahl der wartenden (langsamer als 5 km/h) Fahrzeuge auf der gerichteten Straße. */
        int queuedVehicles(String roadId);

        /**
         * Geschätzte Signalwartezeit für den Übergang {@code from → to} (Minimum über die zulässigen
         * Fahrbeziehungen); 0 ohne Ampel.
         */
        double signalDelaySeconds(Road from, Road to, AccessClass access);

        /** Stand der Daten für Protokoll und Routentest, z. B. „Signalstand t = 120 s“. */
        String describe();

        /** Geschwindigkeitsfaktor des aktuellen Wetters (Abschnitt 6.6.1); 1 bei klarem Wetter. */
        default double weatherSpeedFactor() {
            return 1.0;
        }

        /**
         * Zusatzzeit durch Geschwindigkeitsauflagen von Ereignissen auf der Straße (z. B. 20 km/h an einer
         * Baustelle) gegenüber der Freifahrt; 0 ohne Auflage.
         */
        default double restrictionSeconds(Road road, TravelerProfile profile) {
            return 0.0;
        }
    }

    /** Leerer Stand: entspricht der Freifahrt. */
    public static final TrafficState FREE_FLOW = new TrafficState() {
        @Override
        public int queuedVehicles(String roadId) {
            return 0;
        }

        @Override
        public double signalDelaySeconds(Road from, Road to, AccessClass access) {
            return 0.0;
        }

        @Override
        public String describe() {
            return "ohne Verkehrslage";
        }
    };

    private final double weatherSpeedFactor;
    private final TrafficState state;

    public LiveTravelTimeEstimator(TrafficState state) {
        this(state, 1.0);
    }

    public LiveTravelTimeEstimator(TrafficState state, double weatherSpeedFactor) {
        if (state == null) {
            throw new IllegalArgumentException("Verkehrslage fehlt.");
        }
        // Prüft den Wetterfaktor mit derselben Regel wie die Freifahrt.
        new FreeFlowTravelTimeEstimator(weatherSpeedFactor);
        this.state = state;
        this.weatherSpeedFactor = weatherSpeedFactor;
    }

    @Override
    public double roadSeconds(Road road, TravelerProfile profile) {
        double extra = state.restrictionSeconds(road, profile);
        if (!Double.isFinite(extra) || extra < 0.0) {
            throw new IllegalStateException("Ungültiger Auflagenzuschlag " + extra + " auf " + road.id());
        }
        return FreeFlowTravelTimeEstimator.seconds(road.lengthM(), profile.maxSpeedMps(), road.speedLimitMps(),
                profile.respectRoadLimits(), weatherFactor(), queueSeconds(road), extra);
    }

    /** Wirksamer Wetterfaktor: fester Faktor des Schätzers × aktueller Faktor der Verkehrslage. */
    public double weatherFactor() {
        double live = state.weatherSpeedFactor();
        if (!(live > 0.0) || live > 1.0) {
            throw new IllegalStateException("Ungültiger Wetterfaktor " + live);
        }
        return weatherSpeedFactor * live;
    }

    /** Abflusszuschlag der Straße: 2 s je wartendem Fahrzeug. */
    public double queueSeconds(Road road) {
        int queued = state.queuedVehicles(road.id());
        if (queued < 0) {
            throw new IllegalStateException("Negative Warteschlange auf " + road.id());
        }
        return QUEUE_DISCHARGE_S_PER_VEHICLE * queued;
    }

    @Override
    public double transitionSeconds(Road from, Road to, TravelerProfile profile) {
        double delay = state.signalDelaySeconds(from, to, profile.access());
        if (!Double.isFinite(delay) || delay < 0.0) {
            throw new IllegalStateException("Ungültige Signalwartezeit " + delay + " für " + from.id() + " → " + to.id());
        }
        return delay;
    }

    public TrafficState state() {
        return state;
    }

    @Override
    public String describe() {
        return Units.format("Freifahrt (Wetterfaktor %.2f) + Auflagen + %.0f s je wartendem Fahrzeug + Zeit bis Grün; %s",
                weatherFactor(), QUEUE_DISCHARGE_S_PER_VEHICLE, state.describe());
    }
}
