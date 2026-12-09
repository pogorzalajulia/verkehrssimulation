package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.statistics.MeasurementLog;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.statistics.ServiceRecords;
import de.verkehrssimulation.statistics.TimeSeries;
import de.verkehrssimulation.statistics.TripStatistics;
import de.verkehrssimulation.traffic.CongestionDetector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Bildet aus einem Lauf das Ergebnis für ein Messfenster (S14/S15, Messvertrag aus Abschnitt 9.3).
 *
 * <p>Zuordnung: Das Fenster [von, bis) ist halboffen; ein Ereignis genau zur Endzeit gehört zum nächsten Fenster.
 * Hauptstichprobe für Fahr- und Wartezeiten sind Fahrten, deren Beginn und Ankunft im Fenster liegen. Fahrten aus der
 * Aufwärmphase, am Ende laufende Fahrten und Abbrüche werden getrennt ausgewiesen. Der Durchsatz zählt jede Ankunft im
 * Fenster unabhängig vom Beginn. Integrierte Werte (Strecke, aktive Zeit) zählen mit den Sekunden, die ganz im Fenster
 * liegen. Werte ohne Stichprobe sind {@code NaN} („keine Daten“), nie 0.</p>
 */
public final class RunMeasurement {

    private RunMeasurement() {
    }

    /** Ergebnis für [fromTick, toTick) mit der ersten Lichtsignalanlage als Vergleichskreuzung. */
    public static RunResult measure(Simulation sim, long fromTick, long toTick, String program, String savedAt) {
        return measure(sim, fromTick, toTick, null, program, savedAt);
    }

