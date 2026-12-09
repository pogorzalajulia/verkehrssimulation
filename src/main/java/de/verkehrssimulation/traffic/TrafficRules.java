package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.Movement;

import java.util.Optional;

/**
 * Entscheidet über die Einfahrt in eine Fahrbeziehung. Die Route allein ist keine Freigabe zum
 * Abbiegen: Erst diese Regeln prüfen Signal, Stoppschild, Konfliktfläche, Vorfahrt und freien
 * Platz auf der Anschlussstrecke.
 */
public interface TrafficRules {

    /**
     * Anfrage eines Fahrzeugs vor der Haltelinie.
     *
     * @param standstillAtLineS ununterbrochener Stillstand der Front vor der Linie (Stoppschild)
     * @param ignoreYield       {@code true} nur zur deterministischen Auflösung eines vollständigen Wartezyklus
     */
    record EntryRequest(int vehicleId, Movement movement, double vehicleLengthM, double standstillGapM,
                        double distanceToStopLineM, double speedMps, double standstillAtLineS, boolean ignoreYield,
                        boolean ignoreRed) {

        public EntryRequest(int vehicleId, Movement movement, double vehicleLengthM, double standstillGapM,
                            double distanceToStopLineM, double speedMps) {
            this(vehicleId, movement, vehicleLengthM, standstillGapM, distanceToStopLineM, speedMps, 0.0, false, false);
        }

        public EntryRequest(int vehicleId, Movement movement, double vehicleLengthM, double standstillGapM,
                            double distanceToStopLineM, double speedMps, double standstillAtLineS, boolean ignoreYield) {
            this(vehicleId, movement, vehicleLengthM, standstillGapM, distanceToStopLineM, speedMps, standstillAtLineS,
                    ignoreYield, false);
        }
    }

    /** Ergebnis mit Klartext für Detailansicht und Protokoll. */
    record EntryDecision(boolean granted, Kind kind, String detail, int blockingVehicleId) {

        /** Grund einer Ablehnung bzw. GRANTED. */
        public enum Kind { GRANTED, CONFLICT, EXIT_BLOCKED, RED, YIELD, STOP_REQUIRED }

        public static EntryDecision grant() {
            return new EntryDecision(true, Kind.GRANTED, "frei", -1);
        }

        public static EntryDecision deny(Kind kind, String detail) {
            return new EntryDecision(false, kind, detail, -1);
        }

        public static EntryDecision yieldTo(int vehicleId, String detail) {
            return new EntryDecision(false, Kind.YIELD, detail, vehicleId);
        }
    }

    /** Das vorderste Fahrzeug einer Zufahrtsspur aus Sicht der Vorfahrtsprüfung. */
    record Approacher(int vehicleId, double distanceToStopLineM, double speedMps, String intendedMovementId,
                      EntryDecision.Kind lastDecision) {
    }

    /**
     * Sicht der Regeln auf den Belegungszustand. Die Simulation liefert diese Werte aus dem
     * gemeinsamen Vorzustand des Subschritts.
     */
    interface SpaceProbe {
        /** Freie Länge vom Spuranfang bis zum Heck des letzten Fahrzeugs (Spurlänge, wenn leer). */
        double freeSpaceAtStartM(String laneId);

        /** Platzbedarf von Fahrzeugen mit Freigabe in diese Spur, deren Front sie noch nicht erreicht hat. */
        double pendingDemandM(String laneId);

        /** Vorderstes Fahrzeug, dessen Front auf dieser Spur steht. */
        default Optional<Approacher> firstApproacher(String laneId) {
            return Optional.empty();
        }
    }

    EntryDecision evaluate(EntryRequest request, IntersectionReservations reservations, SpaceProbe space);

    String name();
}
