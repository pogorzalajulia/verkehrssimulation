package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.simulation.ParkingManager;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.simulation.VehicleSnapshot;
import de.verkehrssimulation.vehicle.VehicleState;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Kartenansicht. Liest ausschließlich unveränderliche Snapshots und interpoliert zwischen den
 * Subschritt-Lagen des letzten Ticks entlang des befahrenen Weges (keine Abkürzung durch Gebäude).
 * Mausrad zoomt um den Mauszeiger, mittlere oder rechte Maustaste (bzw. Umschalt + links) verschiebt,
 * Linksklick wählt aus; wiederholtes Klicken auf übereinanderliegende Objekte wechselt reproduzierbar
 * zwischen den Treffern, ein Klick auf freien Grund hebt die Auswahl auf.
 */
public final class SimulationView extends JComponent {

    private static final long serialVersionUID = 1L;
    /** Mindestgröße der Trefferfläche in Pixeln, damit kleine Fahrzeuge anklickbar bleiben. */
    static final double PICK_RADIUS_PX = 6.0;
    /** Rand beim Einpassen der Karte, damit Ortsbeschriftungen am Rand lesbar bleiben. */
    static final double FIT_MARGIN_PX = 110.0;

    private final Camera camera = new Camera();
    private ViewMode mode = ViewMode.DETAIL;
    private transient SimulationSnapshot snapshot;
    private double fraction = 1.0;
    private transient Selection selection;
    private final transient List<Consumer<Selection>> selectionListeners = new ArrayList<>();
    private String fittedNetworkKey;
    private transient Point pressPoint;
    private transient Point lastDrag;
    private boolean panning;
    private transient Point lastClick;
    private int clickCycle;
    private transient de.verkehrssimulation.editor.EditSession editor;
    private transient Consumer<de.verkehrssimulation.editor.EditSession.Feedback> editorListener = f -> { };
    private transient Vec2 mouseWorld;