    /**
     * Ergebnis für [fromTick, toTick); {@code toTick} darf den aktuellen Tick nicht überschreiten.
     *
     * @param focus Vergleichskreuzung für die Richtungskennzahlen oder {@code null} (erste Lichtsignalanlage nach ID)
     */
    public static RunResult measure(Simulation sim, long fromTick, long toTick, String focus, String program, String savedAt) {
        long now = sim.clock().tick();
        if (toTick > now) {
            throw new IllegalArgumentException("Messende " + toTick + " liegt nach dem aktuellen Tick " + now + ".");
        }
        if (fromTick < 0 || toTick <= fromTick) {
            throw new IllegalArgumentException("Messfenster [" + fromTick + ", " + toTick + ") ist leer.");
        }
        SimulationSnapshot snap = sim.snapshot();
        Scenario origin = sim.origin();
        SimulationConfig cfg = sim.config();
        Map<String, String> modes = new TreeMap<>();
        for (Map.Entry<String, SimulationSnapshot.SignalView> e : snap.signals().entrySet()) {
            modes.put(e.getKey(), e.getValue().diagnostics().selectedMode().name());
        }
        String focusId = focus != null ? focus : modes.isEmpty() ? null : modes.keySet().iterator().next();
        RunResult.Run run = new RunResult.Run(origin == null ? "frei" : origin.id(), origin == null ? "freier Aufbau" : origin.name(),
                origin == null ? null : origin.description(), origin == null ? null : origin.startFingerprint(),
                sim.network().id(), sim.network().revision(), cfg.seed(), Units.formatTimeOfDay(cfg.startSecondOfDay()),
                cfg.subStepsPerSecond(), sim.dayProfile().label(), cfg.parkingProfile().name(), cfg.rerouteThresholdS(),
                sim.vehicles().size(), modes, snap.environment().weather().name(),
                origin == null ? de.verkehrssimulation.environment.WeatherMode.MANUAL.name() : origin.weather().mode().name(),
                cfg.randomAccidents(), cfg.accidentDraws().name(), focusId, program, savedAt);
        RunResult.Window window = new RunResult.Window(fromTick, toTick, sim.timeOfDayAt(fromTick), sim.timeOfDayAt(toTick),
                "[von, bis): Ereignis zur Endzeit zählt zum nächsten Fenster; Fahrzeiten aus Fahrten mit Beginn und Ankunft im "
                        + "Fenster; Sekundenwerte, deren Sekunde ganz im Fenster liegt");

        // ---- Fahrten -------------------------------------------------------------------------
        List<TripStatistics.TripRecord> main = new ArrayList<>();
        int warmup = 0;
        long throughput = 0;
        for (TripStatistics.TripRecord r : sim.tripStatistics().records()) {
            if (window.contains(r.arrivalTick())) {
                throughput++;
                if (r.departureTick() >= fromTick) {
                    main.add(r);
                } else {
                    warmup++;
                }
            }
        }
        List<RunResult.OpenTrip> open = new ArrayList<>();
        for (TripSchedule.Entry e : sim.tripSchedule().all()) {
            boolean runningAtEnd = e.departureTick() >= 0 && e.departureTick() < toTick
                    && (e.status() == TripSchedule.Status.ACTIVE || e.arrivalTick() >= toTick);
            if (runningAtEnd && e.status() != TripSchedule.Status.REJECTED && e.status() != TripSchedule.Status.CANCELLED) {
                open.add(new RunResult.OpenTrip(e.id(), e.vehicleId(), e.departureTick()));
            }
        }
        List<TripStatistics.CancelRecord> cancelled = new ArrayList<>();
        for (TripStatistics.CancelRecord c : sim.tripStatistics().cancelRecords()) {
            if (window.contains(c.endTick())) {
                cancelled.add(c);
            }
        }
        double sumTravel = 0;
        double sumWait = 0;
        double maxWait = Double.NaN;
        for (TripStatistics.TripRecord r : main) {
            sumTravel += r.travelSeconds();
            sumWait += r.waitingSeconds();
            maxWait = Double.isNaN(maxWait) ? r.waitingSeconds() : Math.max(maxWait, r.waitingSeconds());
        }
        int n = main.size();
        TimeSeries ts = sim.timeSeries();

        // ---- Einzelwerte ---------------------------------------------------------------------
        RunResult.Details details = details(sim, window, now);
        List<RunResult.Metric> metrics = new ArrayList<>();
        metrics.add(new RunResult.Metric("completedTrips", "Abgeschlossene Fahrten (Hauptstichprobe)", "Anzahl", n, n,
                "Fahrten mit Beginn und Ankunft im Fenster; Ankunft = Einparken bzw. Erreichen des Zielzugangs"));
        metrics.add(new RunResult.Metric("averageTravelTime", "Durchschnittliche Fahrzeit", "s", n == 0 ? Double.NaN : sumTravel / n, n,
                "tatsächlicher Fahrtbeginn bis erfolgreiche Ankunft, Mittel über die Hauptstichprobe (je Fahrt gleich gewichtet)"));
        metrics.add(new RunResult.Metric("averageWaitingTime", "Durchschnittliche Wartezeit je Fahrt", "s", n == 0 ? Double.NaN : sumWait / n, n,
                "Subschritte unter 0,5 m/s mit Verkehrsgrund (Rot, Vordermann, Vorfahrt, Rückstau, Sperrung, Stellplatzsuche), "
                        + "ohne Parken, Aufenthalte und Haltestellenhalt; Mittel über die Hauptstichprobe"));
        metrics.add(new RunResult.Metric("maxWaitingTime", "Längste Wartezeit einer Fahrt", "s", maxWait, n, "Maximum über die Hauptstichprobe"));
        metrics.add(new RunResult.Metric("throughput", "Durchsatz (Ankünfte im Fenster)", "Anzahl", throughput, throughput,
                "jede erfolgreiche Ankunft im Fenster, unabhängig vom Fahrtbeginn"));
        metrics.add(new RunResult.Metric("warmupTrips", "Ankünfte von Fahrten aus der Aufwärmphase", "Anzahl", warmup, warmup,
                "Ankunft im Fenster, Beginn davor – nicht in den Mittelwerten"));
        metrics.add(new RunResult.Metric("openTrips", "Am Messende laufende Fahrten", "Anzahl", open.size(), open.size(),
                "Beginn vor dem Messende, keine Ankunft vor dem Messende"));
        metrics.add(new RunResult.Metric("cancelledTrips", "Abgebrochene Fahrten", "Anzahl", cancelled.size(), cancelled.size(),
                "Abbruch (Unfall, Panne, Entfernen, Kartenänderung) im Fenster; zählt nie als Ankunft"));
        double[] dist = ts.window(TimeSeries.Column.DISTANCE, fromTick + 1, toTick + 1);
        double[] active = ts.window(TimeSeries.Column.ACTIVE_TIME, fromTick + 1, toTick + 1);
        double sumDist = 0;
        double sumActive = 0;
        for (int i = 0; i < dist.length; i++) {
            sumDist += dist[i];
            sumActive += active[i];
        }
        metrics.add(new RunResult.Metric("averageSpeed", "Durchschnittsgeschwindigkeit (streckengewichtet)", "km/h",
                sumActive <= 0 ? Double.NaN : 3.6 * sumDist / sumActive, Math.round(sumActive),
                "Summe der zurückgelegten Meter ÷ Summe der aktiven Fahrzeugzeit × 3,6; Verkehrswarten zählt zur aktiven Zeit, "
                        + "Haltestellenhalt und Parken nicht; Fälle = aktive Fahrzeugsekunden"));
        metrics.add(new RunResult.Metric("distance", "Zurückgelegte Strecke aller Fahrzeuge", "km", sumDist / 1000.0, dist.length,
                "Summe über die Sekunden im Fenster"));
        addSeriesMean(metrics, ts, TimeSeries.Column.DRIVING, "averageDriving", "Fahrende Fahrzeuge im Mittel", fromTick, toTick,
                "Mittel der Sekundenwerte (je Sekunde gleich gewichtet)");
        addSeriesMean(metrics, ts, TimeSeries.Column.WAITING, "averageWaitingVehicles", "Wartende Fahrzeuge im Mittel", fromTick, toTick,
                "fahrende Fahrzeuge unter 0,5 m/s, Mittel der Sekundenwerte");
        double[] waitingEnd = ts.window(TimeSeries.Column.WAITING, toTick, toTick + 1);
        metrics.add(new RunResult.Metric("waitingAtEnd", "Wartende Fahrzeuge am Messende", "Anzahl",
                waitingEnd.length == 0 ? Double.NaN : waitingEnd[0], waitingEnd.length,
                "Sekundenwert zur Endzeit (noch wartende Teilnehmer am Laufende)"));
        addSeriesMax(metrics, ts, TimeSeries.Column.JAM_LENGTH, "peakJamLength", "Größte Staulänge (Summe aller Staus)", fromTick, toTick);
        addSeriesMax(metrics, ts, TimeSeries.Column.ACTIVE_JAMS, "peakActiveJams", "Höchstzahl gleichzeitiger Staus", fromTick, toTick);
        long jamsStarted = details.jams().stream().filter(j -> window.contains(j.startTick())).count();
        metrics.add(new RunResult.Metric("jamsStarted", "Neu erkannte Staus", "Anzahl", jamsStarted, jamsStarted,
                "Staus nach der 3-/30-/5-Regel mit Beginn im Fenster"));

        long passages = details.intersections().stream().mapToLong(RunResult.IntersectionStats::passages).sum();
        metrics.add(new RunResult.Metric("intersectionPassages", "Kreuzungsdurchfahrten (alle Knoten)", "Anzahl", passages, passages,
                "je vollständig geräumter Fahrbeziehung einmal, gezählt zur Tickgrenze des Räumens"));
        long topEntries = details.roads().isEmpty() ? 0 : details.roads().get(0).entries();
        metrics.add(new RunResult.Metric("mostUsedRoad", "Meistbefahrene Straße: Einfahrten", "Anzahl",
                details.roads().isEmpty() ? Double.NaN : topEntries, topEntries,
                details.mostUsedRoads().isEmpty() ? "keine Einfahrten im Fenster"
                        : "Straße(n) " + String.join(", ", details.mostUsedRoads()) + (details.mostUsedRoads().size() > 1 ? " (Gleichstand)" : "")));
        RunResult.IntersectionStats f = focusId == null ? null : details.intersection(focusId);
        if (f != null) {
            String at = " an " + focusId;
            metrics.add(new RunResult.Metric("focusPassages", "Durchfahrten" + at, "Anzahl", f.passages(), f.passages(),
                    "vollständig geräumte Fahrbeziehungen an der Vergleichskreuzung"));
            addDirection(metrics, "main", "Hauptrichtung" + at, f.main());
            addDirection(metrics, "side", "Nebenrichtung" + at, f.side());
            if (f.signalized()) {
                metrics.add(new RunResult.Metric("emptyGreen", "Grünzeiten ohne Einfahrt" + at, "Anzahl", f.emptyGreenPhases(), f.greenPhases(),
                        "abgeschlossene Grünzeiten im Fenster, in denen kein Fahrzeug einfuhr (Fälle = alle Grünzeiten)"));
                metrics.add(new RunResult.Metric("restSeconds", "Alles-Rot-Ruhe" + at, "s", f.restSeconds(), f.restSeconds(),
                        "Sekunden der adaptiven Ruhe ohne Anforderung im Fenster"));
            }
        }
        long accidents = details.accidents().stream().filter(a -> a.type().equals(EventType.ACCIDENT.name())).count();
        metrics.add(new RunResult.Metric("accidents", "Unfälle im Fenster", "Anzahl", accidents, accidents,
                "eindeutige Unfallereignisse mit Beginn im Fenster (Kollisionen zusammengeführt); Ursache, Schwere und Ort in den Einzelwerten"));
        long attempts = 0;
        double expected = 0.0;
        for (MeasurementLog.AccidentAttempt a : sim.measurements().accidentAttempts()) {
            if (window.contains(a.tick())) {
                attempts++;
                expected += a.probability();
            }
        }
        metrics.add(new RunResult.Metric("randomAttempts", "Zufallsunfall-Versuche im Fenster", "Anzahl", attempts, attempts,
                "gültige Versuche des Zufallsmodells (je Straßenrichtung höchstens einer je 60 s, nur mit Belegung und geeignetem Fahrzeug); "
                        + "0, wenn Zufallsunfälle aus sind"));
        metrics.add(new RunResult.Metric("expectedRandomAccidents", "Erwartete Zufallsunfälle (Summe der p)", "Anzahl", expected, attempts,
                "Summe der Auslösewahrscheinlichkeiten p = min(0,02; 0,004 × D × Wetterfaktor) aller Versuche im Fenster; "
                        + "Modellwert, keine Aussage über reale Unfallraten"));
        long violations = 0;
        for (MeasurementLog.Violation v : sim.measurements().violations()) {
            if (v.executed() && window.contains(v.tick())) {
                violations++;
            }
        }
        metrics.add(new RunResult.Metric("violations", "Regelverstöße (Fehlverhalten)", "Anzahl", violations, violations,
                "ausgeführte modellierte Verstöße im Fenster: Fahrt über dem Straßenlimit (je Fahrzeug und Straße) und Einfahrt bei "
                        + "Rot; 0 im kontrollierten Vergleich mit regeltreuer Fahrweise"));
        long breakdowns = details.accidents().size() - accidents;
        metrics.add(new RunResult.Metric("breakdowns", "Pannen im Fenster", "Anzahl", breakdowns, breakdowns, "Pannen mit Beginn im Fenster"));
        long arrivals = details.emergencyArrivals().size();
        double response = details.emergencyArrivals().stream().mapToLong(ServiceRecords.EmergencyArrival::responseSeconds).average()
                .orElse(Double.NaN);
        metrics.add(new RunResult.Metric("emergencyResponse", "Anfahrtszeit der Einsatzfahrzeuge", "s", response, arrivals,
                "Alarmierung bis Anfahrtspunkt je angekommenem Fahrzeug mit Ankunft im Fenster"));
        long hindered = details.emergencyArrivals().stream().filter(ServiceRecords.EmergencyArrival::hindered).count();
        metrics.add(new RunResult.Metric("hinderedArrivals", "Behinderte Einsatzanfahrten", "Anzahl", hindered, arrivals,
                "angekommene Einsatzfahrzeuge, deren Anfahrt durch Stau, belegte Kreuzungsfläche oder fehlenden Platz verzögert wurde"));
        metrics.add(new RunResult.Metric("emergencyYields", "Platzmachen für Einsatzfahrzeuge", "Anzahl", details.yields().size(),
                details.yields().size(), "Beginn des Platzmachens je Fahrzeug im Fenster; registrierte Ursache (Rettungsgasse, Rand, "
                        + "Ausweichstelle, erkannt über Blaulicht/Horn) in den Einzelwerten"));
        long closureReroutes = details.reroutes().stream().filter(RunResult.Reroute::closure).count();
        metrics.add(new RunResult.Metric("reroutes", "Umleitungen im Fenster", "Anzahl", details.reroutes().size(), details.reroutes().size(),
                "zugewiesene Routenwechsel wegen Stau (ab Ersparnisschwelle) oder Sperrung; Auslöser und Wechselknoten in den Einzelwerten"));
        metrics.add(new RunResult.Metric("closureReroutes", "davon wegen Sperrung", "Anzahl", closureReroutes, closureReroutes,
                "Umleitungen wegen einer gesperrten Straße auf der Route (ohne Ersparnisschwelle)"));
        metrics.add(new RunResult.Metric("openEmergencyRoles", "Offene Einsatzarten am Messende", "Anzahl",
                toTick == now ? details.openEmergencyRoles().size() : Double.NaN, details.openEmergencyRoles().size(),
                toTick == now ? "ausstehende bzw. nicht bedienbare Anforderungen mit Grund in den Einzelwerten"
                        : "nur zum aktuellen Laufende bestimmbar"));
        double delay = details.transitTrips().stream().mapToLong(ServiceRecords.TransitTrip::departureDelayS).average().orElse(Double.NaN);
        metrics.add(new RunResult.Metric("transitDelay", "Abfahrtsverspätung der Linien am Endpunkt", "s", delay, details.transitTrips().size(),
                "Ist − Soll je abgeschlossener Linienfahrt mit Abfahrt im Fenster"));

        List<RunResult.Series> series = new ArrayList<>();
        for (TimeSeries.Column c : TimeSeries.Column.values()) {
            double[] values = ts.window(c, fromTick + 1, toTick + 1);
            List<Double> list = new ArrayList<>(values.length);
            for (double v : values) {
                list.add(v);
            }
            series.add(new RunResult.Series(c.name(), c.label(), c.unit(), values.length == 0 ? fromTick + 1
                    : Math.max(fromTick + 1, ts.firstTick()), list));
        }
        return new RunResult(run, window, metrics, new RunResult.Samples(main, warmup, open, cancelled), details, series, null);
    }

