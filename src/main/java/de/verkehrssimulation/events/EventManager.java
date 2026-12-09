package de.verkehrssimulation.events;

import de.verkehrssimulation.common.Require;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.routing.RoadAvailability;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Verwaltet geplante, manuell und zufällig ausgelöste sowie durch Kollision entstandene Ereignisse
 * (Abschnitt 6.5). Für jede betroffene Spur werden die auslösenden Ereignisse mit ihren Wirkungen
 * geführt. Die Kombination ist reihenfolgeunabhängig:
 * <ul>
 *   <li>Eine Stelle ist gesperrt, solange <b>irgendein</b> aktives Ereignis sie sperrt (Vereinigung).</li>
 *   <li>Bei mehreren Geschwindigkeitsauflagen gilt das <b>kleinste</b> verbleibende Limit (Minimum).</li>
 *   <li>Eine Vollsperrung hat für die Kandidatenauswahl Vorrang: Ist an einer Stelle jede zugelassene
 *       Spur gesperrt, fällt die Straße aus der Suche; sonst bleibt eine offene Spur nutzbar.</li>
 *   <li>Das Ende eines Ereignisses entfernt genau dessen Wirkungen. Endet eine Baustelle, bleibt eine
 *       zugleich von einem Unfall gesperrte Spur gesperrt.</li>
 * </ul>
 * Vereinigung und Minimum sind kommutativ; Grundlisten werden zusätzlich fachlich sortiert, damit auch
 * Anzeige und Protokoll nicht von der Einfügereihenfolge abhängen.
 */
public final class EventManager implements RoadAvailability {

    /** Weg vor der Haltelinie, auf dem die Ausgangsspur einer Fahrbeziehung offen sein muss (m). */
    public static final double LANE_END_ROOM_M = 30.0;
    /** Weg hinter dem Knoten, auf dem die Zielspur einer Fahrbeziehung offen sein muss (m). */
    public static final double LANE_START_ROOM_M = 30.0;

    /** Angaben zum Anlegen eines Ereignisses. */
    public record Spec(EventType type, EventCause cause, Severity severity, String location, String roadId,
                       String intersectionId, String placeId, long plannedEndTick, EndCondition endCondition,
                       String description, List<Integer> vehicleIds) {
        public Spec {
            Require.notNull(type, "Ereignistyp");
            Require.notNull(cause, "Ursache");
            Require.notNull(endCondition, "Ende-Bedingung");
            if (type == EventType.ACCIDENT && severity == null) {
                throw new IllegalArgumentException("Ein Unfall braucht eine Schwere.");
            }
            location = location == null ? "" : location;
            description = description == null ? "" : description;
            vehicleIds = vehicleIds == null ? List.of() : List.copyOf(vehicleIds);
        }
    }

    private static final Comparator<LaneRestriction> CANONICAL = Comparator
            .comparingDouble(LaneRestriction::fromM)
            .thenComparingDouble(LaneRestriction::toM)
            .thenComparing(LaneRestriction::blocked, Comparator.reverseOrder())
            .thenComparingDouble(r -> r.blocked() ? 0.0 : r.speedLimitMps())
            .thenComparing(LaneRestriction::eventId);

    private final TreeMap<Integer, TrafficEvent> events = new TreeMap<>();
    private final Map<String, List<LaneRestriction>> byLane = new HashMap<>();
    private int nextNumber = 1;
    private long revision;

    /** Legt ein aktives Ereignis mit der nächsten stabilen ID an. */
    public TrafficEvent open(Spec spec, long tick) {
        TrafficEvent e = new TrafficEvent(nextNumber++, spec, tick);
        events.put(e.number(), e);
        return e;
    }

    /** Fügt eine Wirkung eines aktiven Ereignisses hinzu. */
    public void restrict(TrafficEvent event, LaneRestriction restriction) {
        if (!event.isActive()) {
            throw new IllegalStateException(event.id() + " ist bereits beendet.");
        }
        if (!restriction.eventId().equals(event.id())) {
            throw new IllegalArgumentException("Wirkung gehört zu " + restriction.eventId() + ", nicht zu " + event.id());
        }
        event.addRestriction(restriction);
        List<LaneRestriction> list = byLane.computeIfAbsent(restriction.laneId(), k -> new ArrayList<>());
        list.add(restriction);
        list.sort(CANONICAL);
        revision++;
    }

    /** Beendet ein aktives Ereignis und entfernt genau dessen Wirkungen. */
    public void end(TrafficEvent event, long tick, String note) {
        if (!event.isActive()) {
            throw new IllegalStateException(event.id() + " ist bereits beendet.");
        }
        for (LaneRestriction r : event.restrictions()) {
            List<LaneRestriction> list = byLane.get(r.laneId());
            if (list != null) {
                list.removeIf(x -> x.eventId().equals(event.id()));
                if (list.isEmpty()) {
                    byLane.remove(r.laneId());
                }
            }
        }
        event.markEnded(tick, note);
        revision++;
    }

    public TrafficEvent event(String id) {
        if (id == null || !id.startsWith("E")) {
            throw new IllegalArgumentException("Unbekanntes Ereignis '" + id + "'.");
        }
        try {
            TrafficEvent e = events.get(Integer.parseInt(id.substring(1)));
            if (e != null) {
                return e;
            }
        } catch (NumberFormatException ignored) {
            // unten gemeldet
        }
        throw new IllegalArgumentException("Unbekanntes Ereignis '" + id + "'.");
    }

