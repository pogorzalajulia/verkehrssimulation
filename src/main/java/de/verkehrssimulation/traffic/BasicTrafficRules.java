package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.RoadNetwork;

import java.util.SortedSet;

/**
 * Grundregeln für M3/M4 (Platzhalter bis S07): Eine Fahrbeziehung wird nur freigegeben, wenn
 * <ol>
 *   <li>keine räumlich konfligierende Fahrbeziehung reserviert oder belegt ist und</li>
 *   <li>auf der Anschlussspur Platz für Fahrzeuglänge plus Standabstand ist („Kreuzung nicht blockieren“).</li>
 * </ol>
 * Konkurrierende Anfragen werden vom Simulationskern in der Reihenfolge ihres ersten Eingangs und
 * danach nach Fahrzeug-ID geprüft. Vorfahrt, Stoppschild und Ampeln ergänzt S07.
 */
public final class BasicTrafficRules implements TrafficRules {

    private final RoadNetwork network;

    public BasicTrafficRules(RoadNetwork network) {
        this.network = network;
    }

    @Override
    public EntryDecision evaluate(EntryRequest request, IntersectionReservations reservations, SpaceProbe space) {
        Movement movement = request.movement();
        for (String conflictId : network.conflictsOf(movement.id())) {
            SortedSet<Integer> holders = reservations.holders(conflictId);
            if (!holders.isEmpty()) {
                Movement other = network.movement(conflictId);
                return EntryDecision.deny(EntryDecision.Kind.CONFLICT,
                        "Kreuzung " + movement.intersectionId() + ": V" + holders.first() + " fährt "
                                + other.turnType().label() + " von " + other.fromLane().road().id());
            }
        }
        String target = movement.toLane().id();
        double needed = request.vehicleLengthM() + request.standstillGapM();
        double available = space.freeSpaceAtStartM(target) - space.pendingDemandM(target);
        if (available < needed) {
            return EntryDecision.deny(EntryDecision.Kind.EXIT_BLOCKED,
                    Units.format("Ausfahrt %s belegt (frei %.1f m, benötigt %.1f m)", movement.toLane().road().id(),
                            Math.max(0.0, available), needed));
        }
        return EntryDecision.grant();
    }

    @Override
    public String name() {
        return "Grundregeln (Konfliktfläche + Anschlussraum)";
    }
}
