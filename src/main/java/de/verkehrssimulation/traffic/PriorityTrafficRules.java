package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.TurnType;

import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;

/**
 * Vollständige Einfahrtsregeln (S07, Abschnitt 6.1/6.1.1). Prüfreihenfolge:
 * <ol>
 *   <li><b>Signal</b> (Ampelknoten in Betrieb): nur bei Grün; Gelb und Rot/Alles-Rot erlauben keine neue Einfahrt.</li>
 *   <li><b>Stoppschild</b> (Nebenzufahrt): mindestens 1 s tatsächlicher Stillstand vor der Linie.</li>
 *   <li><b>Konfliktfläche</b>: keine räumlich konfligierende Fahrbeziehung freigegeben oder belegt.</li>
 *   <li><b>Vorfahrt</b>: bevorrechtigtes Fahrzeug auf einer konfligierenden Fahrbeziehung, das in
 *       höchstens {@value #YIELD_HORIZON_S} s die Linie erreicht oder dort wartet und fahren kann.</li>
 *   <li><b>Anschlussraum</b>: Platz für Fahrzeuglänge plus Standabstand auf der Ausfahrt.</li>
 * </ol>
 * Vorrangregeln je Knotenart: Ampel – Linksabbieger warten auf Gegenverkehr (geradeaus/rechts) derselben
 * Grünphase; Vorfahrts-/Stoppschilder – Vorfahrtsachse vor Nebenzufahrt, untereinander rechts vor links,
 * Linksabbieger vor Gegenverkehr; unbeschildert – rechts vor links; Kreisverkehr – Ring vor Einfahrt.
 * Diese vereinfachten Regeln sind Modellannahmen für die Beispielkarten.
 */
public final class PriorityTrafficRules implements TrafficRules {

    /** Zeithorizont, in dem ein bevorrechtigtes Fahrzeug berücksichtigt wird (s). */
    public static final double YIELD_HORIZON_S = 6.0;
    /** Abstand zur Linie, ab dem ein stehendes Fahrzeug als „wartet an der Linie“ gilt (m). */
    public static final double AT_LINE_M = 3.0;
    /** Mindeststillstand am Stoppschild (s). */
    public static final double STOP_STANDSTILL_S = 1.0;
    /**
     * Wartepflichtige erhalten eine Freigabe erst kurz vor der Linie (höchstens so viele Sekunden
     * entfernt oder an der Linie); sonst würde eine frühe Freigabe die Vorfahrt aushebeln.
     */
    public static final double DECISION_HORIZON_S = 3.0;

    private final RoadNetwork network;
    private final Map<String, IntersectionLayout> layouts;
    private final Map<String, SignalController> signals;

    public PriorityTrafficRules(RoadNetwork network, Map<String, SignalController> signals) {
        this.network = network;
        this.layouts = IntersectionLayout.buildAll(network);
        this.signals = signals;
    }

    public IntersectionLayout layout(String intersectionId) {
        return layouts.get(intersectionId);
    }

    /** Signalbild einer Fahrbeziehung; {@link SignalColor#OFF} ohne (aktive) Anlage. */
    public SignalColor signalOf(Movement m) {
        SignalController c = signals.get(m.intersectionId());
        return c == null ? SignalColor.OFF : c.colorOf(m.id());
    }