    private static void addDirection(List<RunResult.Metric> out, String key, String label, RunResult.DirectionStats d) {
        out.add(new RunResult.Metric(key + "Wait", "Mittlere Wartezeit " + label, "s", d.meanWaitS(), d.passages(),
                "verkehrsbedingte Wartezeit auf der Zufahrt je Durchfahrt (seit Einfahrt in die Zufahrtsstraße)"));
        // S17: Summe statt Mittel – zeigt, wie sich eine Änderung der Wartezeit auf die Richtungen verteilt (Mittel × Fälle).
        out.add(new RunResult.Metric(key + "WaitTotal", "Summe der Wartezeiten " + label, "s",
                d.passages() == 0 ? 0.0 : d.meanWaitS() * d.passages(), d.passages(),
                "Summe der verkehrsbedingten Wartezeiten aller Durchfahrten im Fenster (= Mittel × Durchfahrten)"));
        out.add(new RunResult.Metric(key + "MaxWait", "Längste Wartezeit " + label, "s", d.maxWaitS(), d.passages(),
                "Maximum über die Durchfahrten im Fenster"));
        out.add(new RunResult.Metric(key + "Queue", "Größter Rückstau " + label, "m", d.maxQueueM(), d.passages(),
                "größte Länge der stehenden Reihe (unter 0,5 m/s, lückenlos ab der Haltelinie) auf diesen Zufahrten, gemessen am "
                        + "Ende jeder Sekunde im Fenster; 0 = nie ein stehendes Fahrzeug an der Haltelinie"));
    }

