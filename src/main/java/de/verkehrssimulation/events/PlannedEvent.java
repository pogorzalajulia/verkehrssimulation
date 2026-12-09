package de.verkehrssimulation.events;

import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.common.Units;

/**
 * Im Szenario vorgegebenes Ereignis mit Startzeitpunkt in Sekunden seit Laufbeginn (Abschnitt 6.5.1).
 * Ein vorgegebener Unfall benennt seine Schwere selbst.
 */
public sealed interface PlannedEvent {

    long atSecond();

    String describe();

    /** Baustelle: eine benannte Spur schließt im Intervall, Nachbarspuren erhalten eine Auflage (z. B. 20 km/h). */
    record Construction(long atSecond, String laneId, double fromM, double toM, long durationS, double neighborLimitKmh)
            implements PlannedEvent {
        public Construction {
            check(atSecond);
            Require.id(laneId, "Spur");
            if (durationS <= 0) {
                throw new IllegalArgumentException("Eine Baustelle braucht eine Dauer.");
            }
        }

        @Override
        public String describe() {
            return Units.format("Baustelle %s %.0f–%.0f m ab %d s für %d s, Nachbarspur %.0f km/h", laneId, fromM, toM,
                    atSecond, durationS, neighborLimitKmh);
        }
    }

    /** Sperrung einer Fahrtrichtung (alle Spuren); {@code durationS == 0}: bis zur manuellen Freigabe. */
    record Closure(long atSecond, String roadId, long durationS) implements PlannedEvent {
        public Closure {
            check(atSecond);
            Require.id(roadId, "Straße");
            if (durationS < 0) {
                throw new IllegalArgumentException("Dauer darf nicht negativ sein.");
            }
        }

        @Override
        public String describe() {
            return "Sperrung " + roadId + " ab " + atSecond + " s" + (durationS == 0 ? " bis zur Freigabe" : " für " + durationS + " s");
        }
    }

    /** Ampelausfall einer Anlage für eine feste Dauer, danach geordneter Wiederanlauf. */
    record SignalFailure(long atSecond, String intersectionId, long durationS) implements PlannedEvent {
        public SignalFailure {
            check(atSecond);
            Require.id(intersectionId, "Knoten");
            if (durationS <= 0) {
                throw new IllegalArgumentException("Ein Ampelausfall braucht eine Dauer.");
            }
        }

        @Override
        public String describe() {
            return "Ampelausfall " + intersectionId + " ab " + atSecond + " s für " + durationS + " s";
        }
    }

    /** Ungewöhnlich hohe Nachfrage: zusätzliche Fahrten zu einem Ort, gleichmäßig über das Fenster verteilt. */
    record HighDemand(long atSecond, String placeId, int extraTrips, long windowS, long stayS) implements PlannedEvent {
        public HighDemand {
            check(atSecond);
            Require.id(placeId, "Ort");
            Require.inRange(extraTrips, 1, 50, "zusätzliche Fahrten");
            if (windowS <= 0 || stayS < 0) {
                throw new IllegalArgumentException("Fenster und Aufenthalt müssen positiv sein.");
            }
        }

        @Override
        public String describe() {
            return "Hohe Nachfrage zu " + placeId + ": " + extraTrips + " Fahrten in " + windowS + " s ab " + atSecond + " s";
        }
    }

    /** Panne eines bestimmten Fahrzeugs; ist es zum Zeitpunkt nicht unterwegs, gilt die nächste Gelegenheit. */
    record Breakdown(long atSecond, int vehicleId) implements PlannedEvent {
        public Breakdown {
            check(atSecond);
            if (vehicleId <= 0) {
                throw new IllegalArgumentException("Fahrzeug-ID fehlt.");
            }
        }

        @Override
        public String describe() {
            return "Panne V" + vehicleId + " ab " + atSecond + " s";
        }
    }

    /** Vorgegebener Unfall eines bestimmten Fahrzeugs mit benannter Schwere. */
    record Accident(long atSecond, int vehicleId, Severity severity) implements PlannedEvent {
        public Accident {
            check(atSecond);
            Require.notNull(severity, "Schwere");
            if (vehicleId <= 0) {
                throw new IllegalArgumentException("Fahrzeug-ID fehlt.");
            }
        }

        @Override
        public String describe() {
            return "Unfall V" + vehicleId + " (" + severity.label() + ") ab " + atSecond + " s";
        }
    }

    /**
     * Unfall auf einer bestimmten Straßenrichtung (S11, Einsatzszenario): betroffen ist das erste
     * fahrende Fahrzeug, dessen Front die Marke {@code atM} erreicht hat (kleinster Abstand dahinter,
     * dann kleinere ID); Einsatzfahrzeuge und Straßenbahnen sind ausgenommen.
     */
    record AccidentOnRoad(long atSecond, String roadId, double atM, Severity severity) implements PlannedEvent {
        public AccidentOnRoad {
            check(atSecond);
            Require.id(roadId, "Straße");
            Require.notNull(severity, "Schwere");
            if (atM < 0) {
                throw new IllegalArgumentException("Marke darf nicht negativ sein.");
            }
        }

        @Override
        public String describe() {
            return "Unfall auf " + roadId + " ab " + Math.round(atM) + " m (" + severity.label() + ") ab " + atSecond + " s";
        }
    }

    private static void check(long atSecond) {
        if (atSecond < 0) {
            throw new IllegalArgumentException("Ereigniszeitpunkt darf nicht negativ sein.");
        }
    }
}
