package de.verkehrssimulation.walking;

import java.util.List;

/**
 * Einfach modellierte gehende Person (S12, Abschnitt 6.9.1): stabile ID, Referenztempo 1,4 m/s, Weg als
 * Folge gerichteter Gehwegabschnitte. Querungen sind eigene Abschnitte, die erst nach Prüfung von
 * Zebrastreifen bzw. Signal betreten werden. Fußgänger sind kein Teil der Fahrgastzahlen.
 */
public final class Pedestrian {

    /** Referenztempo (m/s). */
    public static final double SPEED_MPS = 1.4;

    private final int id;
    private final boolean visitor;
    private String nodeId;
    private String destinationNodeId;
    private List<String> path = List.of();
    private int index;
    private double positionM;
    private PedestrianState state = PedestrianState.STAYING;
    private long stayUntil;
    private String detail = "";
    private double crossingStartedS = Double.NaN;
    private int crossings;
    private long walks;

    /**
     * @param visitor zusätzliche Person aus einem Zeitfenster: geht einen Weg und verlässt danach den Bereich
     */
    public Pedestrian(int id, String startNodeId, boolean visitor, long readyAt) {
        this.id = id;
        this.nodeId = startNodeId;
        this.visitor = visitor;
        this.stayUntil = readyAt;
    }

    public int id() {
        return id;
    }

    public String label() {
        return "F" + id;
    }

    public boolean visitor() {
        return visitor;
    }

    public String nodeId() {
        return nodeId;
    }

    public String destinationNodeId() {
        return destinationNodeId;
    }

    public List<String> path() {
        return path;
    }

    public int index() {
        return index;
    }

    /** Aktueller Gehwegabschnitt oder {@code null}, solange die Person steht. */
    public String currentRoadId() {
        return state == PedestrianState.STAYING || state == PedestrianState.LEFT || index >= path.size() ? null : path.get(index);
    }

    public double positionM() {
        return positionM;
    }

    public PedestrianState state() {
        return state;
    }

    public long stayUntil() {
        return stayUntil;
    }

    public String detail() {
        return detail;
    }

    public int crossings() {
        return crossings;
    }

    public long walks() {
        return walks;
    }

    public double crossingStartedS() {
        return crossingStartedS;
    }

    /** Neuer Weg zu einem erreichbaren Ziel. */
    public void startWalk(String destination, List<String> roads) {
        if (roads.isEmpty()) {
            throw new IllegalArgumentException("leerer Weg für " + label());
        }
        destinationNodeId = destination;
        path = List.copyOf(roads);
        index = 0;
        positionM = 0.0;
        state = PedestrianState.WALKING;
        detail = "";
        walks++;
    }

    public void advance(double meters) {
        positionM += meters;
    }

    /** Am Ende des aktuellen Abschnitts zum nächsten wechseln; Restweg geht verloren (einfaches Modell). */
    public void nextRoad() {
        index++;
        positionM = 0.0;
    }

    public void waitAtCrossing(String why) {
        state = PedestrianState.WAITING_AT_CROSSING;
        detail = why;
    }

    public void beginCrossing(double atSecond) {
        state = PedestrianState.CROSSING;
        detail = "";
        crossingStartedS = atSecond;
    }

    public void endCrossing() {
        state = PedestrianState.WALKING;
        crossings++;
        crossingStartedS = Double.NaN;
    }

    public void arrive(long stayUntilTick) {
        nodeId = destinationNodeId;
        state = visitor ? PedestrianState.LEFT : PedestrianState.STAYING;
        stayUntil = stayUntilTick;
        path = List.of();
        index = 0;
        positionM = 0.0;
        detail = "";
    }

    public void setDetail(String text) {
        detail = text;
    }
}