    /** Einzelwerte des Fensters: Knoten, Straßen, Unfälle, Einsätze, Linien, Staus. */
    static RunResult.Details details(Simulation sim, RunResult.Window window, long now) {
        MeasurementLog log = sim.measurements();
        Map<String, List<MeasurementLog.Passage>> byNode = new TreeMap<>();
        for (MeasurementLog.Passage p : log.passages()) {
            if (window.contains(p.tick())) {
                byNode.computeIfAbsent(p.intersectionId(), k -> new ArrayList<>()).add(p);
            }
        }
        List<RunResult.Jam> jams = new ArrayList<>();
        List<CongestionDetector.Jam> all = new ArrayList<>(sim.congestion().finishedJams());
        all.addAll(sim.congestion().activeJams());
        for (CongestionDetector.Jam j : all) {
            long end = j.active() ? -1 : j.endTick();
            if (j.startTick() < window.toTick() && (end < 0 || end > window.fromTick())) {
                jams.add(new RunResult.Jam(j.id(), j.roadId(), j.startTick(), end, j.peakLengthM()));
            }
        }
        jams.sort(Comparator.comparingLong(RunResult.Jam::startTick).thenComparing(RunResult.Jam::id));
        Map<String, List<MeasurementLog.StageInterval>> stages = new TreeMap<>();
        List<MeasurementLog.StageInterval> allStages = new ArrayList<>(log.stages());
        allStages.addAll(sim.openStageIntervals());
        for (MeasurementLog.StageInterval s : allStages) {
            stages.computeIfAbsent(s.intersectionId(), k -> new ArrayList<>()).add(s);
        }
        Set<String> nodes = new TreeSet<>(byNode.keySet());
        nodes.addAll(sim.network().intersections().keySet());
        List<RunResult.IntersectionStats> intersections = new ArrayList<>();
        for (String node : nodes) {
            if (!sim.network().hasIntersection(node)) {
                continue;
            }
            List<MeasurementLog.Passage> ps = byNode.getOrDefault(node, List.of());
            Set<String> mainRoads = sim.mainAxisApproaches(node);
            double mainQueue = 0;
            double sideQueue = 0;
            for (MeasurementLog.QueueSample q : log.queueSamples()) {
                if (!window.contains(q.tick())) {
                    continue;
                }
                Road r = sim.network().hasRoad(q.roadId()) ? sim.network().road(q.roadId()) : null;
                if (r != null && r.toId().equals(node)) {
                    if (mainRoads.contains(r.id())) {
                        mainQueue = Math.max(mainQueue, q.lengthM());
                    } else {
                        sideQueue = Math.max(sideQueue, q.lengthM());
                    }
                }
            }
            long green = 0;
            long empty = 0;
            long rest = 0;
            for (MeasurementLog.StageInterval s : stages.getOrDefault(node, List.of())) {
                long end = s.endTick() < 0 ? now : s.endTick();
                if (s.stage() == MeasurementLog.Stage.GREEN && s.endTick() >= 0 && window.contains(s.endTick())) {
                    green++;
                    if (s.entries() == 0) {
                        empty++;
                    }
                } else if (s.stage() == MeasurementLog.Stage.REST) {
                    rest += Math.max(0, Math.min(end, window.toTick()) - Math.max(s.startTick(), window.fromTick()));
                }
            }
            boolean signalized = sim.network().intersection(node).control() == IntersectionControl.TRAFFIC_LIGHT;
            intersections.add(new RunResult.IntersectionStats(node, signalized, ps.size(),
                    direction(ps, true, mainQueue), direction(ps, false, sideQueue), green, empty, rest));
        }
        Map<String, Long> roadCounts = new TreeMap<>();
        for (MeasurementLog.RoadEntry e : log.roadEntries()) {
            if (window.contains(e.tick())) {
                roadCounts.merge(e.roadId(), 1L, Long::sum);
            }
        }
        List<RunResult.RoadCount> roads = new ArrayList<>();
        roadCounts.forEach((id, c) -> roads.add(new RunResult.RoadCount(id, c)));
        roads.sort(Comparator.comparingLong(RunResult.RoadCount::entries).reversed().thenComparing(RunResult.RoadCount::roadId));
        List<String> top = new ArrayList<>();
        for (RunResult.RoadCount rc : roads) {
            if (rc.entries() == roads.get(0).entries()) {
                top.add(rc.roadId());
            }
        }
        List<RunResult.Accident> accidents = new ArrayList<>();
        for (TrafficEvent e : sim.events().all()) {
            if ((e.type() == EventType.ACCIDENT || e.type() == EventType.BREAKDOWN) && window.contains(e.startTick())) {
                accidents.add(new RunResult.Accident(e.id(), e.type().name(), e.cause().name(),
                        e.severity() == null ? null : e.severity().name(), e.location(), e.startTick()));
            }
        }
        List<ServiceRecords.EmergencyArrival> arrivals = new ArrayList<>();
        for (ServiceRecords.EmergencyArrival a : sim.emergencyArrivals()) {
            if (window.contains(a.arrivalTick())) {
                arrivals.add(a);
            }
        }
        List<ServiceRecords.TransitTrip> transit = new ArrayList<>();
        for (ServiceRecords.TransitTrip t : sim.transitTripRecords()) {
            if (window.contains(t.actualDeparture())) {
                transit.add(t);
            }
        }
        List<String> openRoles = window.toTick() == now ? sim.emergency().openRoles() : List.of();
        List<RunResult.Reroute> reroutes = new ArrayList<>();
        for (RerouteRecord r : sim.rerouteRecords()) {
            if (r.switched() && window.contains(r.tick())) {
                reroutes.add(new RunResult.Reroute(r.tick(), r.vehicleId(), r.trigger(), r.switchNodeId(),
                        r.decision().closure()));
            }
        }
        List<MeasurementLog.YieldStart> yields = new ArrayList<>();
        for (MeasurementLog.YieldStart y : sim.measurements().yieldStarts()) {
            if (window.contains(y.tick())) {
                yields.add(y);
            }
        }
        return new RunResult.Details(intersections, roads, top, accidents, arrivals, openRoles, transit, jams, reroutes, yields);
    }

