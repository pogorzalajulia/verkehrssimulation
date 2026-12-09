package de.verkehrssimulation.events;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Regeln der Disposition (Abschnitt 6.7 Nr. 1–2 und 6.7.1):
 * <ul>
 *   <li>Wartende Einsätze: höhere Schwere zuerst, bei gleicher Schwere der frühere Eingang
 *       (Alarmierung), bei exakt gleichem Zeitpunkt die kleinere Ereignisnummer.</li>
 *   <li>Fahrzeugwahl: unter den freien, passenden und erreichbaren Fahrzeugen die kürzeste geschätzte
 *       legale Anfahrtszeit, bei Gleichstand die kleinere Fahrzeug-ID.</li>
 *   <li>Disposition sofort bei neuem Einsatz, nach Freigabe eines Fahrzeugs oder einer Strecke und
 *       zusätzlich alle {@value #RECHECK_INTERVAL_S} s.</li>
 * </ul>
 */
public final class DispatchPolicy {

    public static final long RECHECK_INTERVAL_S = 15;

    /** Ein möglicher Kandidat mit geschätzter Anfahrtszeit in s. */
    public record Candidate(int vehicleId, double etaS) {
    }

    /** Reihenfolge wartender Einsätze. */
    public static final Comparator<Mission> QUEUE_ORDER = Comparator
            .comparingInt(Mission::severityRank).reversed()
            .thenComparingLong(Mission::alarmTick)
            .thenComparingInt(m -> m.event().number());

    private DispatchPolicy() {
    }

    /** Rang der Schwere: schwer 3, mittel 2, leicht 1, Panne 0. */
    public static int severityRank(EventType type, Severity severity) {
        if (type == EventType.BREAKDOWN || severity == null) {
            return 0;
        }
        return switch (severity) {
            case LIGHT -> 1;
            case MEDIUM -> 2;
            case SEVERE -> 3;
        };
    }

    /** Kürzeste geschätzte Anfahrt, bei Gleichstand kleinere ID. */
    public static Optional<Candidate> choose(List<Candidate> candidates) {
        return candidates.stream().min(Comparator.comparingDouble(Candidate::etaS).thenComparingInt(Candidate::vehicleId));
    }
}
