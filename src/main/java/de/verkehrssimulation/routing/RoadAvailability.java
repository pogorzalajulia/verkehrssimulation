package de.verkehrssimulation.routing;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;

/**
 * Befahrbarkeit von Straßen und Fahrbeziehungen für die Kandidatensuche (Abschnitt 5.4 Nr. 2 und 4):
 * Gesperrte Straßen und gesperrte Übergänge werden aus der Suche ausgeschlossen, nicht nur verteuert.
 * Die Sperrlage liefert ab S10 der Ereignisverwalter; Dijkstra kennt nur diese Schnittstelle.
 */
public interface RoadAvailability {

    /** Die Straße ist für die Zugangsklasse durchgehend befahrbar (mindestens eine offene Spur an jeder Stelle). */
    boolean roadUsable(Road road, AccessClass access);

    /** Die Fahrbeziehung ist nutzbar: Ausgangsspur vor der Linie und Zielspur hinter dem Knoten offen. */
    boolean movementUsable(Movement movement, AccessClass access);

    /** Kurzbeschreibung des Sperrstands für Protokoll und Routentest. */
    default String describe() {
        return "ohne Sperren";
    }

    /** Keine Sperren. */
    RoadAvailability ALL_OPEN = new RoadAvailability() {
        @Override
        public boolean roadUsable(Road road, AccessClass access) {
            return true;
        }

        @Override
        public boolean movementUsable(Movement movement, AccessClass access) {
            return true;
        }
    };
}