    @Override
    public EntryDecision evaluate(EntryRequest request, IntersectionReservations reservations, SpaceProbe space) {
        Movement m = request.movement();
        IntersectionLayout layout = layouts.get(m.intersectionId());
        String node = m.intersectionId();
        SignalColor color = signalOf(m);
        SignalController plant = signals.get(node);
        if (plant != null && plant.holdsEntries()) {
            return EntryDecision.deny(EntryDecision.Kind.RED, "Ampel " + node
                    + " ausgefallen – wartet, bis die Kreuzung geräumt ist");
        }
        // Fehlverhalten „missachtet Rot“ (S16) überspringt nur diese Prüfung; Ausfall, Konfliktflächen, Vorfahrt und Platz
        // hinter dem Knoten gelten weiter, die Signalzustandsmaschine bleibt unberührt.
        if (color != SignalColor.OFF && color != SignalColor.GREEN && !request.ignoreRed()) {
            SignalController c = signals.get(node);
            String phase = c.phaseLabelOf(m.id());
            return EntryDecision.deny(EntryDecision.Kind.RED, "wartet vor Ampel " + node + ", "
                    + (phase == null ? "Zufahrt" : phase) + " " + color.label() + " (" + c.status().describe() + ")");
        }
        boolean signalActive = color != SignalColor.OFF;
        String approach = m.fromLane().road().id();
        if (!signalActive && layout.control() == IntersectionControl.STOP_SIGNS && !layout.isPriorityApproach(approach)
                && request.standstillAtLineS() + 1e-9 < STOP_STANDSTILL_S) { // Toleranz: 10 × 0,1 s
            return EntryDecision.deny(EntryDecision.Kind.STOP_REQUIRED, "Stoppschild an " + node
                    + Units.format(": hält (%.1f von %.0f s Stillstand)", request.standstillAtLineS(), STOP_STANDSTILL_S));
        }
        for (String conflictId : network.conflictsOf(m.id())) {
            SortedSet<Integer> holders = reservations.holders(conflictId);
            if (!holders.isEmpty()) {
                Movement other = network.movement(conflictId);
                return EntryDecision.deny(EntryDecision.Kind.CONFLICT, "Kreuzung " + node + ": V" + holders.first()
                        + " fährt " + other.turnType().label() + " von " + other.fromLane().road().id());
            }
        }
        if (!request.ignoreYield()) {
            boolean yieldDuty = false;
            for (String conflictId : network.conflictsOf(m.id())) {
                yieldDuty |= mustYield(layout, m, network.movement(conflictId), signalActive);
            }
            double decisionDistance = Math.max(AT_LINE_M, request.speedMps() * DECISION_HORIZON_S);
            if (yieldDuty && request.distanceToStopLineM() > decisionDistance) {
                return EntryDecision.deny(EntryDecision.Kind.YIELD, "nähert sich wartepflichtig " + node);
            }
            for (String conflictId : network.conflictsOf(m.id())) {
                Movement other = network.movement(conflictId);
                if (!mustYield(layout, m, other, signalActive)) {
                    continue;
                }
                Optional<Approacher> a = space.firstApproacher(other.fromLane().id());
                if (a.isPresent() && relevant(a.get(), other, request.vehicleId())
                        && (!signalActive || signalOf(other) == SignalColor.GREEN)) {
                    return EntryDecision.yieldTo(a.get().vehicleId(), "Vorfahrt achten an " + node + ": V" + a.get().vehicleId()
                            + " von " + other.fromLane().road().id() + " hat Vorrang (" + reason(layout, m, other, signalActive) + ")");
                }
            }
        }
        String target = m.toLane().id();
        double needed = request.vehicleLengthM() + request.standstillGapM();
        double available = space.freeSpaceAtStartM(target) - space.pendingDemandM(target);
        if (available < needed) {
            return EntryDecision.deny(EntryDecision.Kind.EXIT_BLOCKED,
                    Units.format("Ausfahrt %s belegt (frei %.1f m, benötigt %.1f m)", m.toLane().road().id(),
                            Math.max(0.0, available), needed));
        }
        return EntryDecision.grant();
    }

    private static boolean relevant(Approacher a, Movement other, int self) {
        if (a.vehicleId() == self || !other.id().equals(a.intendedMovementId())) {
            return false;
        }
        EntryDecision.Kind last = a.lastDecision();
        if (last == EntryDecision.Kind.RED || last == EntryDecision.Kind.EXIT_BLOCKED || last == EntryDecision.Kind.STOP_REQUIRED) {
            return false; // kann selbst nicht fahren und hat daher keinen wirksamen Vorrang
        }
        if (a.distanceToStopLineM() <= AT_LINE_M) {
            return true;
        }
        return a.speedMps() > 0.1 && a.distanceToStopLineM() / a.speedMps() <= YIELD_HORIZON_S;
    }

    /** Ob {@code own} gegenüber {@code other} wartepflichtig ist. */
    boolean mustYield(IntersectionLayout layout, Movement own, Movement other, boolean signalActive) {
        boolean leftAgainstOncoming = own.turnType() == TurnType.LEFT && layout.opposite(own, other)
                && (other.turnType() == TurnType.STRAIGHT || other.turnType() == TurnType.RIGHT);
        if (signalActive) {
            SignalColor otherColor = signalOf(other);
            return leftAgainstOncoming && (otherColor == SignalColor.GREEN || otherColor == SignalColor.YELLOW);
        }
        String ownRoad = own.fromLane().road().id();
        String otherRoad = other.fromLane().road().id();
        return switch (layout.control()) {
            case PRIORITY_SIGNS, STOP_SIGNS, TRAFFIC_LIGHT -> {
                boolean ownPrio = layout.isPriorityApproach(ownRoad);
                boolean otherPrio = layout.isPriorityApproach(otherRoad);
                if (ownPrio != otherPrio) {
                    yield otherPrio;
                }
                if (ownPrio) {
                    yield leftAgainstOncoming;
                }
                yield layout.fromRight(own, other) || leftAgainstOncoming;
            }
            case RIGHT_BEFORE_LEFT -> layout.fromRight(own, other) || leftAgainstOncoming;
            case ROUNDABOUT -> !layout.isRingRoad(ownRoad) && layout.isRingRoad(otherRoad);
            case NONE -> false;
        };
    }

    private String reason(IntersectionLayout layout, Movement own, Movement other, boolean signalActive) {
        if (signalActive) {
            return "Linksabbieger wartet auf Gegenverkehr";
        }
        return switch (layout.control()) {
            case PRIORITY_SIGNS, STOP_SIGNS, TRAFFIC_LIGHT -> layout.isPriorityApproach(other.fromLane().road().id())
                    && !layout.isPriorityApproach(own.fromLane().road().id()) ? "Vorfahrtstraße"
                    : (own.turnType() == TurnType.LEFT && layout.opposite(own, other) ? "Gegenverkehr" : "rechts vor links");
            case RIGHT_BEFORE_LEFT -> layout.fromRight(own, other) ? "rechts vor links" : "Gegenverkehr";
            case ROUNDABOUT -> "Kreisverkehr hat Vorfahrt";
            case NONE -> "";
        };
    }

    @Override
    public String name() {
        return "Vorfahrt, Stoppschild, Kreisverkehr, Ampel + Konfliktfläche + Anschlussraum";
    }
}
