package de.verkehrssimulation.events;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Erforderliche Aufgaben einer Unfall- oder Pannenstelle mit Abhängigkeiten (Abschnitt 6.7.1):
 * <pre>
 *   Panne:   Räumen
 *   leicht:  Absichern → Räumen
 *   mittel:  Absichern → Versorgen → Räumen
 *   schwer:  Absichern → (Bergen ∥ Versorgen) → Räumen
 * </pre>
 * Ein Aufgabenzeitgeber läuft erst, wenn die zuständige Einsatzart vor Ort ist und alle Vorgänger
 * beendet sind. Die Stelle wird erst frei, wenn alle Aufgaben abgeschlossen sind – nie nach einer
 * pauschalen Frist. Beispiel: alle vier Einsatzmittel ab t = 100 vor Ort → Absichern endet 145,
 * Versorgen 235, Bergen 265, Räumen 325.
 */
public final class TaskPlan {

    private final Map<TaskKind, List<TaskKind>> predecessors = new LinkedHashMap<>();
    private final Map<TaskKind, Long> started = new EnumMap<>(TaskKind.class);
    private final Map<TaskKind, Long> ended = new EnumMap<>(TaskKind.class);
    private final Map<ServiceRole, Long> presentSince = new EnumMap<>(ServiceRole.class);

    private TaskPlan() {
    }

    public static TaskPlan forEvent(EventType type, Severity severity) {
        TaskPlan p = new TaskPlan();
        if (type == EventType.BREAKDOWN) {
            p.predecessors.put(TaskKind.CLEAR, List.of());
            return p;
        }
        if (type != EventType.ACCIDENT) {
            throw new IllegalArgumentException("Aufgaben gibt es nur bei Unfall und Panne, nicht bei " + type.label());
        }
        p.predecessors.put(TaskKind.SECURE, List.of());
        switch (severity) {
            case LIGHT -> p.predecessors.put(TaskKind.CLEAR, List.of(TaskKind.SECURE));
            case MEDIUM -> {
                p.predecessors.put(TaskKind.TREAT, List.of(TaskKind.SECURE));
                p.predecessors.put(TaskKind.CLEAR, List.of(TaskKind.TREAT));
            }
            case SEVERE -> {
                p.predecessors.put(TaskKind.RESCUE, List.of(TaskKind.SECURE));
                p.predecessors.put(TaskKind.TREAT, List.of(TaskKind.SECURE));
                p.predecessors.put(TaskKind.CLEAR, List.of(TaskKind.RESCUE, TaskKind.TREAT));
            }
        }
        return p;
    }

    /** Erforderliche Einsatzarten in Aufgabenreihenfolge. */
    public List<ServiceRole> requiredRoles() {
        List<ServiceRole> roles = new ArrayList<>();
        for (TaskKind k : predecessors.keySet()) {
            if (!roles.contains(k.role())) {
                roles.add(k.role());
            }
        }
        return roles;
    }

    public List<TaskKind> tasks() {
        return List.copyOf(predecessors.keySet());
    }

    /** Die Einsatzart ist ab {@code tick} vor Ort (Ankunft am Anfahrtspunkt). */
    public void markPresent(ServiceRole role, long tick) {
        presentSince.putIfAbsent(role, tick);
    }

    public boolean isPresent(ServiceRole role) {
        return presentSince.containsKey(role);
    }

    /** Schreibt Beginn und Ende aller Aufgaben bis {@code now} fort (exakte Zeitpunkte, auch rückwirkend im Tick). */
    public void advance(long now) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<TaskKind, List<TaskKind>> e : predecessors.entrySet()) {
                TaskKind k = e.getKey();
                if (ended.containsKey(k)) {
                    continue;
                }
                if (!started.containsKey(k)) {
                    Long present = presentSince.get(k.role());
                    if (present == null || !e.getValue().stream().allMatch(ended::containsKey)) {
                        continue;
                    }
                    long ready = present;
                    for (TaskKind pre : e.getValue()) {
                        ready = Math.max(ready, ended.get(pre));
                    }
                    if (ready > now) {
                        continue;
                    }
                    started.put(k, ready);
                    changed = true;
                }
                long end = started.get(k) + k.durationS();
                if (end <= now) {
                    ended.put(k, end);
                    changed = true;
                }
            }
        }
    }

    public boolean isComplete() {
        return ended.keySet().containsAll(predecessors.keySet());
    }

    /** Zeitpunkt, zu dem die letzte Aufgabe endete, oder −1. */
    public long completionTick() {
        return isComplete() ? ended.values().stream().mapToLong(Long::longValue).max().orElse(-1) : -1;
    }

    public Long startOf(TaskKind k) {
        return started.get(k);
    }

    public Long endOf(TaskKind k) {
        return ended.get(k);
    }

    /** Lesbarer Aufgabenstand, z. B. „Absichern 100–145 ✓, Räumen wartet auf Versorgen“. */
    public String describe() {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<TaskKind, List<TaskKind>> e : predecessors.entrySet()) {
            TaskKind k = e.getKey();
            if (ended.containsKey(k)) {
                parts.add(k.label() + " " + started.get(k) + "–" + ended.get(k) + " ✓");
            } else if (started.containsKey(k)) {
                parts.add(k.label() + " seit " + started.get(k) + " (" + k.role().label() + ")");
            } else {
                List<String> missing = new ArrayList<>();
                for (TaskKind pre : e.getValue()) {
                    if (!ended.containsKey(pre)) {
                        missing.add(pre.label());
                    }
                }
                String why = !missing.isEmpty() ? "wartet auf " + String.join(" und ", missing)
                        : k.role().label() + " noch nicht vor Ort";
                parts.add(k.label() + " " + why);
            }
        }
        return String.join(", ", parts);
    }
}
