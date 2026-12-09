package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.LaneRestriction;
import de.verkehrssimulation.map.CrossingType;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.traffic.SignalColor;
import de.verkehrssimulation.traffic.SignalController;
import de.verkehrssimulation.traffic.SignalPlant;

import java.util.List;
import java.util.Map;
import java.util.SortedSet;

/**
 * Konsistenter, unveränderlicher Stand nach einem vollständigen Tick. Ansicht, Messung und
 * Speicherung lesen ausschließlich Snapshots; die Ansicht bekommt sie auf dem Event Dispatch Thread.
 *
 * @param tick          vollständig simulierte Sekunden; der Stand gilt für den Zeitpunkt {@code tick}
 * @param network       das (unveränderliche) Netz dieses Standes einschließlich Revision
 * @param vehicles      alle Fahrzeuge der Flotte, sortiert nach ID, jede ID genau einmal
 * @param reservations  Fahrbeziehung → Fahrzeuge mit Freigabe (für die Kreuzungsanzeige)
 * @param recentLog     die jüngsten Protokolleinträge, älteste zuerst
 * @param environment   Wetter, Wettermodus und Umgebungshelligkeit (ab S10)
 * @param events        aktive Ereignisse und die zuletzt beendeten, nach ID (ab S10)
 */
public record SimulationSnapshot(
        long tick,
        int secondOfDay,
        int day,
        int subStepsPerSecond,
        RoadNetwork network,
        List<VehicleSnapshot> vehicles,
        Map<String, SortedSet<Integer>> reservations,
        List<LogEntry> recentLog,
        List<ParkingManager.Occupancy> parking,
        String parkingProfileLabel,
        String dayProfileLabel,
        Map<String, SignalView> signals,
        List<JamView> jams,
        EnvironmentView environment,
        List<EventView> events,
        TransitView transit,
        List<PedestrianView> pedestrians,
        List<CrossingView> crossings,
        Stats stats) {

    /**
     * Linienbetrieb (S12): Linien, Haltestellen und je Linienfahrzeug eine Kurzbeschriftung
     * „Linie · an Bord/Kapazität“ für die Karte.
     */
    public record TransitView(List<LineView> lines, List<StopView> stops, Map<Integer, String> vehicleTags) {
        public static final TransitView EMPTY = new TransitView(List.of(), List.of(), Map.of());

        public LineView line(String id) {
            for (LineView l : lines) {
                if (l.id().equals(id)) {
                    return l;
                }
            }
            return null;
        }
    }

    /**
     * Stand einer Linie. Verspätung = Istzeit − Sollzeit in Sekunden, für Ankunft und Abfahrt getrennt
     * (positiv = später); {@code recentTrips} nennt Soll- und Istzeiten der letzten Fahrten.
     */
    public record LineView(String id, String name, String modeLabel, long headwayS, List<Integer> vehicleIds, int requiredVehicles,
                           String check, long completedTrips, long unservedTrips, long departures, double averageDepartureDelayS,
                           long maxDepartureDelayS, long generatedPassengers, long boarded, long alighted, long leftBehind,
                           int onBoard, int waiting, List<String> recentTrips) {

        /** Erhalt der Summen: erzeugt = wartend + eingestiegen; eingestiegen = ausgestiegen + an Bord. */
        public boolean balanced() {
            return generatedPassengers == waiting + boarded && boarded == alighted + onBoard;
        }
    }

    /** Haltestelle bzw. Endpunkt mit Zeichenposition und Wartenden je Linie. */
    public record StopView(String id, String name, boolean tram, String roadId, double positionM, Vec2 signPosition,
                           Map<String, Integer> waitingByLine) {
        public int waiting() {
            int sum = 0;
            for (int w : waitingByLine.values()) {
                sum += w;
            }
            return sum;
        }
    }

    /** Gehende Person (S12). */
    public record PedestrianView(int id, Vec2 position, double headingRad, String stateLabel, String detail,
                                 String destination, boolean onCrossing) {
        public String label() {
            return "F" + id;
        }
    }

    /** Markierter Übergang mit Zustand für Fahrzeuge und Fußgänger (S12). */
    public record CrossingView(String id, String name, CrossingType type, String stateLabel, boolean vehiclesMayPass,
                               boolean pedestriansMayEnter, int waiting, int onCrossing, Vec2 center) {
    }

    /** Höchstzahl beendeter Ereignisse, die zusätzlich zu den aktiven im Stand stehen. */
    public static final int ENDED_EVENTS_SHOWN = 12;

    /**
     * Wetter und Umgebung für Anzeige und Auswertung.
     *
     * @param brightness Umgebungshelligkeit 0 (Nacht) bis 1 (Tag), getrennt vom Wetter
     */
    public record EnvironmentView(Weather weather, String modeLabel, double brightness) {
        public String describe() {
            return Units.format("%s (%s): Tempo × %.2f, Bremsen × %.2f, Sicht %.0f m", weather.label(), modeLabel,
                    weather.speedFactor(), weather.brakeFactor(), weather.visibilityM());
        }
    }

    /** Ein Ereignis mit Wirkungen und Stand für Karte, Liste und Detailansicht. */
    public record EventView(String id, String title, EventType type, String causeLabel, String severityLabel,
                            String location, boolean active, long startTick, long plannedEndTick, long endTick,
                            String endCondition, String effects, String status, List<Integer> vehicleIds,
                            List<LaneRestriction> restrictions, String roadId, List<String> missionLines) {

        /** Straße des Ereignisses (Unfall, Panne, Sperrung) oder {@code null}. */
        public String roadIdOrNull() {
            return roadId;
        }
    }

    /**
     * Zustand einer Lichtsignalanlage für die Anzeige.
     *
     * @param laneColors  Signalbild je Zufahrtsspur (Haltelinie)
     * @param diagnostics Modus, Betriebszustand, Begründung, Nachfrage und Sensorwerte der Anlage
     */
    public record SignalView(String intersectionId, SignalController.Status status, Map<String, SignalColor> laneColors,
                             SignalPlant.Diagnostics diagnostics) {
    }

    /**
     * Aktiver Stau für Karte und Statistik.
     *
     * @param fromM hinterster und {@code toM} vorderster Punkt der Warteschlange entlang der Straße
     */
    public record JamView(String id, String roadId, double fromM, double toM, double lengthM, int vehicles,
                          long startTick) {
    }

    /**
     * Kennzahlen des Standes. Mittelwerte ohne Stichprobe sind {@code NaN}.
     *
     * @param departureBlocked geparkte Fahrzeuge mit fälliger Abfahrt, deren Einfahrt belegt ist
     * @param awaitingParking  Fahrzeuge, die vor dem Ziel auf einen Stellplatz warten
     * @param rejectedTrips    nicht angetretene Fahrten (z. B. kein Weg)
     * @param cancelledTrips   begonnene, aber abgebrochene Fahrten (z. B. Fahrzeug entfernt)
     * @param totalJams        seit Laufbeginn erkannte Stauereignisse
     * @param peakJamLengthM   größte beobachtete Staulänge in m
     * @param reroutes         ausgeführte Stauumleitungen
     * @param laneChanges      begonnene Spurwechsel
     * @param adaptiveSignals  Anlagen, die gerade adaptiv steuern
     * @param sensorFailures   erkannte Sensorausfälle mit Ersatzprogramm (je Anlage und Ausfall einmal)
     * @param signalFailures   technische Ampelausfälle
     * @param outOfService     Fahrzeuge, die nach Unfall oder Panne außer Betrieb auf der Fahrbahn stehen
     * @param activeEvents     aktive Ereignisse (ohne Wetter)
     * @param collisionAccidents Unfälle aus erkannten Kollisionen
     * @param randomAccidents  durch den Zufallsversuch ausgelöste Unfälle
     * @param specifiedAccidents vorgegebene bzw. manuell ausgelöste Unfälle
     * @param breakdowns       Pannen
     * @param abortedTrips     durch Unfall oder Panne unterbrochene Fahrten (gesondert gezählt)
     * @param closureReroutes  Umleitungen wegen Sperrung (ohne Ersparnisschwelle)
     * @param waitingAtClosures Fahrzeuge, die vor einer Sperrung warten
     * @param randomAttempts   gültige Zufallsversuche seit Laufbeginn
     */
    public record Stats(int fleetSize, int driving, int parked, int departureBlocked, int awaitingParking,
                        long completedTrips, long rejectedTrips, long cancelledTrips,
                        double averageTravelSeconds, double averageWaitingSeconds, double averageSpeedKmh,
                        long departuresDelayed, int activeJams, int totalJams, double peakJamLengthM,
                        long reroutes, long laneChanges, int adaptiveSignals, long sensorFailures, long signalFailures,
                        int outOfService, int activeEvents, long collisionAccidents, long randomAccidents,
                        long specifiedAccidents, long breakdowns, long abortedTrips, long closureReroutes,
                        int waitingAtClosures, long randomAttempts, int activeMissions, int openRequests,
                        long emergencyArrivals, long hinderedArrivals, double averageResponseS, long prioritySwitches,
                        int yieldingVehicles, long towTransfers, long transitTripsCompleted, long transitTripsUnserved,
                        double transitAverageDelayS, long transitLeftBehind, int pedestrians, int pedestriansWaiting,
                        long crossingsCompleted, long speedingViolations, long redLightViolations, long redLightIntentions) {
    }

    /** Ereignis nach ID oder {@code null}. */
    public EventView event(String id) {
        for (EventView e : events) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        return null;
    }

    public String timeOfDayText() {
        return Units.formatTimeOfDay(secondOfDay);
    }

    /** Uhrzeit eines anderen Ticks desselben Laufs (für geplante Abfahrten). */
    public String timeOfDayAt(long otherTick) {
        return Units.formatTimeOfDay(secondOfDay + (otherTick - tick));
    }

    /** Belegung eines begrenzten Parkplatzes oder {@code null}, wenn der Ort unbegrenzt ist. */
    public ParkingManager.Occupancy parkingOf(String placeId) {
        for (ParkingManager.Occupancy o : parking) {
            if (o.placeId().equals(placeId)) {
                return o;
            }
        }
        return null;
    }

    public VehicleSnapshot vehicle(int id) {
        for (VehicleSnapshot v : vehicles) {
            if (v.id() == id) {
                return v;
            }
        }
        return null;
    }
}
