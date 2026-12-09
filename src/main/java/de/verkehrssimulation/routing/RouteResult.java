package de.verkehrssimulation.routing;

import de.verkehrssimulation.common.Units;

/**
 * Ergebnis einer Routensuche oder -prüfung. Die Fälle sind getrennt, damit ein fehlender Weg nie
 * durch eine ungültige Route oder {@code null} mit unklarer Bedeutung ersetzt wird.
 */
public sealed interface RouteResult {

    /** Klartext für Oberfläche und Protokoll. */
    String message();

    default boolean isFound() {
        return this instanceof Found;
    }

    /** Eine gültige Route wurde gefunden bzw. bestätigt. */
    record Found(Route route) implements RouteResult {
        @Override
        public String message() {
            return "Route: " + route + Units.format(" (geschätzt %.0f s)", route.estimatedSeconds());
        }
    }

    /** Start und Ziel fallen zusammen; es ist keine Fahrt nötig. */
    record AlreadyAtDestination(String intersectionId) implements RouteResult {
        @Override
        public String message() {
            return "Ziel bereits erreicht (Knoten " + intersectionId + ").";
        }
    }

    /** Der Startpunkt ist ungültig (fehlt im Netz oder hat keine zulässige Ausfahrt). */
    record InvalidStart(String message) implements RouteResult {
    }

    /** Das Ziel ist vom Start aus mit diesem Verkehrsmittel nicht erreichbar. */
    record Unreachable(String message) implements RouteResult {
    }

    /** Eine vorgegebene Teststrecke ist nicht zusammenhängend oder für den Typ verboten. */
    record InvalidRoute(String message) implements RouteResult {
    }
}