    public List<TrafficEvent> all() {
        return List.copyOf(events.values());
    }

    public List<TrafficEvent> active() {
        List<TrafficEvent> list = new ArrayList<>();
        for (TrafficEvent e : events.values()) {
            if (e.isActive()) {
                list.add(e);
            }
        }
        return list;
    }

    /** Zähler, der sich bei jeder Änderung der Sperr- und Auflagenlage erhöht (relevante Netzänderung). */
    public long revision() {
        return revision;
    }

    // ----- Abfragen je Spur ----------------------------------------------------------------

    /** Wirkungen auf der Spur in fachlicher Reihenfolge (Lage, Sperre vor Auflage, Limit, ID). */
    public List<LaneRestriction> restrictionsOn(String laneId) {
        return List.copyOf(byLane.getOrDefault(laneId, List.of()));
    }

    public boolean hasRestrictions(String laneId) {
        return byLane.containsKey(laneId);
    }

    /** Die Spur ist an der Stelle gesperrt (irgendein aktives Ereignis). */
    public boolean blockedAt(String laneId, double positionM) {
        for (LaneRestriction r : byLane.getOrDefault(laneId, List.of())) {
            if (r.blocked() && r.fromM() <= positionM + 1e-9 && positionM <= r.toM() + 1e-9) {
                return true;
            }
        }
        return false;
    }

    /** Irgendeine Sperre der Spur überschneidet [fromM, toM]. */
    public boolean blockedWithin(String laneId, double fromM, double toM) {
        for (LaneRestriction r : byLane.getOrDefault(laneId, List.of())) {
            if (r.blocked() && r.fromM() <= toM + 1e-9 && r.toM() >= fromM - 1e-9) {
                return true;
            }
        }
        return false;
    }

    /** Kleinstes an der Stelle wirksames Limit in m/s oder {@link Double#NaN} ohne Auflage. */
    public double speedLimitAt(String laneId, double positionM) {
        double min = Double.NaN;
        for (LaneRestriction r : byLane.getOrDefault(laneId, List.of())) {
            if (!r.blocked() && r.fromM() <= positionM + 1e-9 && positionM <= r.toM() + 1e-9
                    && (Double.isNaN(min) || r.speedLimitMps() < min)) {
                min = r.speedLimitMps();
            }
        }
        return min;
    }

    /** IDs der Ereignisse, die an der Stelle sperren, aufsteigend. */
    public List<String> blockingEventsAt(String laneId, double positionM) {
        TreeSet<Integer> numbers = new TreeSet<>();
        for (LaneRestriction r : byLane.getOrDefault(laneId, List.of())) {
            if (r.blocked() && r.fromM() <= positionM + 1e-9 && positionM <= r.toM() + 1e-9) {
                numbers.add(Integer.parseInt(r.eventId().substring(1)));
            }
        }
        List<String> ids = new ArrayList<>();
        numbers.forEach(n -> ids.add("E" + n));
        return ids;
    }

    /** IDs aller Ereignisse mit Wirkung auf der Spur, aufsteigend. */
    public List<String> reasonsOn(String laneId) {
        TreeSet<Integer> numbers = new TreeSet<>();
        for (LaneRestriction r : byLane.getOrDefault(laneId, List.of())) {
            numbers.add(Integer.parseInt(r.eventId().substring(1)));
        }
        List<String> ids = new ArrayList<>();
        numbers.forEach(n -> ids.add("E" + n));
        return ids;
    }

    // ----- Befahrbarkeit für die Kandidatensuche --------------------------------------------

    /**
     * Gibt es eine Stelle, an der jede für die Zugangsklasse zugelassene Spur gesperrt ist? Es genügt,
     * die Anfangspunkte der Sperrintervalle zu prüfen: Liegt eine Stelle x in allen Spuren in einem
     * Sperrintervall, dann auch der größte dieser Intervallanfänge.
     */
    @Override
    public boolean roadUsable(Road road, AccessClass access) {
        List<Lane> allowed = new ArrayList<>();
        List<Double> starts = new ArrayList<>();
        for (Lane lane : road.lanes()) {
            if (!lane.allows(access)) {
                continue;
            }
            allowed.add(lane);
            for (LaneRestriction r : byLane.getOrDefault(lane.id(), List.of())) {
                if (r.blocked()) {
                    starts.add(r.fromM() / lane.lengthM());
                }
            }
        }
        if (allowed.isEmpty()) {
            return false;
        }
        for (double share : starts) {
            boolean all = true;
            for (Lane lane : allowed) {
                if (!blockedAt(lane.id(), share * lane.lengthM())) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean movementUsable(Movement movement, AccessClass access) {
        Lane from = movement.fromLane();
        Lane to = movement.toLane();
        return !blockedWithin(from.id(), Math.max(0.0, from.lengthM() - LANE_END_ROOM_M), from.lengthM())
                && !blockedWithin(to.id(), 0.0, Math.min(to.lengthM(), LANE_START_ROOM_M));
    }

    @Override
    public String describe() {
        int blocked = 0;
        int limits = 0;
        for (List<LaneRestriction> list : byLane.values()) {
            for (LaneRestriction r : list) {
                if (r.blocked()) {
                    blocked++;
                } else {
                    limits++;
                }
            }
        }
        return blocked + " Sperrflächen, " + limits + " Geschwindigkeitsauflagen (Stand " + revision + ")";
    }
}
