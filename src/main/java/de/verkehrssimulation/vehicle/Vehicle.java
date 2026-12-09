package de.verkehrssimulation.vehicle;

import de.verkehrssimulation.routing.Route;
import de.verkehrssimulation.routing.Trip;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Ein Fahrzeug der Flotte mit stabiler ID. Höchstgeschwindigkeit, Maße und Bremswerte kommen aus
 * dem {@link VehicleType}. Das Fahrzeug plant seine Route nicht selbst; der Simulationskern weist sie
 * zu und schreibt die Bewegung fort. Zustandswechsel sind nur über die Methoden dieser Klasse
 * möglich, die ihre Vorbedingungen prüfen (z. B. Abfahrt nur aus {@link VehicleState#PARKED}).
 *
 * <p>Positionsreferenz ist die <b>Front</b>: {@link #frontPositionM()} ist die Bogenlänge der Front
 * auf dem aktuellen Stück {@link #segmentId()}. Der {@link #trail()} enthält die zuletzt befahrenen
 * Stücke, solange das Heck sie noch belegt.</p>
 *
 * <p>Im Stand gehört das Fahrzeug zu einem Ort ({@link #currentPlaceId()}, kann am Kartenrand
 * {@code null} sein) und zu dessen Zugangsknoten ({@link #locationIntersectionId()}).</p>
 */
public final class Vehicle {

    /** Ein zuletzt befahrenes Stück, auf dem das Heck noch stehen kann. */
    public record TrailEntry(String segmentId, double lengthM) {
    }

    /**
     * Laufender Spurwechsel. Die Front gehört bereits zur Zielspur ({@link #segmentId()}); bis zum
     * Abschluss belegt das Fahrzeug zusätzlich das entsprechende Intervall der Ausgangsspur.
     *
     * @param mandatory {@code true}, wenn die Ausgangsspur nicht zur nächsten Straße führt
     * @param purpose   lesbarer Anlass („Abbiegespur“, „Überholen“, „Rechtsfahrgebot“)
     */
    public record LaneChange(String sourceLaneId, String targetLaneId, double durationS, double elapsedS,
                             boolean mandatory, String purpose) {
        public double fraction() {
            return Math.min(1.0, elapsedS / durationS);
        }
    }

    private final int id;
    private final VehicleType type;
    private final DrivingProfile profile;
    private VehicleState state = VehicleState.PARKED;

    private String homePlaceId;
    private String workPlaceId;
    private String currentPlaceId;
    private String locationIntersectionId;
    private long readyAtTick;

    private Trip trip;
    private Route route;
    private int routeIndex;

    private String segmentId;
    private double frontPositionM;
    private double speedMps;
    private double accelerationMps2;
    private boolean emergencyBraking;
    private final Deque<TrailEntry> trail = new ArrayDeque<>();

    private WaitReason waitReason = WaitReason.NONE;
    private String waitDetail = "";
    private long entryRequestOrder = -1;
    private double standstillAtLineS;
    private LaneChange laneChange;
    private double laneChangeCooldownS;
    private long laneChangeRequestOrder = -1;
    private int laneChangeCount;
    private String awaitingParkingPlaceId;
    private long awaitingParkingSince = -1;

    private EmergencyStatus emergencyStatus;
    private String missionEventId;
    private boolean signalActive;
    private boolean hornActive = true;
    private double lateralOffsetM;
    private double lateralTargetM;
    private int yieldingForId = -1;
    private String yieldNote = "";
    private String sceneLaneId;
    private double sceneFrontM;

    private String incidentEventId;
    private boolean stopRequested;
    private boolean stopWithEmergencyBrake;
    private long outOfServiceSince = -1;
    private int abortedTrips;

    private long departureTick = -1;
    private long arrivalTick = -1;
    private double tripWaitingSeconds;
    private double tripDistanceM;
    private int completedTrips;

    public Vehicle(int id, VehicleType type, DrivingProfile profile, String startPlaceId, String startIntersectionId) {
        if (id <= 0) {
            throw new IllegalArgumentException("Fahrzeug-IDs beginnen bei 1.");
        }
        this.id = id;
        this.type = type;
        this.profile = profile;
        this.currentPlaceId = startPlaceId;
        this.homePlaceId = startPlaceId;
        this.locationIntersectionId = startIntersectionId;
        this.emergencyStatus = type.isEmergencyType() ? EmergencyStatus.FREE : null;
    }

    // ----- Stammdaten ------------------------------------------------------------------------

    public void setAnchors(String home, String work) {
        this.homePlaceId = home;
        this.workPlaceId = work;
    }

    // ----- Zustandswechsel ---------------------------------------------------------------

    /** Weist die nächste Fahrt mit ihrer geprüften Route zu. Nur im Stand möglich. */
    public void assignTrip(Trip newTrip, Route newRoute) {
        if (state != VehicleState.PARKED) {
            throw new IllegalStateException(label() + " fährt bereits; eine neue Fahrt kann erst nach Ankunft zugewiesen werden.");
        }
        this.trip = newTrip;
        this.route = newRoute;
        this.routeIndex = 0;
        this.departureTick = -1;
        this.arrivalTick = -1;
        this.tripWaitingSeconds = 0.0;
        this.tripDistanceM = 0.0;
        this.waitReason = WaitReason.NONE;
        this.waitDetail = "";
    }

    /**
     * Ersetzt während der Fahrt die Route ab der aktuellen Straße (Umleitung, Ersatzparkplatz).
     * Die neue Route muss mit der Straße beginnen, auf deren Spur die Front gerade steht.
     */
    public void replaceRoute(Trip newTrip, Route newRoute) {
        if (state != VehicleState.DRIVING || !newRoute.roadId(0).equals(currentRoadId())) {
            throw new IllegalStateException(label() + ": neue Route muss auf der aktuellen Straße " + currentRoadId() + " beginnen.");
        }
        this.trip = newTrip;
        this.route = newRoute;
        this.routeIndex = 0;
    }

    /**
     * Nur bei einer übernommenen Kartenänderung (S13): Frontposition auf die neue Länge desselben Stücks
     * übertragen und – falls die alte Route entfernte Straßen enthielt – die neu berechnete Route setzen.
     */
    public void adjustAfterMapChange(double newFrontPositionM, Route newRoute, int newRouteIndex) {
        this.frontPositionM = newFrontPositionM;
        if (newRoute != null) {
            this.route = newRoute;
            this.routeIndex = newRouteIndex;
        }
    }

    /** Fährt auf das erste Stück der Route ein; die Front steht bei {@code frontPosition}. */
    public void depart(String firstSegmentId, double frontPosition, long tick) {
        if (state != VehicleState.PARKED || route == null) {
            throw new IllegalStateException(label() + " kann nicht abfahren (Zustand " + state + ").");
        }
        this.state = VehicleState.DRIVING;
        this.segmentId = firstSegmentId;
        this.frontPositionM = frontPosition;
        this.speedMps = 0.0;
        this.accelerationMps2 = 0.0;
        this.trail.clear();
        this.departureTick = tick;
        this.currentPlaceId = null;
        this.locationIntersectionId = null;
        this.entryRequestOrder = -1;
    }

    /**
     * Beendet die Fahrt: Fahrflächen sind geräumt, das Fahrzeug steht am Ort {@code placeId}
     * (oder am Knoten, falls kein Ort) und darf frühestens bei {@code readyAt} wieder abfahren.
     */
    public void park(String placeId, String intersectionId, long tick, long readyAt) {
        if (state != VehicleState.DRIVING) {
            throw new IllegalStateException(label() + " ist nicht unterwegs.");
        }
        this.state = VehicleState.PARKED;
        this.arrivalTick = tick;
        this.readyAtTick = readyAt;
        this.currentPlaceId = placeId;
        this.locationIntersectionId = intersectionId;
        this.segmentId = null;
        this.speedMps = 0.0;
        this.accelerationMps2 = 0.0;
        this.trail.clear();
        this.completedTrips++;
        this.waitReason = WaitReason.NONE;
        this.waitDetail = "";
        this.entryRequestOrder = -1;
        this.awaitingParkingPlaceId = null;
        this.awaitingParkingSince = -1;
        this.laneChange = null;
        this.laneChangeRequestOrder = -1;
    }

    /** Ein im Stand geplanter, aber nicht angetretener Auftrag wird verworfen (z. B. Route ungültig). */
    public void clearTrip() {
        if (state != VehicleState.PARKED) {
            throw new IllegalStateException(label() + ": Fahrt kann während der Fahrt nicht verworfen werden.");
        }
        this.trip = null;
        this.route = null;
        this.routeIndex = 0;
    }

    public void setReadyAt(long tick) {
        this.readyAtTick = tick;
    }

    // ----- Unfall und Panne (S10) -----------------------------------------------------------

    /**
     * Ein Ereignis betrifft dieses fahrende Fahrzeug: Es bremst bis zum Stillstand (Panne mit
     * Betriebsbremsung, Unfall mit Notbremsung) und wird dann außer Betrieb gesetzt.
     */
    public void requestStop(String eventId, boolean emergency) {
        requireDriving();
        if (incidentEventId != null) {
            throw new IllegalStateException(label() + " ist bereits von " + incidentEventId + " betroffen.");
        }
        this.incidentEventId = eventId;
        this.stopRequested = true;
        this.stopWithEmergencyBrake = emergency;
    }

    /** Stillstand nach Unfall oder Panne: Die laufende Fahrt ist unterbrochen, die Fläche bleibt belegt. */
    public void putOutOfService(String eventId, long tick) {
        requireDriving();
        if (incidentEventId != null && !incidentEventId.equals(eventId)) {
            throw new IllegalStateException(label() + " ist bereits von " + incidentEventId + " betroffen.");
        }
        this.incidentEventId = eventId;
        this.state = VehicleState.OUT_OF_SERVICE;
        this.stopRequested = false;
        this.outOfServiceSince = tick;
        this.speedMps = 0.0;
        this.accelerationMps2 = 0.0;
        this.emergencyBraking = false;
        this.laneChange = null;
        this.laneChangeRequestOrder = -1;
        this.entryRequestOrder = -1;
        this.awaitingParkingPlaceId = null;
        this.awaitingParkingSince = -1;
        this.waitReason = WaitReason.INCIDENT;
        this.waitDetail = "außer Betrieb (" + eventId + ")";
    }

    /**
     * Abschluss des Räumauftrags: Das Fahrzeug wird im Zustand „außer Betrieb“ an einen Stellplatz
     * überführt und steht dort wieder bereit. Die abgebrochene Fahrt wird gesondert gezählt.
     */
    public void transferAfterIncident(String placeId, String intersectionId, long tick) {
        if (state != VehicleState.OUT_OF_SERVICE && state != VehicleState.TOWED) {
            throw new IllegalStateException(label() + " ist nicht außer Betrieb.");
        }
        this.state = VehicleState.PARKED;
        this.abortedTrips++;
        this.arrivalTick = tick;
        this.readyAtTick = tick;
        this.currentPlaceId = placeId;
        this.locationIntersectionId = intersectionId;
        this.segmentId = null;
        this.trail.clear();
        this.trip = null;
        this.route = null;
        this.routeIndex = 0;
        this.incidentEventId = null;
        this.outOfServiceSince = -1;
        this.waitReason = WaitReason.NONE;
        this.waitDetail = "";
    }

    /** Räumen abgeschlossen: Das Fahrzeug verlässt die Fahrbahn auf dem Abschleppwagen (ab S11). */
    public void loadForTow() {
        if (state != VehicleState.OUT_OF_SERVICE) {
            throw new IllegalStateException(label() + " ist nicht außer Betrieb.");
        }
        this.state = VehicleState.TOWED;
        this.segmentId = null;
        this.trail.clear();
        this.speedMps = 0.0;
        this.waitDetail = "auf dem Abschleppwagen";
    }

    public String incidentEventId() {
        return incidentEventId;
    }

    // ----- Einsatzfahrzeuge (S11) ----------------------------------------------------------

    private void requireEmergency() {
        if (emergencyStatus == null) {
            throw new IllegalStateException(label() + " ist kein Einsatzfahrzeug.");
        }
    }

    /** Zuteilung zu einem Einsatz: Das Fahrzeug ist bis zur Freigabe der Stelle gebunden. */
    public void assignMission(String eventId) {
        requireEmergency();
        if (emergencyStatus != EmergencyStatus.FREE || state != VehicleState.PARKED) {
            throw new IllegalStateException(label() + " ist nicht frei (" + emergencyStatus.label() + ").");
        }
        this.missionEventId = eventId;
        this.emergencyStatus = EmergencyStatus.ASSIGNED;
    }

    public void setEmergencyStatus(EmergencyStatus status) {
        requireEmergency();
        this.emergencyStatus = status;
        this.signalActive = status == EmergencyStatus.EN_ROUTE || status == EmergencyStatus.ASSIGNED;
        if (status == EmergencyStatus.FREE) {
            this.missionEventId = null;
        }
    }

    /** Ankunft am Anfahrtspunkt: Das Fahrzeug stellt sich an der Einsatzstelle ab und verlässt die offene Spur. */
    public void parkAtScene(long tick) {
        requireDriving();
        this.sceneLaneId = segmentId;
        this.sceneFrontM = frontPositionM;
        this.state = VehicleState.ON_SCENE;
        this.emergencyStatus = EmergencyStatus.ON_SCENE;
        this.signalActive = false;
        this.speedMps = 0.0;
        this.accelerationMps2 = 0.0;
        this.emergencyBraking = false;
        this.laneChange = null;
        this.laneChangeRequestOrder = -1;
        this.entryRequestOrder = -1;
        this.lateralOffsetM = 0.0;
        this.lateralTargetM = 0.0;
        this.trail.clear();
        this.arrivalTick = tick;
        this.waitReason = WaitReason.INCIDENT;
        this.waitDetail = "im Einsatz an der Stelle " + missionEventId;
    }

    /** Nach der Freigabe: fährt von der Einsatzstelle auf der Spur {@code laneId} bei {@code frontM} zur Wache. */
    public void leaveScene(Trip newTrip, Route newRoute, String laneId, double frontM, long tick) {
        if (state != VehicleState.ON_SCENE) {
            throw new IllegalStateException(label() + " steht nicht an einer Einsatzstelle.");
        }
        this.state = VehicleState.DRIVING;
        this.emergencyStatus = EmergencyStatus.RETURNING;
        this.signalActive = false;
        this.trip = newTrip;
        this.route = newRoute;
        this.routeIndex = 0;
        this.segmentId = laneId;
        this.frontPositionM = frontM;
        this.speedMps = 0.0;
        this.departureTick = tick;
        this.tripWaitingSeconds = 0.0;
        this.tripDistanceM = 0.0;
        this.waitReason = WaitReason.NONE;
        this.waitDetail = "";
        this.sceneLaneId = null;
    }

    /** Rückkehr ohne befahrbaren Weg (Ausnahme): direkt an die Wache gesetzt. */
    public void returnDirectly(String placeId, String intersectionId, long tick) {
        if (state != VehicleState.ON_SCENE && state != VehicleState.DRIVING) {
            throw new IllegalStateException(label() + " ist weder vor Ort noch unterwegs.");
        }
        this.state = VehicleState.PARKED;
        this.currentPlaceId = placeId;
        this.locationIntersectionId = intersectionId;
        this.segmentId = null;
        this.trail.clear();
        this.speedMps = 0.0;
        this.trip = null;
        this.route = null;
        this.sceneLaneId = null;
        this.arrivalTick = tick;
        this.readyAtTick = tick;
        this.waitReason = WaitReason.NONE;
        this.waitDetail = "";
        this.emergencyStatus = EmergencyStatus.FREE;
        this.signalActive = false;
        this.missionEventId = null;
    }

    public EmergencyStatus emergencyStatus() {
        return emergencyStatus;
    }

    public String missionEventId() {
        return missionEventId;
    }

    /** Blaulicht und – sofern eingeschaltet – Martinshorn auf Anfahrt. */
    public boolean signalActive() {
        return signalActive;
    }

    public boolean hornActive() {
        return hornActive;
    }

    public void setHornActive(boolean active) {
        requireEmergency();
        this.hornActive = active;
    }

    public String sceneLaneId() {
        return sceneLaneId;
    }

    public double sceneFrontM() {
        return sceneFrontM;
    }

    // ----- Platz machen (S11) ----------------------------------------------------------------

    /** Seitlicher Versatz in der Spur in m, positiv nach rechts (Fahrtrichtung). */
    public double lateralOffsetM() {
        return lateralOffsetM;
    }

    public double lateralTargetM() {
        return lateralTargetM;
    }

    public void setLateralTarget(double target) {
        this.lateralTargetM = target;
    }

    /** Bewegt den seitlichen Versatz mit höchstens {@code rate} m/s auf das Ziel zu. */
    public void stepLateral(double dt, double rate) {
        double delta = lateralTargetM - lateralOffsetM;
        double max = rate * dt;
        lateralOffsetM = Math.abs(delta) <= max ? lateralTargetM : lateralOffsetM + Math.signum(delta) * max;
    }

    /** Beginnt bzw. aktualisiert das Platzmachen für das Einsatzfahrzeug {@code emergencyId}. */
    public void yieldTo(int emergencyId, double target, String note) {
        this.yieldingForId = emergencyId;
        this.lateralTargetM = target;
        this.yieldNote = note;
    }

    /** Beendet das Platzmachen; der Rückweg in die Spurmitte folgt über {@link #stepLateral}. */
    public void endYield() {
        this.yieldingForId = -1;
        this.lateralTargetM = 0.0;
        this.yieldNote = "";
    }

    public int yieldingForId() {
        return yieldingForId;
    }

    public boolean isYielding() {
        return yieldingForId > 0;
    }

    public String yieldNote() {
        return yieldNote;
    }

    public boolean stopRequested() {
        return stopRequested;
    }

    public boolean stopWithEmergencyBrake() {
        return stopWithEmergencyBrake;
    }

    public long outOfServiceSince() {
        return outOfServiceSince;
    }

    public int abortedTrips() {
        return abortedTrips;
    }

    public void awaitParking(String placeId, long sinceTick) {
        this.awaitingParkingPlaceId = placeId;
        this.awaitingParkingSince = sinceTick;
    }

    // ----- Bewegung (nur vom Simulationskern aufgerufen) ----------------------------------

    /** Übernimmt das Ergebnis eines Subschritts auf demselben Stück. */
    public void moveWithinSegment(double newFrontPosition, double newSpeed, double appliedAcceleration, double distance) {
        requireDriving();
        this.frontPositionM = newFrontPosition;
        this.speedMps = newSpeed;
        this.accelerationMps2 = appliedAcceleration;
        this.tripDistanceM += distance;
    }

    /**
     * Wechselt die Front auf das nächste Stück. Das verlassene Stück wird in den Trail übernommen;
     * {@code enteredNextRoad} erhöht den Routenindex, wenn eine neue Straße beginnt.
     */
    public void enterSegment(String nextSegmentId, double positionOnNext, double previousLengthM, boolean enteredNextRoad) {
        requireDriving();
        trail.addFirst(new TrailEntry(segmentId, previousLengthM));
        if (laneChange != null) {
            // Verlässt das Fahrzeug die Zielspur, ist der seitliche Versatz abgeschlossen.
            laneChange = null;
        }
        this.segmentId = nextSegmentId;
        this.frontPositionM = positionOnNext;
        this.standstillAtLineS = 0.0;
        if (enteredNextRoad) {
            if (routeIndex + 1 >= route.size()) {
                throw new IllegalStateException(label() + " würde das Routenende überschreiten.");
            }
            routeIndex++;
        }
        this.entryRequestOrder = -1;
    }

    /** Entfernt Trail-Einträge, die das Heck vollständig geräumt hat. */
    public void trimTrail() {
        double remaining = type.lengthM() - frontPositionM;
        List<TrailEntry> keep = new ArrayList<>();
        for (TrailEntry entry : trail) {
            if (remaining <= 0.0) {
                break;
            }
            keep.add(entry);
            remaining -= entry.lengthM();
        }
        trail.clear();
        trail.addAll(keep);
    }

    /**
     * Beginnt einen Spurwechsel auf die Nachbarspur derselben Straße. Das Heck muss vollständig auf
     * der Ausgangsspur stehen; die Front wird auf die Zielspur übertragen.
     */
    public void beginLaneChange(String targetLaneId, double frontOnTarget, double durationS, boolean mandatory,
                                String purpose) {
        requireDriving();
        if (laneChange != null) {
            throw new IllegalStateException(label() + " wechselt bereits die Spur.");
        }
        if (!trail.isEmpty()) {
            throw new IllegalStateException(label() + ": Spurwechsel erst, wenn das Heck die Kreuzung verlassen hat.");
        }
        if (!(durationS > 0.0)) {
            throw new IllegalArgumentException("Dauer eines Spurwechsels muss positiv sein.");
        }
        this.laneChange = new LaneChange(segmentId, targetLaneId, durationS, 0.0, mandatory, purpose);
        this.segmentId = targetLaneId;
        this.frontPositionM = frontOnTarget;
        this.standstillAtLineS = 0.0;
        this.entryRequestOrder = -1;
        this.laneChangeRequestOrder = -1;
        this.laneChangeCount++;
    }

    /** Schreibt den seitlichen Versatz fort; liefert {@code true}, wenn der Wechsel abgeschlossen ist. */
    public boolean advanceLaneChange(double dt, double cooldownS) {
        if (laneChange == null) {
            laneChangeCooldownS = Math.max(0.0, laneChangeCooldownS - dt);
            return false;
        }
        double elapsed = laneChange.elapsedS() + dt;
        if (elapsed >= laneChange.durationS() - 1e-9) {
            laneChange = null;
            laneChangeCooldownS = cooldownS;
            return true;
        }
        laneChange = new LaneChange(laneChange.sourceLaneId(), laneChange.targetLaneId(), laneChange.durationS(),
                elapsed, laneChange.mandatory(), laneChange.purpose());
        return false;
    }

    public void setLaneChangeRequestOrder(long order) {
        this.laneChangeRequestOrder = order;
    }

    public LaneChange laneChange() {
        return laneChange;
    }

    public double laneChangeCooldownS() {
        return laneChangeCooldownS;
    }

    public long laneChangeRequestOrder() {
        return laneChangeRequestOrder;
    }

    public int laneChangeCount() {
        return laneChangeCount;
    }

    public void setWait(WaitReason reason, String detail) {
        this.waitReason = reason;
        this.waitDetail = detail == null ? "" : detail;
    }

    public void addWaitingSeconds(double seconds) {
        this.tripWaitingSeconds += seconds;
    }

    public void setEmergencyBraking(boolean active) {
        this.emergencyBraking = active;
    }

    public void setEntryRequestOrder(long order) {
        this.entryRequestOrder = order;
    }

    /** Zählt ununterbrochenen Stillstand der Front unmittelbar vor einer Haltelinie (Stoppschild). */
    public void updateStandstillAtLine(boolean standingAtLine, double dt) {
        this.standstillAtLineS = standingAtLine ? standstillAtLineS + dt : 0.0;
    }

    public double standstillAtLineS() {
        return standstillAtLineS;
    }

    private void requireDriving() {
        if (state != VehicleState.DRIVING) {
            throw new IllegalStateException(label() + " ist nicht auf der Fahrbahn.");
        }
    }

    // ----- Lesezugriff ---------------------------------------------------------------------

    public int id() {
        return id;
    }

    public String label() {
        return "V" + id;
    }

    public VehicleType type() {
        return type;
    }

    public DrivingProfile profile() {
        return profile;
    }

    public VehicleState state() {
        return state;
    }

    public String homePlaceId() {
        return homePlaceId;
    }

    public String workPlaceId() {
        return workPlaceId;
    }

    /** Ort, an dem das Fahrzeug steht; {@code null} während der Fahrt oder am Kartenrand ohne Ort. */
    public String currentPlaceId() {
        return currentPlaceId;
    }

    /** Knoten, an dem das Fahrzeug steht; {@code null} während der Fahrt. */
    public String locationIntersectionId() {
        return locationIntersectionId;
    }

    /** Frühester Tick der nächsten Abfahrt (Ankunft + Mindestaufenthalt). */
    public long readyAtTick() {
        return readyAtTick;
    }

    public Trip trip() {
        return trip;
    }

    public Route route() {
        return route;
    }

    public int routeIndex() {
        return routeIndex;
    }

    public String currentRoadId() {
        return route == null ? null : route.roadId(routeIndex);
    }

    public String segmentId() {
        return segmentId;
    }

    public double frontPositionM() {
        return frontPositionM;
    }

    public double speedMps() {
        return speedMps;
    }

    public double accelerationMps2() {
        return accelerationMps2;
    }

    public boolean emergencyBraking() {
        return emergencyBraking;
    }

    public List<TrailEntry> trail() {
        return List.copyOf(trail);
    }

    public WaitReason waitReason() {
        return waitReason;
    }

    public String waitDetail() {
        return waitDetail;
    }

    public long entryRequestOrder() {
        return entryRequestOrder;
    }

    /** Ort, für den das Fahrzeug vor der Einfahrt auf einen Stellplatz wartet, sonst {@code null}. */
    public String awaitingParkingPlaceId() {
        return awaitingParkingPlaceId;
    }

    public long awaitingParkingSince() {
        return awaitingParkingSince;
    }

    public long departureTick() {
        return departureTick;
    }

    public long arrivalTick() {
        return arrivalTick;
    }

    public double tripWaitingSeconds() {
        return tripWaitingSeconds;
    }

    public double tripDistanceM() {
        return tripDistanceM;
    }

    public int completedTrips() {
        return completedTrips;
    }

    @Override
    public String toString() {
        return label() + " (" + type.label() + ", " + state.label() + ")";
    }
}
