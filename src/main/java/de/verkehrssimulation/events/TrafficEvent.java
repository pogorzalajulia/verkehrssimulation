package de.verkehrssimulation.events;

import de.verkehrssimulation.common.Units;

import java.util.ArrayList;
import java.util.List;

/**
 * Ein Ereignis mit stabiler ID, Typ, Ort, Zeitpunkt, Ursache, Schwere, betroffenen Spuren oder
 * Fahrzeugen, Zustand und definierter Ende-Bedingung (Abschnitt 6.5). Die Wirkungen (Sperren und
 * Geschwindigkeitsauflagen) hält das Ereignis selbst; der {@link EventManager} führt sie zusätzlich je
 * Spur, damit das Ende eines Ereignisses genau dessen Wirkungen entfernt.
 */
public final class TrafficEvent {

    private final int number;
    private final EventType type;
    private final EventCause cause;
    private final Severity severity;
    private final String location;
    private final String roadId;
    private final String intersectionId;
    private final String placeId;
    private final long startTick;
    private final long plannedEndTick;
    private final EndCondition endCondition;
    private final String description;
    private final List<Integer> vehicleIds;
    private final TaskPlan tasks;
    private final List<LaneRestriction> restrictions = new ArrayList<>();
    private EventState state = EventState.ACTIVE;
    private long endTick = -1;
    private String status = "";
    private String endNote = "";

    TrafficEvent(int number, EventManager.Spec spec, long startTick) {
        this.number = number;
        this.type = spec.type();
        this.cause = spec.cause();
        this.severity = spec.severity();
        this.location = spec.location();
        this.roadId = spec.roadId();
        this.intersectionId = spec.intersectionId();
        this.placeId = spec.placeId();
        this.startTick = startTick;
        this.plannedEndTick = spec.plannedEndTick();
        this.endCondition = spec.endCondition();
        this.description = spec.description();
        this.vehicleIds = List.copyOf(spec.vehicleIds());
        this.tasks = (type == EventType.ACCIDENT || type == EventType.BREAKDOWN) ? TaskPlan.forEvent(type, severity) : null;
    }

    void addRestriction(LaneRestriction r) {
        restrictions.add(r);
    }

    void markEnded(long tick, String note) {
        state = EventState.ENDED;
        endTick = tick;
        endNote = note == null ? "" : note;
    }

    public void setStatus(String text) {
        status = text == null ? "" : text;
    }

    public String id() {
        return "E" + number;
    }

    public int number() {
        return number;
    }

    public EventType type() {
        return type;
    }

    public EventCause cause() {
        return cause;
    }

    /** Schwere bei Unfällen, sonst {@code null}. */
    public Severity severity() {
        return severity;
    }

    public String location() {
        return location;
    }

    public String roadId() {
        return roadId;
    }

    public String intersectionId() {
        return intersectionId;
    }

    public String placeId() {
        return placeId;
    }

    public long startTick() {
        return startTick;
    }

    /** Geplantes Ende in Simulationssekunden oder −1 ohne Endtermin. */
    public long plannedEndTick() {
        return plannedEndTick;
    }

    public EndCondition endCondition() {
        return endCondition;
    }

    public String description() {
        return description;
    }

    public List<Integer> vehicleIds() {
        return vehicleIds;
    }

    /** Aufgabenplan bei Unfall und Panne, sonst {@code null}. */
    public TaskPlan tasks() {
        return tasks;
    }

    public List<LaneRestriction> restrictions() {
        return List.copyOf(restrictions);
    }

    public EventState state() {
        return state;
    }

    public boolean isActive() {
        return state == EventState.ACTIVE;
    }

    public long endTick() {
        return endTick;
    }

    public String status() {
        return status;
    }

    public String endNote() {
        return endNote;
    }

    /** Kurztitel, z. B. „E3 Unfall (Kollision, mittel)“. */
    public String title() {
        StringBuilder sb = new StringBuilder(id()).append(' ').append(type.label()).append(" (").append(cause.label());
        if (severity != null) {
            sb.append(", ").append(severity.label());
        }
        return sb.append(')').toString();
    }

    /** Wirkungen in Klartext, z. B. „A1-A2-0 gesperrt 120–140 m; A1-A2-1 max. 20 km/h“. */
    public String effects() {
        if (restrictions.isEmpty()) {
            return switch (type) {
                case SIGNAL_FAILURE -> "Anlage " + intersectionId + " außer Betrieb";
                case HIGH_DEMAND -> "zusätzliche Fahrten zu " + location;
                case WEATHER -> description;
                default -> isActive() ? "Wirkung folgt (Fahrzeug kommt zum Stehen)" : "keine Sperrfläche";
            };
        }
        List<String> parts = new ArrayList<>();
        for (LaneRestriction r : restrictions) {
            String range = Units.format("%.0f–%.0f m", r.fromM(), r.toM());
            parts.add(r.blocked() ? r.laneId() + " gesperrt " + range
                    : Units.format("%s max. %.0f km/h %s", r.laneId(), Units.mpsToKmh(r.speedLimitMps()), range));
        }
        return String.join("; ", parts);
    }

    @Override
    public String toString() {
        return title() + " an " + location + " ab t = " + startTick + " s, " + state.label();
    }
}
