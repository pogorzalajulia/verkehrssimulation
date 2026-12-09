package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.Road;

/**
 * Strategie zur Schätzung von Kantenkosten in Sekunden. Die Datenerfassung (Stau, Signale, Wetter)
 * ist von der Suche entkoppelt: Dijkstra kennt nur diese Schnittstelle.
 *
 * <p>Eine Ampelwartezeit gehört zu einem Übergang, nicht zur ganzen Straße; sie wird deshalb über
 * {@link #transitionSeconds} genau einmal je Bewegung angesetzt.</p>
 */
public interface TravelTimeEstimator {

    /** Fahrzeit über die Straße in Sekunden; endlich und positiv. */
    double roadSeconds(Road road, TravelerProfile profile);

    /** Zusatzzeit für den Übergang von {@code from} nach {@code to} (z. B. Signal); Standard 0. */
    default double transitionSeconds(Road from, Road to, TravelerProfile profile) {
        return 0.0;
    }

    /** Kurzbeschreibung des Kostenstands für Protokoll und Routentest. */
    String describe();
}
