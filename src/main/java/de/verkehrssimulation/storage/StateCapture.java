package de.verkehrssimulation.storage;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.simulation.RerouteRecord;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.simulation.TripSchedule;
import de.verkehrssimulation.statistics.TimeSeries;
import de.verkehrssimulation.statistics.TripStatistics;
import de.verkehrssimulation.storage.json.JsonValue;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

/**
 * Abbild des fachlichen Simulationsstands an einer Tickgrenze (S14, Abschnitt 8.5 „state“). Es enthält Uhr und
 * Schrittstand, die nächsten IDs, den Entnahmestand jedes Zufallsstroms, alle Fahrzeuge samt Route, Fortschritt,
 * Wartegrund und Heckbelegung, die Fahrten des Plans, Stellplätze und Reservierungen, Kreuzungsfreigaben,
 * Signalzustände mit Phase, Stufe und Restzeit, Sensoranforderungen, Staus mit Beginn, Wetter, Ereignisse und
 * Einsätze mit Aufgabenstand, Linien mit Fahrgästen und Fahrplanfortschritt, Personen zu Fuß und Übergänge, die
 * Kennzahlen, alle Einzelwerte der Fahrten, die Zeitreihen und das Protokoll.
 *
 * <p>Die Darstellung ist kanonisch (Zuordnungen nach Schlüssel sortiert, fehlende Werte {@code null}): Zwei Läufe im
 * selben fachlichen Zustand ergeben dasselbe Abbild. Darauf beruhen der Fortsetzungstest (Vergleich nach jedem Tick)
 * und die Prüfung beim Laden (gespeichertes Abbild = nachgerechneter Stand). Zeitpunkt der Dateierstellung,
 * Fensterzoom und Darstellungsbilder gehören nicht dazu.</p>
 */
public final class StateCapture {

    private static final RecordMapper MAPPER = new RecordMapper();

    private StateCapture() {
    }

    /** Erfasst den Stand; nur auf dem Simulationsthread an einer Tickgrenze aufrufen. */
    public static JsonValue.Obj capture(Simulation sim) {
        SimulationSnapshot snap = sim.snapshot();
        JsonValue.Builder o = JsonValue.object()
                .put("tick", snap.tick())
                .put("secondOfDay", snap.secondOfDay())
                .put("day", snap.day())
                .put("subStepCounter", sim.subStepCounter())
                .put("map", JsonValue.object().put("id", snap.network().id()).put("revision", snap.network().revision()).build())
                .put("ids", JsonValue.object()
                        .put("nextVehicleId", sim.nextVehicleId())
                        .put("nextCommandSequence", sim.nextCommandSequence())
                        .put("nextLogSequence", sim.logSequence())
                        .build())
                .put("random", random(sim));
        for (RecordComponent rc : SimulationSnapshot.class.getRecordComponents()) {
            String name = rc.getName();
            if (name.equals("network") || name.equals("tick") || name.equals("secondOfDay") || name.equals("day")
                    || name.equals("recentLog")) {
                continue;
            }
            try {
                o.put(name, MAPPER.write(rc.getAccessor().invoke(snap), rc.getGenericType()));
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Schnappschuss-Bestandteil " + name + " nicht lesbar", ex);
            }
        }
        o.put("occupancy", MAPPER.write(sim.occupiedIntervals(), MapCodec.listOf(Simulation.OccupiedInterval.class)));
        o.put("trips", trips(sim.tripSchedule()));
        o.put("reroutes", MAPPER.write(sim.rerouteRecords(), MapCodec.listOf(RerouteRecord.class)));
        TripStatistics ts = sim.tripStatistics();
        o.put("tripRecords", MAPPER.write(ts.records(), MapCodec.listOf(TripStatistics.TripRecord.class)));
        o.put("cancelRecords", MAPPER.write(ts.cancelRecords(), MapCodec.listOf(TripStatistics.CancelRecord.class)));
        o.put("timeSeries", timeSeries(sim.timeSeries()));
        long[] m = sim.measurements().summary();
        o.put("measurements", JsonValue.object()
                .put("passages", m[0]).put("lastPassageTick", m[1])
                .put("roadEntries", m[2]).put("lastRoadEntryTick", m[3])
                .put("stageIntervals", m[4]).put("lastStageEndTick", m[5])
                .put("randomAttempts", m[6]).put("lastRandomAttemptTick", m[7])
                .put("yieldStarts", m[8]).put("queueSamples", m[9]).put("violations", m[10])
                .put("openStages", MAPPER.write(sim.openStageIntervals(),
                        MapCodec.listOf(de.verkehrssimulation.statistics.MeasurementLog.StageInterval.class)))
                .put("emergencyArrivals", sim.emergencyArrivals().size())
                .put("transitTrips", sim.transitTripRecords().size())
                .build());
        o.put("log", MAPPER.write(sim.logEntries(), MapCodec.listOf(de.verkehrssimulation.simulation.LogEntry.class)));
        return o.build();
    }

    private static JsonValue random(Simulation sim) {
        List<JsonValue> out = new ArrayList<>();
        for (RandomStream r : sim.randomStreams()) {
            out.add(JsonValue.object()
                    .put("stream", r.stream().name())
                    .put("number", r.stream().number())
                    .put("algorithmVersion", RandomStream.ALGORITHM_VERSION)
                    .put("baseSeed", r.baseSeed())
                    .put("draws", r.drawCount())
                    .build());
        }
        return JsonValue.array(out);
    }

    private static JsonValue trips(TripSchedule schedule) {
        List<JsonValue> out = new ArrayList<>();
        for (TripSchedule.Entry e : schedule.all()) {
            List<JsonValue> fixed = new ArrayList<>();
            for (String r : e.fixedRoadIds()) {
                fixed.add(JsonValue.of(r));
            }
            out.add(JsonValue.object()
                    .put("id", e.id())
                    .put("vehicleId", e.vehicleId())
                    .put("purpose", e.purpose())
                    .put("destination", e.destinationPlaceId())
                    .put("earliestDepartureTick", e.earliestDepartureTick())
                    .put("stayAfterArrivalS", e.stayAfterArrivalS())
                    .put("manual", e.manual())
                    .put("fixedRoadIds", JsonValue.array(fixed))
                    .put("status", e.status().name())
                    .put("requestTick", e.requestTick())
                    .put("departureTick", e.departureTick())
                    .put("arrivalTick", e.arrivalTick())
                    .put("parkingPlace", e.parkingPlaceId())
                    .put("note", e.note())
                    .build());
        }
        return JsonValue.array(out);
    }

    /** Zeitreihen spaltenweise; Eintrag i hat den Zeitstempel {@code firstTick + i}. */
    static JsonValue timeSeries(TimeSeries series) {
        JsonValue.Builder columns = JsonValue.object();
        for (TimeSeries.Column c : TimeSeries.Column.values()) {
            List<JsonValue> values = new ArrayList<>(series.size());
            for (int i = 0; i < series.size(); i++) {
                values.add(JsonValue.ofNullable(series.value(c, i)));
            }
            columns.put(c.name(), JsonValue.array(values));
        }
        return JsonValue.object().put("firstTick", series.firstTick()).put("columns", columns.build()).build();
    }
}