    public SimulationView() {
        setPreferredSize(new Dimension(960, 680));
        setFocusable(true);
        MouseAdapter mouse = new MouseHandler();
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    /** Neuer Stand und Anteil (0–1) der seit diesem Tick verstrichenen Wiedergabezeit. */
    public void update(SimulationSnapshot newSnapshot, double interpolationFraction) {
        this.snapshot = newSnapshot;
        this.fraction = Math.max(0.0, Math.min(1.0, interpolationFraction));
        if (newSnapshot != null) {
            String key = newSnapshot.network().id(); // eine neue Revision (Kartenänderung) behält Ausschnitt und Zoom
            if (!key.equals(fittedNetworkKey) && getWidth() > 0) {
                camera.fit(newSnapshot.network().bounds(), getWidth(), getHeight(), FIT_MARGIN_PX);
                fittedNetworkKey = key;
            }
        }
        repaint();
    }

    public Camera camera() {
        return camera;
    }

    public ViewMode mode() {
        return mode;
    }

    public void setMode(ViewMode newMode) {
        this.mode = Objects.requireNonNull(newMode);
        repaint();
    }

    public Selection selection() {
        return selection;
    }

    public void select(Selection newSelection) {
        this.selection = newSelection;
        selectionListeners.forEach(l -> l.accept(newSelection));
        repaint();
    }

    public void addSelectionListener(Consumer<Selection> listener) {
        selectionListeners.add(listener);
    }

    // ----- Zeichnen ------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            paintScene(g, getWidth(), getHeight());
        } finally {
            g.dispose();
        }
    }

    /** Zeichnet die komplette Szene; auch für Bildexport und Tests ohne Fenster nutzbar. */
    public void paintScene(Graphics2D g, int width, int height) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(mode == ViewMode.DETAIL ? MapRenderer.GRASS : MapRenderer.ANALYSIS_BACKGROUND);
        g.fillRect(0, 0, width, height);
        if (snapshot == null) {
            return;
        }
        String key = snapshot.network().id();
        if (!key.equals(fittedNetworkKey)) {
            camera.fit(snapshot.network().bounds(), width, height, FIT_MARGIN_PX);
            fittedNetworkKey = key;
        }
        RoadNetwork network = snapshot.network();
        AffineTransform screen = g.getTransform();
        g.transform(camera.worldToScreen(width, height));
        if (mode == ViewMode.DETAIL) {
            MapRenderer.drawDetailed(g, network, snapshot.reservations());
            drawPlaces(g, network);
        } else {
            MapRenderer.drawAnalysis(g, network, snapshot.reservations(), camera.scale());
            MapRenderer.drawSensors(g, network, snapshot.signals(), camera.scale());
        }
        MapRenderer.drawJams(g, network, snapshot.jams(), camera.scale());
        MapRenderer.drawEvents(g, network, snapshot.events(), camera.scale());
        MapRenderer.drawSignals(g, network, snapshot.signals());
        MapRenderer.drawCrossings(g, network, snapshot.crossings(), camera.scale());
        MapRenderer.drawStops(g, network, snapshot.transit(), camera.scale());
        Integer selectedVehicle = selection != null && selection.kind() == Selection.Kind.VEHICLE ? selection.vehicleId() : null;
        for (VehicleSnapshot v : snapshot.vehicles()) {
            VehicleSnapshot.BodyPose pose = interpolate(v, fraction, snapshot.subStepsPerSecond());
            if (pose == null) {
                continue;
            }
            boolean selected = selectedVehicle != null && selectedVehicle == v.id();
            if (mode == ViewMode.DETAIL) {
                VehicleRenderer.drawDetailed(g, v.type(), v.id(), pose.front(), pose.rear(), v.braking(), selected);
            } else {
                double ratio = v.speedMps() / Math.max(1.0, Math.min(v.type().maxSpeedMps(), 13.9));
                VehicleRenderer.drawAnalysis(g, v.type(), pose.front(), pose.rear(), ratio, selected);
            }
        }
        MapRenderer.drawPedestrians(g, snapshot.pedestrians(), camera.scale());
        boolean blink = ((long) Math.floor((snapshot.tick() + fraction) * 4.0)) % 2 == 0;
        for (VehicleSnapshot v : snapshot.vehicles()) {
            VehicleSnapshot.BodyPose pose = null;
            if (v.state() == VehicleState.OUT_OF_SERVICE || v.signalActive() || v.state() == VehicleState.ON_SCENE) {
                pose = interpolate(v, fraction, snapshot.subStepsPerSecond());
            }
            if (pose == null) {
                continue;
            }
            if (v.state() == VehicleState.OUT_OF_SERVICE) {
                MapRenderer.drawWarning(g, pose.center(), camera.scale());
            } else if (v.signalActive()) {
                VehicleRenderer.drawBeacon(g, pose, blink, camera.scale(), true);
            } else {
                VehicleRenderer.drawBeacon(g, pose, blink, camera.scale(), false);
            }
        }
        drawSelectedInfrastructure(g, network);
        if (editor != null) {
            EditorOverlay.paint(g, network, editor, mouseWorld, camera.scale(), camera.toWorld(0, 0, width, height),
                    camera.toWorld(width, height, width, height));
        }
        g.setTransform(screen);
        if (mode == ViewMode.DETAIL) {
            EnvironmentOverlay.paint(g, width, height, snapshot.environment(), snapshot.tick());
        }
        drawLabels(g, network, width, height);
        if (editor != null) {
            EditorOverlay.paintLabels(g, editor, mouseWorld, p -> camera.toScreen(p, width, height));
        }
        drawHud(g, width, height);
    }

    /** Karteneditor ein ({@code session != null}) oder aus; im Editor wählen Klicks nichts aus, sondern bearbeiten. */
    public void setEditor(de.verkehrssimulation.editor.EditSession session,
                          Consumer<de.verkehrssimulation.editor.EditSession.Feedback> listener) {
        this.editor = session;
        this.editorListener = listener == null ? f -> { } : listener;
        repaint();
    }

    public de.verkehrssimulation.editor.EditSession editor() {
        return editor;
    }

    /** Editor-Klick an einer Bildschirmposition (auch für Tests ohne Maus). */
    public de.verkehrssimulation.editor.EditSession.Feedback editorClick(double sx, double sy) {
        Vec2 world = camera.toWorld(sx, sy, getWidth() > 0 ? getWidth() : 960, getHeight() > 0 ? getHeight() : 680);
        RoadNetwork draftNet = editor.draft().preview();
        double pick = PICK_RADIUS_PX / camera.scale() + 2.0;
        String node = null;
        double bestNode = Double.POSITIVE_INFINITY;
        for (Intersection n : draftNet.intersections().values()) {
            double d = n.position().distanceTo(world);
            if (d <= Math.max(n.radiusM(), 3.0) + pick && d < bestNode) {
                bestNode = d;
                node = n.id();
            }
        }
        String road = null;
        if (node == null) {
            double best = Double.POSITIVE_INFINITY;
            for (Lane lane : draftNet.lanes().values()) {
                double d = lane.geometry().project(world)[0];
                if (d <= lane.widthM() / 2 + pick && d < best) {
                    best = d;
                    road = lane.road().id();
                }
            }
        }
        de.verkehrssimulation.editor.EditSession.Feedback f = editor.click(world, node, road);
        editorListener.accept(f);
        repaint();
        return f;
    }

    /** Beschriftung eines aktiven Ereignisses auf der Karte: ID, Art, Ursache bzw. Schwere und ggf. Limit. */
    static String eventLabel(SimulationSnapshot.EventView e) {
        StringBuilder sb = new StringBuilder(e.title());
        for (de.verkehrssimulation.events.LaneRestriction r : e.restrictions()) {
            if (!r.blocked()) {
                sb.append(Units.format(" · %.0f km/h", Units.mpsToKmh(r.speedLimitMps())));
                break;
            }
        }
        return sb.toString();
    }

    /**
     * Gebäude als Grundriss hinter dem Ort (abgewandt vom Zugangsknoten, S13 – Katalog G1): Größe und Farbe nach
     * Ortsart; Parkplätze als Stellfläche mit Markierung. Nur Darstellung.
     */
    private static void drawBuildings(Graphics2D g, RoadNetwork network) {
        for (Place p : network.places().values()) {
            double[] size = switch (p.kind()) {
                case HOME -> new double[] {18, 13};
                case WORK -> new double[] {24, 16};
                case SHOP -> new double[] {20, 14};
                case DEPOT -> new double[] {28, 14};
                case POLICE_STATION, FIRE_STATION, RESCUE_STATION -> new double[] {16, 12};
                case FUEL -> new double[] {12, 8};
                case PARKING -> new double[] {18, 12};
                case TERMINUS -> new double[] {12, 4};
                default -> null;
            };
            if (size == null) {
                continue;
            }
            Vec2 away = p.position().minus(network.intersection(p.accessIntersectionId()).position());
            Vec2 dir = away.length() < 0.5 ? new Vec2(0, -1) : away.times(1.0 / away.length());
            Vec2 c = p.position().plus(dir.times(size[1] / 2 + 3));
            AffineTransform saved = g.getTransform();
            g.translate(c.x(), c.y());
            g.rotate(Math.atan2(dir.y(), dir.x()) + Math.PI / 2);
            java.awt.geom.Rectangle2D rect = new java.awt.geom.Rectangle2D.Double(-size[0] / 2, -size[1] / 2, size[0], size[1]);
            g.setColor(switch (p.kind()) {
                case HOME -> new Color(0xb08968);
                case WORK -> new Color(0x9fa8da);
                case SHOP -> new Color(0xffcc80);
                case DEPOT -> new Color(0xbdbdbd);
                case POLICE_STATION -> new Color(0x81c784);
                case FIRE_STATION -> new Color(0xef9a9a);
                case RESCUE_STATION -> new Color(0xeeeeee);
                case FUEL -> new Color(0xa5d6a7);
                case PARKING -> new Color(0x6d7075);
                default -> new Color(0xcfd8dc);
            });
            g.fill(rect);
            g.setColor(new Color(0x4e4e4e));
            g.setStroke(new BasicStroke(0.3f));
            g.draw(rect);
            if (p.kind() == de.verkehrssimulation.map.PlaceKind.PARKING) {
                g.setColor(new Color(255, 255, 255, 200));
                for (double x = -size[0] / 2 + 3; x < size[0] / 2; x += 3) {
                    g.draw(new java.awt.geom.Line2D.Double(x, -size[1] / 2, x, -size[1] / 2 + 5));
                }
            } else if (p.kind() != de.verkehrssimulation.map.PlaceKind.TERMINUS) {
                g.draw(new java.awt.geom.Line2D.Double(-size[0] / 2, 0, size[0] / 2, 0)); // Dachfirst
            }
            g.setTransform(saved);
        }
    }

    private void drawPlaces(Graphics2D g, RoadNetwork network) {
        drawBuildings(g, network);
        for (Place p : network.places().values()) {
            g.setColor(new Color(0x37474f));
            g.fill(new Ellipse2D.Double(p.position().x() - 3, p.position().y() - 3, 6, 6));
            g.setColor(placeColor(p.kind()));
            g.fill(new Ellipse2D.Double(p.position().x() - 2.1, p.position().y() - 2.1, 4.2, 4.2));
        }
    }

    /** Farbe je Ortsart; die Art steht zusätzlich als Text in der Beschriftung (nicht nur Farbe). */
    static Color placeColor(PlaceKind kind) {
        return switch (kind) {
            case HOME -> new Color(0x8d6e63);
            case WORK -> new Color(0x5c6bc0);
            case SHOP -> new Color(0xffa726);
            case PARKING -> new Color(0x1e88e5);
            case FUEL -> new Color(0x43a047);
            case DEPOT -> new Color(0x757575);
            case POLICE_STATION -> new Color(0x2e7d32);
            case FIRE_STATION -> new Color(0xc62828);
            case RESCUE_STATION -> new Color(0xf5f5f5);
            default -> new Color(0xffca28);
        };
    }

    /** Beschriftung eines Ortes mit Art und, falls begrenzt, Belegung „belegt+reserviert/Kapazität“. */
    static String placeLabel(Place p, SimulationSnapshot snapshot) {
        StringBuilder sb = new StringBuilder(p.name());
        if (p.kind() != PlaceKind.DESTINATION && !p.name().toLowerCase(java.util.Locale.ROOT)
                .contains(p.kind().label().toLowerCase(java.util.Locale.ROOT))) {
            sb.append(" (").append(p.kind().label()).append(')');
        }
        ParkingManager.Occupancy o = snapshot == null ? null : snapshot.parkingOf(p.id());
        if (o != null) {
            sb.append(" · P ").append(o.occupied() + o.reserved()).append('/').append(o.capacity());
        }
        return sb.toString();
    }

    private void drawSelectedInfrastructure(Graphics2D g, RoadNetwork network) {
        if (selection == null) {
            return;
        }
        g.setColor(new Color(0x1e88e5));
        g.setStroke(new BasicStroke((float) (3.0 / camera.scale())));
        if (selection.kind() == Selection.Kind.INTERSECTION && network.hasIntersection(selection.id())) {
            Intersection node = network.intersection(selection.id());
            double r = Math.max(node.radiusM(), 3.0) + 1.0;
            g.draw(new Ellipse2D.Double(node.position().x() - r, node.position().y() - r, 2 * r, 2 * r));
        } else if (selection.kind() == Selection.Kind.ROAD && network.hasRoad(selection.id())) {
            for (Lane lane : network.road(selection.id()).lanes()) {
                g.draw(MapRenderer.path(lane.geometry()));
            }
        }
    }

    /** Kurzform des Ampelbetriebs an der Kreuzungsbeschriftung: „fest“, „adaptiv“, „Ersatz“, „AUS“, „Anlauf“. */
    static String signalModeShort(SimulationSnapshot.SignalView sv) {
        if (sv.diagnostics() == null) {
            return sv.status().mode();
        }
        return switch (sv.diagnostics().operation()) {
            case FAILED_CLEARING, FAILED -> "AUS";
            case RESTARTING -> "Anlauf";
            case NORMAL -> sv.diagnostics().sensorFallback() ? "Ersatz" : sv.diagnostics().activeMode().label();
        };
    }

    /** Beschriftung eines Staus: Kennung, Länge und Fahrzeugzahl als Text (nicht nur Farbe). */
    static String jamLabel(SimulationSnapshot.JamView jam) {
        return Units.format("Stau %s · %.0f m · %d Fz.", jam.id(), jam.lengthM(), jam.vehicles());
    }

    private void drawLabels(Graphics2D g, RoadNetwork network, int width, int height) {
        g.setFont(getFont() != null ? getFont().deriveFont(Font.PLAIN, 12f) : new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        if (mode == ViewMode.DETAIL || camera.scale() > 1.5) {
            for (Place p : network.places().values()) {
                Point2D s = camera.toScreen(p.position(), width, height);
                String text = placeLabel(p, snapshot);
                int textWidth = g.getFontMetrics().stringWidth(text);
                // Beschriftung auf der vom Zugangsknoten abgewandten Seite, damit benachbarte Orte lesbar bleiben.
                Vec2 away = p.position().minus(network.intersection(p.accessIntersectionId()).position());
                double x = s.getX() + 8;
                double y = s.getY() - 8;
                if (Math.abs(away.x()) > Math.abs(away.y())) {
                    x = away.x() < 0 ? s.getX() - textWidth - 12 : s.getX() + 8;
                    y = s.getY() + 4;
                } else if (away.length() > 0.5) {
                    x = s.getX() - textWidth / 2.0;
                    y = away.y() < 0 ? s.getY() - 10 : s.getY() + 20;
                }
                label(g, text, x, y, new Color(255, 255, 255, 215), new Color(0x263238));
            }
        }
        drawTransitLabels(g, network, width, height);
        for (Intersection node : network.intersections().values()) {
            if ((node.radiusM() > 1.5 || mode == ViewMode.ANALYSIS) && !MapRenderer.isFootNode(network, node.id())) {
                Point2D s = camera.toScreen(node.position(), width, height);
                SimulationSnapshot.SignalView sv = snapshot.signals().get(node.id());
                String text = sv == null ? node.id() : node.id() + " · " + signalModeShort(sv);
                label(g, text, s.getX() + 6, s.getY() + 18, sv != null && sv.status().stage()
                        == de.verkehrssimulation.traffic.SignalController.Stage.OFF ? new Color(183, 28, 28, 220)
                        : new Color(38, 50, 56, 200), Color.WHITE);
            }
        }
        for (SimulationSnapshot.EventView e : snapshot.events()) {
            Vec2 anchor = e.active() ? MapRenderer.eventAnchor(network, e) : null;
            if (anchor != null) {
                Point2D s = camera.toScreen(anchor, width, height);
                label(g, eventLabel(e), s.getX() + 8, s.getY() + 22, new Color(127, 0, 0, 225), Color.WHITE);
            }
        }
        for (SimulationSnapshot.JamView jam : snapshot.jams()) {
            if (network.hasRoad(jam.roadId())) {
                Point2D s = camera.toScreen(MapRenderer.jamCenter(network, jam), width, height);
                label(g, jamLabel(jam), s.getX() + 8, s.getY() - 12, new Color(183, 28, 28, 225), Color.WHITE);
            }
        }
        if (camera.scale() >= 2.5) {
            g.setFont(g.getFont().deriveFont(Font.BOLD, 10f));
            for (SimulationSnapshot.SignalView sv : snapshot.signals().values()) {
                for (java.util.Map.Entry<String, de.verkehrssimulation.traffic.SignalColor> e : sv.laneColors().entrySet()) {
                    Point2D sp = camera.toScreen(MapRenderer.signalPosition(network.lane(e.getKey())), width, height);
                    g.setColor(e.getValue() == de.verkehrssimulation.traffic.SignalColor.YELLOW ? Color.BLACK : Color.WHITE);
                    g.drawString(e.getValue().symbol(), (float) sp.getX() - 3, (float) sp.getY() + 4);
                }
            }
            g.setFont(g.getFont().deriveFont(Font.PLAIN, 12f));
        }
        if (mode == ViewMode.ANALYSIS && snapshot != null && camera.scale() >= 2.0) {
            g.setFont(g.getFont().deriveFont(Font.BOLD, 9f));
            for (SimulationSnapshot.SignalView sv : snapshot.signals().values()) {
                if (sv.diagnostics() == null) {
                    continue;
                }
                for (de.verkehrssimulation.traffic.sensor.SensorReading r : sv.diagnostics().readings()) {
                    if (r.sensor().type() == de.verkehrssimulation.traffic.sensor.SensorType.LOOP || !network.hasLane(r.sensor().laneId())) {
                        continue;
                    }
                    de.verkehrssimulation.map.Lane lane = network.lane(r.sensor().laneId());
                    double at = Math.max(0, lane.lengthM() - Math.min(lane.lengthM(), r.healthy() ? r.rangeM() : 20));
                    Point2D sp = camera.toScreen(lane.geometry().poseAt(at).position(), width, height);
                    String tag = r.sensor().type().code() + (r.healthy() ? " " + r.vehicleIds().size() : " ?");
                    label(g, tag, sp.getX() + 4, sp.getY() - 4, r.healthy() ? new Color(0, 131, 143, 210)
                            : new Color(117, 117, 117, 210), Color.WHITE);
                }
            }
            g.setFont(g.getFont().deriveFont(Font.PLAIN, 12f));
        }
        if (mode == ViewMode.ANALYSIS && snapshot != null) {
            for (VehicleSnapshot v : snapshot.vehicles()) {
                VehicleSnapshot.BodyPose pose = interpolate(v, fraction, snapshot.subStepsPerSecond());
                if (pose != null) {
                    Point2D s = camera.toScreen(pose.center(), width, height);
                    label(g, v.label() + " " + v.type().shortCode(), s.getX() + 6, s.getY() - 6,
                            new Color(255, 255, 255, 200), new Color(0x212121));
                }
            }
        }
    }

    /** Beschriftung einer Haltestelle: Name und Wartende je Linie (z. B. „H Zentrum · 1: 7 wartend“). */
    static String stopLabel(SimulationSnapshot.StopView stop) {
        StringBuilder sb = new StringBuilder("H ").append(stop.name());
        if (stop.waitingByLine().isEmpty()) {
            return sb.toString();
        }
        sb.append(" ·");
        stop.waitingByLine().forEach((line, n) -> sb.append(' ').append(line).append(": ").append(n));
        return sb.append(" wartend").toString();
    }

    /** Beschriftung eines Übergangs: Art, Name, Zustand, Wartende und Querende. */
    static String crossingLabel(SimulationSnapshot.CrossingView c) {
        StringBuilder sb = new StringBuilder(c.name()).append(" · ").append(c.stateLabel());
        if (c.waiting() > 0) {
            sb.append(" · ").append(c.waiting()).append(" warten");
        }
        if (c.onCrossing() > 0) {
            sb.append(" · ").append(c.onCrossing()).append(" queren");
        }
        return sb.toString();
    }

    /** Haltestellen, Übergänge, Linienfahrzeuge („1 · 23/60“) und – nah herangezoomt – Personen-IDs. */
    private void drawTransitLabels(Graphics2D g, RoadNetwork network, int width, int height) {
        if (camera.scale() >= 0.9) {
            for (SimulationSnapshot.StopView stop : snapshot.transit().stops()) {
                if (stop.roadId() == null) {
                    continue; // Endpunkte tragen bereits die Ortsbeschriftung
                }
                Point2D sp = camera.toScreen(stop.signPosition(), width, height);
                label(g, stopLabel(stop), sp.getX() + 9, sp.getY() + 4, new Color(255, 214, 0, 225), new Color(0x1b5e20));
            }
        }
        if (camera.scale() >= 1.6) {
            for (SimulationSnapshot.CrossingView c : snapshot.crossings()) {
                Point2D sp = camera.toScreen(c.center(), width, height);
                label(g, crossingLabel(c), sp.getX() + 10, sp.getY() - 12, new Color(255, 255, 255, 220), new Color(0x263238));
            }
        }
        for (VehicleSnapshot v : snapshot.vehicles()) {
            String tag = snapshot.transit().vehicleTags().get(v.id());
            VehicleSnapshot.BodyPose pose = tag == null ? null : interpolate(v, fraction, snapshot.subStepsPerSecond());
            if (pose != null && mode == ViewMode.DETAIL) {
                Point2D sp = camera.toScreen(pose.center(), width, height);
                label(g, tag, sp.getX() + 7, sp.getY() - 7, new Color(13, 71, 161, 215), Color.WHITE);
            }
        }
        if (camera.scale() >= 5.0) {
            g.setFont(g.getFont().deriveFont(Font.PLAIN, 10f));
            for (SimulationSnapshot.PedestrianView p : snapshot.pedestrians()) {
                Point2D sp = camera.toScreen(p.position(), width, height);
                label(g, p.label(), sp.getX() + 5, sp.getY() - 5, new Color(255, 255, 255, 200), MapRenderer.PEDESTRIAN);
            }
            g.setFont(g.getFont().deriveFont(Font.PLAIN, 12f));
        }
    }

    private static void label(Graphics2D g, String text, double x, double y, Color background, Color foreground) {
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text) + 6;
        int h = fm.getHeight();
        g.setColor(background);
        g.fillRoundRect((int) x - 3, (int) y - fm.getAscent() - 1, w, h, 6, 6);
        g.setColor(foreground);
        g.drawString(text, (float) x, (float) y);
    }

    /** Kurztext der Auswahl für die Kopfzeile beider Ansichten (dieselbe ID in Detail- und Analyseansicht). */
    static String selectionText(Selection s) {
        if (s == null) {
            return null;
        }
        return switch (s.kind()) {
            case VEHICLE -> "Auswahl: V" + s.vehicleId();
            case INTERSECTION -> "Auswahl: Knoten " + s.id();
            case ROAD -> "Auswahl: Straße " + s.id();
        };
    }

    private void drawHud(Graphics2D g, int width, int height) {
        String sel = editor != null ? "Karteneditor: " + editor.tool().label() + " · Entwurf auf Revision "
                + editor.draft().baseRevision() + (editor.draft().changed() ? " (" + editor.draft().changes().size() + " Änderung(en))" : "")
                : selectionText(selection);
        if (sel != null) {
            int sw = g.getFontMetrics().stringWidth(sel);
            g.setColor(editor != null ? new Color(13, 71, 161, 225) : new Color(255, 255, 255, 220));
            g.fillRoundRect(10, 10, sw + 16, 22, 8, 8);
            g.setColor(editor != null ? Color.WHITE : new Color(0x212121));
            g.drawString(sel, 18, 26);
        }
        double meters = niceScaleLength(120.0 / camera.scale());
        int px = (int) Math.round(meters * camera.scale());
        int x = 16;
        int y = height - 18;
        g.setColor(new Color(255, 255, 255, 220));
        g.fillRoundRect(x - 6, y - 18, px + 70, 26, 8, 8);
        g.setColor(new Color(0x212121));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(x, y, x + px, y);
        g.drawLine(x, y - 5, x, y + 3);
        g.drawLine(x + px, y - 5, x + px, y + 3);
        g.drawString(Math.round(meters) + " m", x + px + 8, y + 4);
        String modeText = mode.label();
        if (snapshot != null && snapshot.environment() != null) {
            SimulationSnapshot.EnvironmentView env = snapshot.environment();
            modeText = env.weather().label() + " (" + env.modeLabel() + ")"
                    + Units.format(" · Sicht %.0f m · Helligkeit %.0f %%", env.weather().visibilityM(), 100 * env.brightness())
                    + "  |  " + modeText;
        }
        int tw = g.getFontMetrics().stringWidth(modeText);
        g.setColor(new Color(255, 255, 255, 220));
        g.fillRoundRect(width - tw - 26, 10, tw + 16, 22, 8, 8);
        g.setColor(new Color(0x212121));
        g.drawString(modeText, width - tw - 18, 26);
    }

    static double niceScaleLength(double approx) {
        double[] steps = {1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000, 2000};
        double best = steps[0];
        for (double s : steps) {
            if (s <= approx) {
                best = s;
            }
        }
        return best;
    }

    /**
     * Lage zum Wiedergabeanteil {@code fraction} des letzten Ticks. Zwischen zwei Subschritt-Lagen
     * wird linear interpoliert; ein im Tick angekommenes Fahrzeug verschwindet nach seiner letzten Lage.
     */
    static VehicleSnapshot.BodyPose interpolate(VehicleSnapshot v, double fraction, int subSteps) {
        List<VehicleSnapshot.BodyPose> poses = v.poses();
        if (poses.isEmpty()) {
            return null;
        }
        double index = fraction * subSteps;
        int i = (int) Math.floor(index);
        if (i >= poses.size() - 1) {
            boolean stillOnRoad = v.state().isVisibleOnMap();
            return stillOnRoad || index <= poses.size() - 1 ? poses.get(poses.size() - 1) : null;
        }
        double t = index - i;
        VehicleSnapshot.BodyPose a = poses.get(i);
        VehicleSnapshot.BodyPose b = poses.get(i + 1);
        return new VehicleSnapshot.BodyPose(a.front().lerp(b.front(), t), a.rear().lerp(b.rear(), t));
    }

    // ----- Auswahl --------------------------------------------------------------------------

    /** Alle Fahrzeuge, deren Körper (mit Mindestradius) den Weltpunkt enthält, sortiert nach ID. */
    List<Integer> vehiclesAt(Vec2 world) {
        List<Integer> hits = new ArrayList<>();
        if (snapshot == null) {
            return hits;
        }
        double pick = PICK_RADIUS_PX / camera.scale();
        for (VehicleSnapshot v : snapshot.vehicles()) {
            VehicleSnapshot.BodyPose pose = interpolate(v, fraction, snapshot.subStepsPerSecond());
            if (pose == null) {
                continue;
            }
            Vec2 axis = pose.front().minus(pose.rear());
            double length = axis.length();
            Vec2 dir = length < 1e-9 ? new Vec2(1, 0) : axis.times(1.0 / length);
            Vec2 rel = world.minus(pose.rear());
            double along = rel.dot(dir);
            double across = Math.abs(rel.dot(dir.rightNormal()));
            if (along >= -pick && along <= length + pick && across <= v.type().widthM() / 2 + pick) {
                hits.add(v.id());
            }
        }
        return hits;
    }

    Selection pick(Vec2 world, boolean sameSpot) {
        List<Integer> vehicles = vehiclesAt(world);
        if (!vehicles.isEmpty()) {
            clickCycle = sameSpot ? clickCycle + 1 : 0;
            return Selection.vehicle(vehicles.get(clickCycle % vehicles.size()));
        }
        RoadNetwork network = snapshot.network();
        double pick = PICK_RADIUS_PX / camera.scale();
        for (Intersection node : network.intersections().values()) {
            if (!MapRenderer.isFootNode(network, node.id()) && node.position().distanceTo(world) <= Math.max(node.radiusM(), 2.0) + pick) {
                return new Selection(Selection.Kind.INTERSECTION, node.id());
            }
        }
        String bestRoad = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Lane lane : network.lanes().values()) {
            double d = lane.geometry().project(world)[0];
            if (d <= lane.widthM() / 2 + pick && d < bestDistance) {
                bestDistance = d;
                bestRoad = lane.road().id();
            }
        }
        return bestRoad == null ? null : new Selection(Selection.Kind.ROAD, bestRoad);
    }

    private final class MouseHandler extends MouseAdapter {
        @Override
        public void mousePressed(MouseEvent e) {
            requestFocusInWindow();
            pressPoint = e.getPoint();
            lastDrag = e.getPoint();
            panning = SwingUtilities.isMiddleMouseButton(e) || SwingUtilities.isRightMouseButton(e)
                    || (SwingUtilities.isLeftMouseButton(e) && e.isShiftDown());
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (panning && lastDrag != null) {
                camera.panPixels(e.getX() - lastDrag.x, e.getY() - lastDrag.y);
                lastDrag = e.getPoint();
                repaint();
            }
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            if (editor != null) {
                mouseWorld = camera.toWorld(e.getX(), e.getY(), getWidth(), getHeight());
                repaint();
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            boolean click = pressPoint != null && pressPoint.distance(e.getPoint()) < 4;
            if (click && !panning && SwingUtilities.isLeftMouseButton(e) && editor != null) {
                editorClick(e.getX(), e.getY());
            } else if (click && !panning && SwingUtilities.isLeftMouseButton(e) && snapshot != null) {
                boolean sameSpot = lastClick != null && lastClick.distance(e.getPoint()) < 4;
                lastClick = e.getPoint();
                select(pick(camera.toWorld(e.getX(), e.getY(), getWidth(), getHeight()), sameSpot));
            }
            panning = false;
            pressPoint = null;
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            double factor = Math.pow(1.15, -e.getPreciseWheelRotation());
            camera.zoomAt(e.getX(), e.getY(), factor, getWidth(), getHeight());
            repaint();
        }
    }
}
