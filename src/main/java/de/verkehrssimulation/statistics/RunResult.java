package de.verkehrssimulation.statistics;

import java.util.List;
import java.util.Map;

/**
 * Ausgewertetes Ergebnis eines Laufs (S14/S15, Abschnitte 8.3 und 9): Szenario- und Kartenkennung mit Revision, wirksame
 * Startparameter, Fingerabdruck der Ausgangslage, Ampelmodus je Kreuzung, Startwert, Messfenster, Einheiten und
 * Messdefinitionen je Kennzahl samt Stichprobengröße, Einzelwerte der Fahrten, offene und abgebrochene Fälle,
 * Kreuzungs-, Straßen-, Unfall-, Einsatz- und Linienwerte sowie die Zeitreihen. Die Ergebnisansicht kann ein
 * gespeichertes Ergebnis anzeigen, ohne erneut zu simulieren.
 *
 * @param note freier Hinweis (z. B. „gesamter Lauf ohne Aufwärmzeit“) oder {@code null}
 */
public record RunResult(Run run, Window window, List<Metric> metrics, Samples samples, Details details, List<Series> series,
                        String note) {

    public RunResult {
        if (run == null || window == null || samples == null || details == null) {
            throw new IllegalArgumentException("Ergebnis: Lauf, Messfenster, Stichproben und Einzelwerte sind Pflicht.");
        }
        metrics = List.copyOf(metrics);
        series = List.copyOf(series);
    }

    /**
     * Wirksame Startparameter des Laufs.
     *
     * @param description      Beschreibung des Szenarios (Fahrtenplan, Störungsmodus, Startzustand)
     * @param startFingerprint SHA-256 der Ausgangslage ohne Ampelmodus; gleich für beide Läufe eines Vergleichspaares
     * @param signalModes      Ampelmodus je Lichtsignalanlage ({@code FIXED} oder {@code ADAPTIVE}) zum Messende
     * @param parkingProfile   {@code UNLIMITED} oder {@code LIMITED}
     * @param weather          Wetter zum Messende ({@code CLEAR}, {@code RAIN}, {@code SNOW}, {@code ICE}, {@code FOG})
     * @param weatherMode      Wettermodus des Szenarios ({@code MANUAL}, {@code RANDOM}, {@code PLAN})
     * @param randomAccidents  ob Zufallsunfälle ausgelöst werden können
     * @param accidentDraws    Herkunft der Zufallswerte ({@code STREAM} oder {@code PREPARED})
     * @param focusIntersection Vergleichskreuzung für die Richtungswerte
     */
    public record Run(String scenarioId, String scenarioName, String description, String startFingerprint, String mapId,
                      int mapRevision, long seed, String startTimeOfDay, int subStepsPerSecond, String dayProfile,
                      String parkingProfile, int rerouteThresholdS, int fleetSize, Map<String, String> signalModes, String weather,
                      String weatherMode, boolean randomAccidents, String accidentDraws, String focusIntersection, String program,
                      String savedAt) {
        public Run {
            signalModes = Map.copyOf(signalModes);
            if (mapRevision < 1 || subStepsPerSecond < 1 || fleetSize < 0) {
                throw new IllegalArgumentException("Ergebnis: ungültige Laufangaben (Revision, Subschritte, Flotte).");
            }
        }

        /** Einheitlicher Ampelmodus aller Anlagen ({@code FIXED}/{@code ADAPTIVE}), {@code MIXED} oder {@code NONE}. */
        public String uniformSignalMode() {
            if (signalModes.isEmpty()) {
                return "NONE";
            }
            java.util.Set<String> modes = new java.util.TreeSet<>(signalModes.values());
            return modes.size() == 1 ? modes.iterator().next() : "MIXED";
        }
    }

    /**
     * Halboffenes Messfenster [fromTick, toTick) in Ticks seit Laufbeginn, mit Uhrzeiten.
     *
     * @param rule Zuordnungsregel als Text (welche Ereignisse und Fahrten zum Fenster zählen)
     */
    public record Window(long fromTick, long toTick, String from, String to, String rule) {
        public Window {
            if (fromTick < 0 || toTick <= fromTick) {
                throw new IllegalArgumentException("Messfenster [" + fromTick + ", " + toTick + ") ist leer oder negativ.");
            }
        }

        public long seconds() {
            return toTick - fromTick;
        }

        /** Ob ein Zeitstempel (Tickgrenze) im Fenster liegt; ein Ereignis genau zur Endzeit gehört zum nächsten Fenster. */
        public boolean contains(long tick) {
            return tick >= fromTick && tick < toTick;
        }
    }

    /**
     * Kennzahl mit Einheit und Definition.
     *
     * @param value      Wert oder {@code NaN}, wenn keine Stichprobe vorliegt (wird nie als 0 angezeigt)
     * @param sampleSize Zahl der eingegangenen Fälle bzw. Sekunden
     */
    public record Metric(String id, String label, String unit, double value, long sampleSize, String definition) {
        public Metric {
            if (sampleSize < 0) {
                throw new IllegalArgumentException("Kennzahl " + id + ": negative Stichprobengröße.");
            }
        }
    }

    /**
     * Einzelfälle des Fensters.
     *
     * @param completed Hauptstichprobe: Beginn und Ankunft im Fenster
     * @param warmup    abgeschlossene Fahrten, die vor dem Fenster begannen (nicht in den Mittelwerten)
     * @param open      zum Messende laufende Fahrten
     * @param cancelled im Fenster abgebrochene Fahrten
     */
    public record Samples(List<TripStatistics.TripRecord> completed, int warmup, List<OpenTrip> open,
                          List<TripStatistics.CancelRecord> cancelled) {
        public Samples {
            completed = List.copyOf(completed);
            open = List.copyOf(open);
            cancelled = List.copyOf(cancelled);
        }
    }

    /** Laufende Fahrt zum Messende. */
    public record OpenTrip(String tripId, int vehicleId, long departureTick) {
    }

    /**
     * Einzelwerte des Fensters (S15).
     *
     * @param intersections     Durchfahrten und Richtungswerte je Knoten (alle Knoten der Karte, auch ohne Durchfahrt)
     * @param roads             Einfahrten je gerichteter Straße, absteigend
     * @param mostUsedRoads     meistbefahrene Straße(n) – bei Gleichstand alle
     * @param accidents         Unfälle und Pannen mit Beginn im Fenster
     * @param emergencyArrivals Ankünfte am Anfahrtspunkt im Fenster
     * @param openEmergencyRoles zum Messende offene Einsatzarten (Ereignis: Einsatzart – Grund)
     * @param transitTrips      Linienfahrten mit Abfahrt am Endpunkt im Fenster
     * @param jams              Staus, die das Fenster überlappen
     * @param reroutes          zugewiesene Umleitungen im Fenster (Stau oder Sperrung) mit Auslöser und Wechselknoten
     * @param yields            Beginn des Platzmachens für ein Einsatzfahrzeug im Fenster mit registrierter Ursache
     */
    public record Details(List<IntersectionStats> intersections, List<RoadCount> roads, List<String> mostUsedRoads,
                          List<Accident> accidents, List<ServiceRecords.EmergencyArrival> emergencyArrivals,
                          List<String> openEmergencyRoles, List<ServiceRecords.TransitTrip> transitTrips, List<Jam> jams,
                          List<Reroute> reroutes, List<MeasurementLog.YieldStart> yields) {
        public Details {
            reroutes = List.copyOf(reroutes);
            yields = List.copyOf(yields);
            intersections = List.copyOf(intersections);
            roads = List.copyOf(roads);
            mostUsedRoads = List.copyOf(mostUsedRoads);
            accidents = List.copyOf(accidents);
            emergencyArrivals = List.copyOf(emergencyArrivals);
            openEmergencyRoles = List.copyOf(openEmergencyRoles);
            transitTrips = List.copyOf(transitTrips);
            jams = List.copyOf(jams);
        }

        public IntersectionStats intersection(String id) {
            for (IntersectionStats s : intersections) {
                if (s.intersectionId().equals(id)) {
                    return s;
                }
            }
            return null;
        }
    }

    /**
     * Zugewiesene Umleitung.
     *
     * @param closure {@code true} bei Umleitung wegen Sperrung (ohne Ersparnisschwelle), sonst wegen Stau
     */
    public record Reroute(long tick, int vehicleId, String trigger, String switchNodeId, boolean closure) {
    }

    /**
     * Werte eines Knotens im Fenster.
     *
     * @param main         Zufahrten der Hauptachse
     * @param side         übrige Zufahrten (Nebenrichtung)
     * @param greenPhases  abgeschlossene Grünzeiten im Fenster (nur Lichtsignalanlagen)
     * @param emptyGreenPhases Grünzeiten ohne eine einzige Einfahrt
     * @param restSeconds  Sekunden in Alles-Rot-Ruhe (adaptive Steuerung ohne Anforderung)
     */
    public record IntersectionStats(String intersectionId, boolean signalized, long passages, DirectionStats main,
                                    DirectionStats side, long greenPhases, long emptyGreenPhases, long restSeconds) {
    }

    /**
     * Werte einer Richtung.
     *
     * @param meanWaitS Mittel der Wartezeit auf der Zufahrt je Durchfahrt oder {@code NaN}
     * @param maxQueueM größte Spitzenlänge der Staus auf diesen Zufahrten, die das Fenster überlappen (0 = kein Stau)
     */
    public record DirectionStats(long passages, double meanWaitS, double maxWaitS, double maxQueueM) {
    }

    /** Einfahrten in eine gerichtete Straße. */
    public record RoadCount(String roadId, long entries) {
    }

    /** Unfall bzw. Panne. */
    public record Accident(String eventId, String type, String cause, String severity, String location, long startTick) {
    }

    /** Stau mit Beginn, Ende (−1 = am Messende aktiv) und Spitzenlänge. */
    public record Jam(String id, String roadId, long startTick, long endTick, double peakLengthM) {
    }

    /**
     * Zeitreihe je vollendeter Sekunde; Wert i hat den Zeitstempel {@code firstTick + i} und beschreibt die Sekunde
     * davor. Fehlende Werte sind {@code NaN}.
     */
    public record Series(String id, String label, String unit, long firstTick, List<Double> values) {
        public Series {
            values = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values));
        }
    }

    /** Kennzahl nach ID oder {@code null}. */
    public Metric metric(String id) {
        for (Metric m : metrics) {
            if (m.id().equals(id)) {
                return m;
            }
        }
        return null;
    }

    /** Zeitreihe nach ID oder {@code null}. */
    public Series series(String id) {
        for (Series s : series) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        return null;
    }
}
