package de.verkehrssimulation.traffic;

import de.verkehrssimulation.common.Units;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Stauerkennung nach Interviewpunkt 82 und Abschnitt 6.4.1.
 *
 * <ul>
 *   <li>Je Fahrzeug und gerichteter Straße wird die <b>ununterbrochene</b> Zeit unter 5 km/h in
 *       Subschritten aufsummiert. Mindestens 5 km/h oder das Verlassen der Straße setzt sie zurück.</li>
 *   <li>Langsame Fahrzeuge einer Straße bilden Gruppen, wenn die Lücke zwischen Heck und Front des
 *       nächsten höchstens 12 m beträgt (Spuren derselben Richtung werden gemeinsam betrachtet).</li>
 *   <li>Ein Stau beginnt, sobald in einer Gruppe mindestens drei Fahrzeuge je 30 s erreicht haben;
 *       er endet, wenn keine Gruppe mehr diese Bedingung erfüllt. Je Straße ist höchstens ein
 *       Stauereignis aktiv; ein neuer Eintritt erzeugt ein neues Ereignis.</li>
 *   <li>Länge: Ausdehnung jeder qualifizierten Gruppe (hinterstes Heck bis vorderste Front),
 *       überlappende Bereiche vereinigt und an der Straße begrenzt – drei stehende Pkw zu 4,5 m mit
 *       2 m Lücken ergeben 17,5 m.</li>
 * </ul>
 */
public final class CongestionDetector {

    /** Langsam heißt: weniger als 5 km/h – mit derselben Umrechnung wie überall im Modell. */
    public static final double SLOW_SPEED_MPS = Units.kmhToMps(5.0);
    public static final double MIN_SLOW_SECONDS = 30.0;
    public static final int MIN_VEHICLES = 3;
    public static final double MAX_GAP_M = 12.0;

    /** Beobachtung eines Fahrzeugs auf einer gerichteten Straße (Positionen entlang der Spur in m). */
    public record Observation(int vehicleId, String roadId, double roadLengthM, double rearM, double frontM, double speedMps) {
    }

    /**
     * Ein Stauereignis. {@code endTick = -1} solange aktiv.
     *
     * @param fromM hinterster, {@code toM} vorderster Punkt der qualifizierten Gruppen entlang der Straße
     */
    public record Jam(String id, String roadId, long startTick, long endTick, double lengthM, double peakLengthM,
                      int vehicles, double fromM, double toM) {
        public boolean active() {
            return endTick < 0;
        }
    }

    private final Map<Integer, String> roadOf = new HashMap<>();
    private final Map<Integer, Double> slowSeconds = new HashMap<>();
    private final Map<String, Jam> active = new TreeMap<>();
    private final List<Jam> history = new ArrayList<>();
    private int nextNumber = 1;

    /** Schreibt die ununterbrochene Langsamfahrzeit für einen Subschritt fort. */
    public void accumulate(List<Observation> observations, double dt) {
        Set<Integer> seen = new HashSet<>();
        for (Observation o : observations) {
            seen.add(o.vehicleId());
            if (!o.roadId().equals(roadOf.get(o.vehicleId()))) {
                roadOf.put(o.vehicleId(), o.roadId());
                slowSeconds.put(o.vehicleId(), 0.0);
            }
            if (o.speedMps() < SLOW_SPEED_MPS) {
                slowSeconds.merge(o.vehicleId(), dt, Double::sum);
            } else {
                slowSeconds.put(o.vehicleId(), 0.0);
            }
        }
        roadOf.keySet().retainAll(seen);
        slowSeconds.keySet().retainAll(seen);
    }

    public double slowSeconds(int vehicleId) {
        return slowSeconds.getOrDefault(vehicleId, 0.0);
    }

