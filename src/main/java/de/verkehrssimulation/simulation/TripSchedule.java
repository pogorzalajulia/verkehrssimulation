package de.verkehrssimulation.simulation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fahrtenplan der Flotte. Automatisch erzeugte und manuell zugewiesene Fahrten stehen in getrennten
 * Warteschlangen je Fahrzeug (Abschnitt 2.3, S05). Eine manuelle Fahrt wird vor der nächsten
 * automatischen ausgeführt; die automatische Planung bleibt danach erhalten und startet am dann
 * tatsächlichen Standort.
 *
 * <p>Abfahrtsregel: Eine Fahrt beginnt frühestens zu {@link Entry#earliestDepartureTick()} und nicht
 * vor dem Ende des Mindestaufenthalts der vorherigen Fahrt. {@code -1} bedeutet „sobald der vorherige
 * Aufenthalt endet“.</p>
 */
public final class TripSchedule {

    /** Lebenszyklus eines Eintrags. */
    public enum Status {
        PLANNED("geplant"), PREPARED("vorbereitet"), ACTIVE("unterwegs"), COMPLETED("abgeschlossen"),
        REJECTED("nicht angetreten"), CANCELLED("abgebrochen");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean isOpen() {
            return this == PLANNED || this == PREPARED || this == ACTIVE;
        }
    }

    /** Ein geplanter Fahrtauftrag. Planungsdaten sind fest, Fortschrittsdaten ändert nur der Kern. */
    public static final class Entry {
        private final String id;
        private final int vehicleId;
        private final String purpose;
        private final String destinationPlaceId;
        private final long earliestDepartureTick;
        private final long stayAfterArrivalS;
        private final boolean manual;
        private final List<String> fixedRoadIds;
        private Status status = Status.PLANNED;
        private long requestTick = -1;
        private long departureTick = -1;
        private long arrivalTick = -1;
        private String parkingPlaceId;
        private String note = "";

        Entry(String id, int vehicleId, String purpose, String destinationPlaceId, long earliestDepartureTick,
              long stayAfterArrivalS, boolean manual, List<String> fixedRoadIds) {
            this.id = id;
            this.vehicleId = vehicleId;
            this.purpose = purpose;
            this.destinationPlaceId = destinationPlaceId;
            this.earliestDepartureTick = earliestDepartureTick;
            this.stayAfterArrivalS = stayAfterArrivalS;
            this.manual = manual;
            this.fixedRoadIds = fixedRoadIds == null ? List.of() : List.copyOf(fixedRoadIds);
        }

        public String id() {
            return id;
        }

        public int vehicleId() {
            return vehicleId;
        }

        public String purpose() {
            return purpose;
        }

        public String destinationPlaceId() {
            return destinationPlaceId;
        }

        public long earliestDepartureTick() {
            return earliestDepartureTick;
        }

        public long stayAfterArrivalS() {
            return stayAfterArrivalS;
        }

        public boolean manual() {
            return manual;
        }

        public List<String> fixedRoadIds() {
            return fixedRoadIds;
        }

        public Status status() {
            return status;
        }

        public long requestTick() {
            return requestTick;
        }

        public long departureTick() {
            return departureTick;
        }

        public long arrivalTick() {
            return arrivalTick;
        }

        /** Tatsächlich benutzter (reservierter bzw. belegter) Parkplatz; kann vom Reiseziel abweichen. */
        public String parkingPlaceId() {
            return parkingPlaceId;
        }

        public String note() {
            return note;
        }

        void markRequested(long tick) {
            if (requestTick < 0) {
                requestTick = tick;
            }
        }

        void prepare(String parkingPlace, String newNote) {
            this.status = Status.PREPARED;
            this.parkingPlaceId = parkingPlace;
            this.note = newNote == null ? "" : newNote;
        }

        void start(long tick) {
            this.status = Status.ACTIVE;
            this.departureTick = tick;
        }

        void setParkingPlace(String placeId, String newNote) {
            this.parkingPlaceId = placeId;
            if (newNote != null) {
                this.note = newNote;
            }
        }

        void finish(Status finalStatus, long tick, String newNote) {
            this.status = finalStatus;
            this.arrivalTick = tick;
            if (newNote != null) {
                this.note = newNote;
            }
        }

        @Override
        public String toString() {
            return id + " V" + vehicleId + " → " + destinationPlaceId + " (" + status.label() + (manual ? ", manuell" : "") + ")";
        }
    }

    private final Map<Integer, Deque<Entry>> automatic = new TreeMap<>();
    private final Map<Integer, Deque<Entry>> manual = new TreeMap<>();
    private final List<Entry> all = new ArrayList<>();
    private long nextNumber = 1;

    public Entry addAutomatic(int vehicleId, String purpose, String destinationPlaceId, long earliestTick,
                              long stayS, List<String> fixedRoadIds) {
        Entry e = new Entry("F" + nextNumber++, vehicleId, purpose, destinationPlaceId, earliestTick, stayS, false, fixedRoadIds);
        automatic.computeIfAbsent(vehicleId, k -> new ArrayDeque<>()).addLast(e);
        all.add(e);
        return e;
    }

    public Entry addManual(int vehicleId, String destinationPlaceId, long earliestTick) {
        Entry e = new Entry("M" + nextNumber++, vehicleId, "manuelles Ziel", destinationPlaceId, earliestTick, 0, true, List.of());
        manual.computeIfAbsent(vehicleId, k -> new ArrayDeque<>()).addLast(e);
        all.add(e);
        return e;
    }

    /** Nächster offener Eintrag des Fahrzeugs: zuerst manuell, dann automatisch; {@code null} ohne Plan. */
    public Entry next(int vehicleId) {
        Deque<Entry> m = manual.get(vehicleId);
        if (m != null && !m.isEmpty()) {
            // Eine bereits begonnene automatische Fahrt läuft zu Ende, bevor eine manuelle startet.
            Deque<Entry> a = automatic.get(vehicleId);
            if (a != null && !a.isEmpty() && a.peekFirst().status() == Status.ACTIVE) {
                return a.peekFirst();
            }
            return m.peekFirst();
        }
        Deque<Entry> a = automatic.get(vehicleId);
        return a == null ? null : a.peekFirst();
    }

    /** Schließt einen Eintrag ab und entfernt ihn aus seiner Warteschlange. */
    void close(Entry entry, Status finalStatus, long tick, String note) {
        if (finalStatus.isOpen()) {
            throw new IllegalArgumentException("Abschlussstatus erwartet, nicht " + finalStatus);
        }
        entry.finish(finalStatus, tick, note);
        Deque<Entry> queue = (entry.manual() ? manual : automatic).get(entry.vehicleId());
        if (queue != null) {
            queue.remove(entry);
        }
    }

    /** Bricht alle offenen Einträge eines Fahrzeugs ab (Entfernen aus der Flotte). */
    List<Entry> cancelAll(int vehicleId, long tick, String note) {
        List<Entry> cancelled = new ArrayList<>();
        for (Map<Integer, Deque<Entry>> map : List.of(manual, automatic)) {
            Deque<Entry> q = map.remove(vehicleId);
            if (q != null) {
                for (Entry e : q) {
                    e.finish(e.status() == Status.ACTIVE ? Status.CANCELLED : Status.REJECTED, tick, note);
                    cancelled.add(e);
                }
            }
        }
        return cancelled;
    }

    /** Verwirft offene (nicht aktive) Einträge zu Zielen, die es nach einer Kartenänderung nicht mehr gibt (S13). */
    List<Entry> rejectForPlaces(java.util.Set<String> placeIds, long tick, String note) {
        List<Entry> rejected = new ArrayList<>();
        for (Map<Integer, Deque<Entry>> map : List.of(manual, automatic)) {
            for (Deque<Entry> q : map.values()) {
                q.removeIf(e -> {
                    if (e.status() != Status.ACTIVE && placeIds.contains(e.destinationPlaceId())) {
                        e.finish(Status.REJECTED, tick, note);
                        rejected.add(e);
                        return true;
                    }
                    return false;
                });
            }
        }
        return rejected;
    }

    /** Offene Einträge eines Fahrzeugs in Ausführungsreihenfolge: aktive Fahrt, manuelle, automatische. */
    public List<Entry> pending(int vehicleId) {
        List<Entry> result = new ArrayList<>();
        Deque<Entry> a = automatic.getOrDefault(vehicleId, new ArrayDeque<>());
        Deque<Entry> m = manual.getOrDefault(vehicleId, new ArrayDeque<>());
        List<Entry> autoList = new ArrayList<>(a);
        if (!autoList.isEmpty() && autoList.get(0).status() == Status.ACTIVE) {
            result.add(autoList.remove(0));
        }
        result.addAll(m);
        result.addAll(autoList);
        return result;
    }

    public boolean hasAutomaticPlan(int vehicleId) {
        Deque<Entry> a = automatic.get(vehicleId);
        return a != null && !a.isEmpty();
    }

    /** Alle Einträge in Erstellungsreihenfolge (auch abgeschlossene), unveränderlich. */
    public List<Entry> all() {
        return Collections.unmodifiableList(all);
    }

    public List<Entry> automaticEntries() {
        return all.stream().filter(e -> !e.manual()).toList();
    }

    public List<Entry> manualEntries() {
        return all.stream().filter(Entry::manual).toList();
    }
}
