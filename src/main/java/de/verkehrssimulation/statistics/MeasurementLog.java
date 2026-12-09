package de.verkehrssimulation.statistics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ereignisbasierte Messwerte eines Laufs (S15, Abschnitt 9.3 „Kreuzungs- und Straßenwerte“). Gespeichert werden
 * verlustfrei auswertbare Einzelereignisse mit Zeitstempel an Tickgrenzen; jedes Messfenster lässt sich daraus
 * nachträglich auszählen.
 *
 * <ul>
 *   <li>{@link Passage}: eine Kreuzungsdurchfahrt, gezählt beim vollständigen Räumen der Fahrbeziehung (Heck hat die
 *       Kreuzungsfläche verlassen). Ein Fahrzeug, das mehrere Subschritte auf der Kreuzung steht, zählt einmal.</li>
 *   <li>{@link RoadEntry}: eine tatsächliche Einfahrt in eine gerichtete Straße (Front erreicht eine Spur dieser
 *       Straße aus einer Kreuzung oder bei der Abfahrt); Spurwechsel innerhalb der Straße zählen nicht.</li>
 *   <li>{@link StageInterval}: Grünzeit einer Phase bzw. Ruhezeit einer Lichtsignalanlage mit der Zahl der in dieser
 *       Zeit eingefahrenen Fahrzeuge; eine Grünzeit ohne Einfahrt ist „leer“.</li>
 * </ul>
 */
public final class MeasurementLog {

    /**
     * Kreuzungsdurchfahrt.
     *
     * @param tick           Zeitstempel der Tickgrenze, an der die Fahrbeziehung geräumt war
     * @param entryTick      Tick, in dem die Front die Kreuzung betrat
     * @param approachRoadId Zufahrtsstraße
     * @param mainAxis       ob die Zufahrt zur Hauptachse des Knotens gehört (Vorfahrts- bzw. Hauptrichtung)
     * @param approachWaitS  verkehrsbedingte Wartezeit auf der Zufahrt seit Einfahrt in diese Straße
     */
    public record Passage(long tick, long entryTick, String intersectionId, String movementId, int vehicleId, String vehicleType,
                          String approachRoadId, boolean mainAxis, double approachWaitS) {
    }

    /** Einfahrt eines Fahrzeugs in eine gerichtete Straße. */
    public record RoadEntry(long tick, String roadId, int vehicleId) {
    }

    /** Art eines Signalintervalls. */
    public enum Stage { GREEN, REST }

    /**
     * Grün- bzw. Ruheintervall [startTick, endTick) einer Anlage; {@code endTick = -1}, solange es läuft.
     *
     * @param entries in dieser Zeit in die Kreuzung eingefahrene Fahrzeuge
     */
    public record StageInterval(String intersectionId, Stage stage, String phaseId, long startTick, long endTick, int entries) {
        public boolean empty() {
            return stage == Stage.GREEN && endTick >= 0 && entries == 0;
        }
    }

    private final List<Passage> passages = new ArrayList<>();
    private final List<RoadEntry> roadEntries = new ArrayList<>();
    private final List<StageInterval> stages = new ArrayList<>();
    private final List<AccidentAttempt> accidentAttempts = new ArrayList<>();

    /**
     * Gültiger Zufallsunfall-Versuch (Abschnitt 6.6.1) mit Wahrscheinlichkeit p und Ausgang; die Summe der p im Fenster
     * ist die erwartete Zahl der Zufallsunfälle und macht nachvollziehbar, warum in einem Lauf keiner ausgelöst wurde.
     */
    public record AccidentAttempt(long tick, String roadId, double probability, boolean triggered) {
    }

    /**
     * Beginn des Platzmachens eines Fahrzeugs für ein Einsatzfahrzeug.
     *
     * @param cause registrierte Ursache, z. B. „Rettungsgasse: nach rechts“ oder „Seitenraum“
     */
    public record YieldStart(long tick, int vehicleId, int emergencyVehicleId, String cause) {
    }

    private final List<YieldStart> yieldStarts = new ArrayList<>();

    /**
     * Rückstau einer Zufahrt am Ende einer Sekunde: lückenlose Reihe stehender Fahrzeuge (unter 0,5 m/s) ab der
     * Haltelinie, Länge von der Haltelinie bis zum Heck des letzten Fahrzeugs der Reihe (größter Wert über die Spuren).
     * Gespeichert werden nur Sekunden mit Rückstau.
     */
    public record QueueSample(long tick, String roadId, double lengthM, int vehicles) {
    }

    private final List<QueueSample> queueSamples = new ArrayList<>();

    /**
     * Modellierte Regelverletzung (S16).
     *
     * @param kind     {@code SPEEDING} oder {@code RED_LIGHT} (Profilverhalten)
     * @param location Straße bzw. Knoten
     * @param executed {@code false}: Absicht ohne Verstoß (z. B. Rotlicht-Absicht, Einfahrt erst bei Grün)
     */
    public record Violation(long tick, int vehicleId, String kind, String location, boolean executed, String detail) {
    }

    private final List<Violation> violations = new ArrayList<>();

    public void addViolation(Violation v) {
        violations.add(v);
    }

    public List<Violation> violations() {
        return java.util.Collections.unmodifiableList(violations);
    }

    public void addQueueSample(QueueSample q) {
        queueSamples.add(q);
    }

    public List<QueueSample> queueSamples() {
        return java.util.Collections.unmodifiableList(queueSamples);
    }

    public void addYieldStart(YieldStart y) {
        yieldStarts.add(y);
    }

    public List<YieldStart> yieldStarts() {
        return java.util.Collections.unmodifiableList(yieldStarts);
    }

    public void addAccidentAttempt(AccidentAttempt a) {
        accidentAttempts.add(a);
    }

    public List<AccidentAttempt> accidentAttempts() {
        return java.util.Collections.unmodifiableList(accidentAttempts);
    }

    public void addPassage(Passage p) {
        passages.add(p);
    }

    public void addRoadEntry(RoadEntry e) {
        roadEntries.add(e);
    }

    public void addStage(StageInterval s) {
        stages.add(s);
    }

    public List<Passage> passages() {
        return Collections.unmodifiableList(passages);
    }

    public List<RoadEntry> roadEntries() {
        return Collections.unmodifiableList(roadEntries);
    }

    /** Abgeschlossene Intervalle; laufende liefert der Kern zusätzlich beim Auswerten. */
    public List<StageInterval> stages() {
        return Collections.unmodifiableList(stages);
    }

    /** Kurzfassung für das Zustandsabbild (Zahl der Einträge und letzter Zeitstempel je Art). */
    public long[] summary() {
        return new long[] {passages.size(), passages.isEmpty() ? -1 : passages.get(passages.size() - 1).tick(), roadEntries.size(),
                roadEntries.isEmpty() ? -1 : roadEntries.get(roadEntries.size() - 1).tick(), stages.size(),
                stages.isEmpty() ? -1 : stages.get(stages.size() - 1).endTick(), accidentAttempts.size(),
                accidentAttempts.isEmpty() ? -1 : accidentAttempts.get(accidentAttempts.size() - 1).tick(), yieldStarts.size(), queueSamples.size(), violations.size()};
    }
}
