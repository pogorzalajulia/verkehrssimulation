package de.verkehrssimulation.map;

import de.verkehrssimulation.common.Require;

import java.util.List;

/**
 * Feste Linie (S12, Abschnitt 6.8 und 6.8.1): Ringlinie bzw. Gleisschleife ab einem Endpunkt mit
 * geordneten Haltestellen und Takt. Jede Fahrt beginnt am Endpunkt (Ort der Art „Endhaltestelle“ bzw.
 * Depot), fährt die feste Straßenfolge und endet wieder am Endpunkt; dort steigen alle aus.
 *
 * @param mode               {@link AccessClass#BUS} oder {@link AccessClass#TRAM}
 * @param terminusPlaceId    Endpunkt; erste Straße beginnt und letzte Straße endet an dessen Zugangsknoten
 * @param roadIds            feste Straßenfolge einer Fahrt
 * @param stops              Haltestellen in Fahrtreihenfolge (ohne Endpunkt)
 * @param headwayS           Takt der Abfahrten am Endpunkt (Referenz: Bus 600 s, Straßenbahn 900 s)
 * @param firstDepartureS    erste Abfahrt in Sekunden nach Laufbeginn
 * @param terminusIntervalS  am Endpunkt eine neue wartende Person je {@code terminusIntervalS} (0 = keine)
 */
public record TransitLine(String id, String name, AccessClass mode, String terminusPlaceId, List<String> roadIds,
                          List<LineStop> stops, long headwayS, long firstDepartureS, long terminusIntervalS) {

    /**
     * Halt einer Linie.
     *
     * @param alightShare      Anteil der Fahrgäste an Bord, der hier aussteigt (abgerundet)
     * @param arrivalIntervalS eine neue wartende Person je {@code arrivalIntervalS} Sekunden (0 = keine)
     */
    public record LineStop(String stopId, double alightShare, long arrivalIntervalS) {
        public LineStop {
            Require.id(stopId, "Haltestelle");
            if (!(alightShare >= 0.0 && alightShare <= 1.0)) {
                throw new IllegalArgumentException("Aussteigeranteil an " + stopId + " muss zwischen 0 und 1 liegen.");
            }
            if (arrivalIntervalS < 0) {
                throw new IllegalArgumentException("Zulaufintervall an " + stopId + " darf nicht negativ sein.");
            }
        }
    }

    public TransitLine {
        Require.id(id, "Linien-ID");
        Require.notNull(mode, "Verkehrsmittel");
        Require.id(terminusPlaceId, "Endpunkt der Linie " + id);
        roadIds = List.copyOf(roadIds);
        stops = List.copyOf(stops);
        if (roadIds.isEmpty()) {
            throw new IllegalArgumentException("Linie " + id + " braucht mindestens eine Straße.");
        }
        if (headwayS <= 0 || firstDepartureS < 0 || terminusIntervalS < 0) {
            throw new IllegalArgumentException("Linie " + id + ": Takt positiv, Zeiten nicht negativ.");
        }
        name = name == null || name.isBlank() ? id : name;
    }

    /** „Bus“ bzw. „Straßenbahn“. */
    public String modeLabel() {
        return mode == AccessClass.TRAM ? "Straßenbahn" : "Bus";
    }
}