    private static RunResult.DirectionStats direction(List<MeasurementLog.Passage> passages, boolean main, double queue) {
        long n = 0;
        double sum = 0;
        double max = Double.NaN;
        for (MeasurementLog.Passage p : passages) {
            if (p.mainAxis() == main) {
                n++;
                sum += p.approachWaitS();
                max = Double.isNaN(max) ? p.approachWaitS() : Math.max(max, p.approachWaitS());
            }
        }
        return new RunResult.DirectionStats(n, n == 0 ? Double.NaN : sum / n, max, queue);
    }

    private static void addSeriesMean(List<RunResult.Metric> out, TimeSeries ts, TimeSeries.Column c, String id, String label, long from,
                                      long to, String definition) {
        double sum = 0;
        long count = 0;
        for (double v : ts.window(c, from + 1, to + 1)) {
            if (!Double.isNaN(v)) {
                sum += v;
                count++;
            }
        }
        out.add(new RunResult.Metric(id, label, c.unit(), count == 0 ? Double.NaN : sum / count, count, definition));
    }

    private static void addSeriesMax(List<RunResult.Metric> out, TimeSeries ts, TimeSeries.Column c, String id, String label, long from,
                                     long to) {
        double max = Double.NaN;
        long count = 0;
        for (double v : ts.window(c, from + 1, to + 1)) {
            if (!Double.isNaN(v)) {
                max = Double.isNaN(max) ? v : Math.max(max, v);
                count++;
            }
        }
        out.add(new RunResult.Metric(id, label, c.unit(), max, count, "Höchstwert der Sekundenwerte im Fenster (Spitzenwert bleibt sichtbar)"));
    }
}
