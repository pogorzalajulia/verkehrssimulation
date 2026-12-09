package de.verkehrssimulation.editor;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Bedienzustand des Karteneditors ohne Swing (S13): gewähltes Werkzeug, Einstellungen und angefangene
 * Verbindungen. Die Ansicht meldet Klicks mit Weltposition und getroffenem Knoten bzw. getroffener Straße;
 * die Sitzung führt die passende Bearbeitung am {@link MapDraft} aus und liefert eine Rückmeldung. Fehler
 * verändern den Entwurf nicht und nennen das betroffene Objekt.
 */
public final class EditSession {

    /** Werkzeuge des Editors. */
    public enum Tool {
        NODE("Knoten setzen"),
        STRAIGHT("Gerade verbinden"),
        CURVE("Kurve verbinden"),
        PLACE("Ziel setzen"),
        LANES("Spuren ändern"),
        CONTROL("Regelung setzen"),
        DELETE("Löschen");

        private final String label;

        Tool(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Rückmeldung eines Klicks: Text, Fehler ja/nein und betroffenes Objekt (für die Markierung). */
    public record Feedback(String text, boolean error, String objectId) {
    }

    private MapDraft draft;
    private Tool tool = Tool.STRAIGHT;
    private boolean grid = true;
    private RoadClass roadClass = RoadClass.RESIDENTIAL;
    private int lanesForward = 1;
    private int lanesBackward = 1;
    private IntersectionControl control = IntersectionControl.RIGHT_BEFORE_LEFT;
    private PlaceKind placeKind = PlaceKind.HOME;
    private String placeName = "";
    private int placeCapacity = 0;
    private boolean bothDirections = true;
    private String startNode;
    private Vec2 controlPoint;
    private Feedback last = new Feedback("Werkzeug wählen und in die Karte klicken.", false, null);

    public EditSession(RoadNetwork base) {
        this.draft = MapDraft.of(base);
    }

    public MapDraft draft() {
        return draft;
    }

    /** Neuer Entwurf auf Grundlage der übergebenen (z. B. gerade übernommenen) Revision. */
    public void reset(RoadNetwork base) {
        draft = MapDraft.of(base);
        cancelPending();
        last = new Feedback("Neuer Entwurf auf Revision " + base.revision() + ".", false, null);
    }

    public void cancelPending() {
        startNode = null;
        controlPoint = null;
    }

    // ----- Einstellungen ----------------------------------------------------------------------

    public Tool tool() {
        return tool;
    }

    public void setTool(Tool value) {
        tool = Objects.requireNonNull(value);
        cancelPending();
    }

    public boolean grid() {
        return grid;
    }

    public void setGrid(boolean value) {
        grid = value;
    }

    public void setRoadClass(RoadClass value) {
        roadClass = Objects.requireNonNull(value);
    }

    public RoadClass roadClass() {
        return roadClass;
    }

    public void setLanes(int forward, int backward) {
        lanesForward = forward;
        lanesBackward = backward;
    }

    public int lanesForward() {
        return lanesForward;
    }

    public int lanesBackward() {
        return lanesBackward;
    }

    public void setControl(IntersectionControl value) {
        control = Objects.requireNonNull(value);
    }

    public IntersectionControl control() {
        return control;
    }

    public void setPlace(PlaceKind kind, String name, int capacity) {
        placeKind = Objects.requireNonNull(kind);
        placeName = name == null ? "" : name;
        placeCapacity = capacity;
    }

    public void setBothDirections(boolean value) {
        bothDirections = value;
    }

    public boolean bothDirections() {
        return bothDirections;
    }

    public Feedback lastFeedback() {
        return last;
    }

    public String startNode() {
        return startNode;
    }

    public Vec2 controlPoint() {
        return controlPoint;
    }

    // ----- Bedienung ---------------------------------------------------------------------------

    /**
     * Klick in die Karte.
     *
     * @param world   Weltposition (m)
     * @param hitNode getroffener Knoten oder {@code null}
     * @param hitRoad getroffene gerichtete Straße oder {@code null}
     */
    public Feedback click(Vec2 world, String hitNode, String hitRoad) {
        try {
            last = switch (tool) {
                case NODE -> ok("Knoten " + draft.addNode(MapDraft.snap(world, grid), control) + " gesetzt", null);
                case STRAIGHT, CURVE -> connect(world, hitNode);
                case PLACE -> place(world, hitNode);
                case LANES -> lanes(hitRoad);
                case CONTROL -> control(hitNode);
                case DELETE -> delete(hitNode, hitRoad);
            };
        } catch (MapValidationException e) {
            MapValidationException.Problem p = e.problems().get(0);
            String object = MapDraft.objectAt(draft.attemptedSource(), p.path());
            last = new Feedback((object == null ? "" : object + ": ") + p.message() + " – Entwurf unverändert", true, object);
        } catch (IllegalArgumentException e) {
            last = new Feedback(e.getMessage() + " – Entwurf unverändert", true, hitNode != null ? hitNode : hitRoad);
        }
        return last;
    }

    private Feedback connect(Vec2 world, String hitNode) throws MapValidationException {
        if (startNode == null) {
            startNode = hitNode != null ? hitNode : draft.addNode(MapDraft.snap(world, grid), IntersectionControl.NONE);
            return ok("Start " + startNode + (tool == Tool.CURVE ? " – jetzt den Kontrollpunkt der Kurve klicken" : " – Endpunkt klicken"),
                    startNode);
        }
        if (tool == Tool.CURVE && controlPoint == null) {
            controlPoint = MapDraft.snap(world, grid);
            return ok(Units.format("Kontrollpunkt (%.1f, %.1f) – Endpunkt klicken", controlPoint.x(), controlPoint.y()), startNode);
        }
        String end = hitNode != null ? hitNode : draft.addNode(MapDraft.snap(world, grid), IntersectionControl.NONE);
        String from = startNode;
        Vec2 curve = tool == Tool.CURVE ? controlPoint : null;
        cancelPending();
        List<String> ids = draft.addStreet(new MapDraft.Street(from, end, roadClass, lanesForward, lanesBackward, curve, null));
        return ok(draft.changes().get(draft.changes().size() - 1) + " – " + String.join(", ", ids), ids.get(0));
    }

    private Feedback place(Vec2 world, String hitNode) throws MapValidationException {
        if (hitNode == null) {
            throw new IllegalArgumentException("Ziel braucht einen Zugangsknoten – Knoten anklicken");
        }
        Vec2 node = draft.preview().intersection(hitNode).position();
        Vec2 offset = world.minus(node);
        Vec2 pos = offset.length() < 6 ? node.plus(new Vec2(12, -12)) : MapDraft.snap(world, grid);
        String id = draft.addPlace(placeName, placeKind, hitNode, pos, placeCapacity);
        return ok("Ziel " + id + " (" + placeKind.label() + ") an " + hitNode, id);
    }

    private Feedback lanes(String hitRoad) throws MapValidationException {
        if (hitRoad == null) {
            throw new IllegalArgumentException("Straße anklicken");
        }
        draft.setLaneCount(hitRoad, lanesForward);
        return ok(draft.changes().get(draft.changes().size() - 1), hitRoad);
    }

    private Feedback control(String hitNode) throws MapValidationException {
        if (hitNode == null) {
            throw new IllegalArgumentException("Knoten anklicken");
        }
        draft.setControl(hitNode, control);
        return ok("Knoten " + hitNode + ": " + control.label(), hitNode);
    }

    private Feedback delete(String hitNode, String hitRoad) throws MapValidationException {
        MapDraft.Removal removal;
        if (hitRoad != null) {
            List<String> ids = new ArrayList<>(List.of(hitRoad));
            Road r = draft.preview().road(hitRoad);
            if (bothDirections && r.oppositeRoadId().isPresent()) {
                ids.add(r.oppositeRoadId().get());
            }
            removal = draft.removeRoads(ids);
        } else if (hitNode != null) {
            removal = draft.removeNode(hitNode);
        } else {
            throw new IllegalArgumentException("Straße oder Knoten anklicken");
        }
        return ok("Im Entwurf gelöscht – " + String.join("; ", removal.describe())
                + ". Folgen für den laufenden Zustand zeigt „Übernehmen …“.", null);
    }

    /** Vorschau der angefangenen Verbindung bis zur Mausposition (Punkte und Beschriftung) oder {@code null}. */
    public Preview pendingPreview(Vec2 mouse) {
        if (startNode == null || !draft.preview().hasIntersection(startNode)) {
            return null;
        }
        Vec2 a = draft.preview().intersection(startNode).position();
        Vec2 b = MapDraft.snap(mouse, grid);
        List<Vec2> pts;
        if (tool == Tool.CURVE && controlPoint != null) {
            pts = a.distanceTo(b) < 0.5 ? List.of(a, controlPoint) : CurveGeometry.quadratic(a, controlPoint, b);
        } else if (tool == Tool.CURVE) {
            pts = List.of(a, b);
        } else {
            pts = List.of(a, b);
        }
        double length = CurveGeometry.length(pts);
        String text = Units.format("%s → (%.0f, %.0f): %.1f m · %s · %d Spur(en)%s", startNode, b.x(), b.y(), length, roadClass.label(),
                lanesForward, lanesBackward == 0 ? " · Einbahnstraße" : " · Gegenrichtung " + lanesBackward);
        return new Preview(pts, text);
    }

    /** Geometrie und Text der Verbindungsvorschau. */
    public record Preview(List<Vec2> points, String text) {
    }

    public boolean undo() {
        try {
            boolean done = draft.undo();
            last = new Feedback(done ? "Letzte Bearbeitung zurückgenommen" : "Nichts zurückzunehmen", false, null);
            return done;
        } catch (MapValidationException e) {
            last = new Feedback("Zurücknehmen nicht möglich: " + e.problems().get(0).message(), true, null);
            return false;
        }
    }

    private static Feedback ok(String text, String object) {
        return new Feedback(text, false, object);
    }
}
