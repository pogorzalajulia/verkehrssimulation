package de.verkehrssimulation.events;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Einsatz zu einem Ereignis mit Aufgabenplan (Abschnitt 6.7, 6.7.1). Erfasst getrennt: Alarmierung,
 * Zuteilung je Einsatzart, Ankunft je Fahrzeug am Anfahrtspunkt, Aufgaben (im {@link TaskPlan}) und
 * die gebündelte Freigabe der Stelle. Offene Einsatzarten tragen einen sichtbaren Grund, etwa
 * „kein freier Rettungswagen“ oder „Zufahrt blockiert“.
 */
public final class Mission {

    /** Zuteilung eines Fahrzeugs zu einer Einsatzart. */
    public record Assignment(ServiceRole role, int vehicleId, long assignedTick, double etaS, long arrivalTick,
                             boolean hindered) {

        public boolean arrived() {
            return arrivalTick >= 0;
        }

        Assignment arrive(long tick, boolean hinderedApproach) {
            return new Assignment(role, vehicleId, assignedTick, etaS, tick, hinderedApproach);
        }
    }

    /** Eintrag der Einsatzchronik. */
    public record Entry(long tick, String text) {
    }

    private final TrafficEvent event;
    private final long alarmTick;
    private final int severityRank;
    private final Map<ServiceRole, Assignment> assignments = new EnumMap<>(ServiceRole.class);
    private final Map<ServiceRole, String> openReasons = new EnumMap<>(ServiceRole.class);
    private final List<Entry> timeline = new ArrayList<>();
    private long releaseTick = -1;

    public Mission(TrafficEvent event, long alarmTick) {
        if (event.tasks() == null) {
            throw new IllegalArgumentException(event.id() + " hat keine Aufgaben.");
        }
        this.event = event;
        this.alarmTick = alarmTick;
        this.severityRank = DispatchPolicy.severityRank(event.type(), event.severity());
        log(alarmTick, "Alarmierung: " + event.title() + ", benötigt " + rolesText(event.tasks().requiredRoles()));
    }

    private static String rolesText(List<ServiceRole> roles) {
        List<String> names = new ArrayList<>();
        roles.forEach(r -> names.add(r.label()));
        return String.join(", ", names);
    }

    public void log(long tick, String text) {
        timeline.add(new Entry(tick, text));
    }

    /** Einsatzarten ohne Zuteilung in Aufgabenreihenfolge. */
    public List<ServiceRole> unassignedRoles() {
        List<ServiceRole> list = new ArrayList<>();
        for (ServiceRole r : event.tasks().requiredRoles()) {
            if (!assignments.containsKey(r)) {
                list.add(r);
            }
        }
        return list;
    }

    public void assign(ServiceRole role, int vehicleId, long tick, double etaS) {
        if (assignments.containsKey(role)) {
            throw new IllegalStateException(role.label() + " ist für " + event.id() + " bereits zugeteilt.");
        }
        assignments.put(role, new Assignment(role, vehicleId, tick, etaS, -1, false));
        openReasons.remove(role);
        log(tick, "Zuteilung " + role.label() + ": V" + vehicleId + String.format(java.util.Locale.GERMANY,
                " (geschätzte Anfahrt %.0f s)", etaS));
    }

    public void arrive(ServiceRole role, long tick, boolean hindered) {
        Assignment a = assignments.get(role);
        if (a == null || a.arrived()) {
            throw new IllegalStateException(role.label() + " ist nicht unterwegs zu " + event.id() + ".");
        }
        assignments.put(role, a.arrive(tick, hindered));
        log(tick, "Ankunft " + role.label() + " V" + a.vehicleId() + " am Anfahrtspunkt nach " + (tick - alarmTick)
                + " s" + (hindered ? " (Anfahrt behindert, letzte Meter zu Fuß)" : ""));
    }

    /**
     * Löst die Bindung eines noch nicht angekommenen Fahrzeugs (z. B. bei einer Kartenänderung entfernt, S13);
     * die Einsatzart ist wieder offen und wird neu zugeteilt.
     */
    public void unassign(ServiceRole role, long tick, String why) {
        Assignment a = assignments.get(role);
        if (a == null || a.arrived()) {
            throw new IllegalStateException(role.label() + " ist für " + event.id() + " nicht unterwegs.");
        }
        assignments.remove(role);
        log(tick, "Bindung " + role.label() + " V" + a.vehicleId() + " gelöst: " + why + " – wartet auf neue Zuteilung");
    }

    /** Hält den Grund fest, warum eine Einsatzart offen bleibt; protokolliert nur Änderungen. */
    public void setOpenReason(ServiceRole role, String reason, long tick) {
        String old = openReasons.put(role, reason);
        if (!reason.equals(old)) {
            log(tick, role.label() + " offen: " + reason);
        }
    }

    public void release(long tick) {
        releaseTick = tick;
        log(tick, "Freigabe der Stelle nach Abschluss aller Aufgaben");
    }

    public TrafficEvent event() {
        return event;
    }

    public String eventId() {
        return event.id();
    }

    public long alarmTick() {
        return alarmTick;
    }

    public int severityRank() {
        return severityRank;
    }

    public Map<ServiceRole, Assignment> assignments() {
        return java.util.Collections.unmodifiableMap(new java.util.EnumMap<>(assignments));
    }

    public Assignment assignment(ServiceRole role) {
        return assignments.get(role);
    }

    public Map<ServiceRole, String> openReasons() {
        return java.util.Collections.unmodifiableMap(new java.util.EnumMap<>(openReasons));
    }

    public List<Entry> timeline() {
        return List.copyOf(timeline);
    }

    public long releaseTick() {
        return releaseTick;
    }

    public boolean released() {
        return releaseTick >= 0;
    }

    /** Stand je Einsatzart, z. B. „Polizei V27 vor Ort seit 140 s“ oder „Rettungswagen: kein freier Rettungswagen“. */
    public List<String> statusLines(long now) {
        List<String> parts = new ArrayList<>();
        for (ServiceRole r : event.tasks().requiredRoles()) {
            Assignment a = assignments.get(r);
            if (a == null) {
                parts.add(r.label() + ": offen – " + openReasons.getOrDefault(r, "noch nicht zugeteilt"));
            } else if (a.arrived()) {
                parts.add(r.label() + " V" + a.vehicleId() + " vor Ort seit t = " + a.arrivalTick() + " s"
                        + (a.hindered() ? " (Anfahrt behindert)" : "") + ", Anfahrt " + (a.arrivalTick() - a.assignedTick()) + " s");
            } else if (released()) {
                parts.add(r.label() + " V" + a.vehicleId() + " nicht mehr benötigt");
            } else {
                parts.add(r.label() + " V" + a.vehicleId() + " auf Anfahrt seit " + (now - a.assignedTick()) + " s");
            }
        }
        return parts;
    }

    /** Kurzstand aller Einsatzarten in einer Zeile. */
    public String describe(long now) {
        return String.join("; ", statusLines(now));
    }
}