    /**
     * Prüft am Ende eines Ticks Eintritt, Fortbestand und Ende je Straße.
     *
     * @return in diesem Aufruf neu begonnene Staus
     */
    public List<Jam> evaluate(long tick, List<Observation> observations) {
        Map<String, List<Observation>> byRoad = new TreeMap<>();
        for (Observation o : observations) {
            if (slowSeconds(o.vehicleId()) > 0.0) {
                byRoad.computeIfAbsent(o.roadId(), k -> new ArrayList<>()).add(o);
            }
        }
        List<Jam> started = new ArrayList<>();
        Set<String> stillJammed = new HashSet<>();
        for (Map.Entry<String, List<Observation>> e : byRoad.entrySet()) {
            double[] result = measure(e.getValue());
            if (result[1] < MIN_VEHICLES) {
                continue;
            }
            stillJammed.add(e.getKey());
            Jam current = active.get(e.getKey());
            if (current == null) {
                Jam jam = new Jam("J" + nextNumber++, e.getKey(), tick, -1, result[0], result[0], (int) result[1],
                        result[2], result[3]);
                active.put(e.getKey(), jam);
                started.add(jam);
            } else {
                active.put(e.getKey(), new Jam(current.id(), current.roadId(), current.startTick(), -1, result[0],
                        Math.max(current.peakLengthM(), result[0]), (int) result[1], result[2], result[3]));
            }
        }
        for (String road : new ArrayList<>(active.keySet())) {
            if (!stillJammed.contains(road)) {
                Jam j = active.remove(road);
                history.add(new Jam(j.id(), j.roadId(), j.startTick(), tick, j.lengthM(), j.peakLengthM(), j.vehicles(),
                        j.fromM(), j.toM()));
            }
        }
        return started;
    }

    /** {Länge in m, Zahl qualifizierter Fahrzeuge in qualifizierten Gruppen, Anfang, Ende}. */
    double[] measure(List<Observation> slow) {
        List<Observation> sorted = new ArrayList<>(slow);
        sorted.sort(Comparator.comparingDouble(Observation::rearM).thenComparingInt(Observation::vehicleId));
        List<double[]> spans = new ArrayList<>();
        int qualifiedVehicles = 0;
        int i = 0;
        while (i < sorted.size()) {
            double rear = sorted.get(i).rearM();
            double front = sorted.get(i).frontM();
            int qualified = 0;
            int j = i;
            while (j < sorted.size() && (j == i || sorted.get(j).rearM() - front <= MAX_GAP_M)) {
                front = Math.max(front, sorted.get(j).frontM());
                if (slowSeconds(sorted.get(j).vehicleId()) >= MIN_SLOW_SECONDS - 1e-9) {
                    qualified++;
                }
                j++;
            }
            if (qualified >= MIN_VEHICLES) {
                double limit = sorted.get(i).roadLengthM();
                spans.add(new double[] {Math.max(0, rear), Math.min(limit, front)});
                qualifiedVehicles += qualified;
            }
            i = j;
        }
        spans.sort(Comparator.comparingDouble(a -> a[0]));
        double length = 0;
        double curStart = Double.NaN;
        double curEnd = Double.NaN;
        for (double[] s : spans) {
            if (Double.isNaN(curStart) || s[0] > curEnd) {
                if (!Double.isNaN(curStart)) {
                    length += curEnd - curStart;
                }
                curStart = s[0];
                curEnd = s[1];
            } else {
                curEnd = Math.max(curEnd, s[1]);
            }
        }
        if (!Double.isNaN(curStart)) {
            length += curEnd - curStart;
        }
        double from = spans.isEmpty() ? 0.0 : spans.get(0)[0];
        double to = 0.0;
        for (double[] s : spans) {
            to = Math.max(to, s[1]);
        }
        return new double[] {length, qualifiedVehicles, from, to};
    }

    public List<Jam> activeJams() {
        return List.copyOf(active.values());
    }

    public boolean isJammed(String roadId) {
        return active.containsKey(roadId);
    }

    /** Beendete Staus in der Reihenfolge ihres Endes. */
    public List<Jam> finishedJams() {
        return Collections.unmodifiableList(history);
    }

    /** Größte bisher beobachtete Staulänge (aktive und beendete Ereignisse) in m. */
    public double peakLengthM() {
        double peak = 0.0;
        for (Jam j : active.values()) {
            peak = Math.max(peak, j.peakLengthM());
        }
        for (Jam j : history) {
            peak = Math.max(peak, j.peakLengthM());
        }
        return peak;
    }

    /** Zahl der bisher begonnenen Stauereignisse (jedes zählt einmal beim Eintritt). */
    public int totalStarted() {
        return nextNumber - 1;
    }
}
