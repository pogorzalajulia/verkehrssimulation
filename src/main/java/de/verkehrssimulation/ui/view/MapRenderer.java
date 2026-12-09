package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Polyline;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.traffic.SignalColor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.Map;
import java.util.SortedSet;

/**
 * Zeichnet das Straßennetz in Weltkoordinaten (die Kameratransformation ist bereits gesetzt).
 * Reihenfolge von unten nach oben: Fahrbahnen, Kreuzungsflächen, Markierungen, belegte
 * Konfliktflächen. Beschriftungen zeichnet {@link SimulationView} im Bildschirmsystem.
 */
public final class MapRenderer {

    static final Color GRASS = new Color(0x7fa86a);
    static final Color ANALYSIS_BACKGROUND = new Color(0xf4f4f2);
    private static final Color SHOULDER = new Color(0xa9a48f);
    private static final Color ASPHALT = new Color(0x5b5e63);
    private static final Color MARKING = new Color(0xf5f5f5);
    private static final Color RESERVED = new Color(255, 152, 0, 110);
    private static final Color RESERVED_ANALYSIS = new Color(0xef6c00);
    private static final Color BALLAST = new Color(0x9e9a91);
    private static final Color SLEEPER = new Color(0x6d4c41);
    private static final Color RAIL = new Color(0x37474f);
    static final Color BIKE_PATH = new Color(0xb5654d);
    static final Color FOOT_PATH = new Color(0xd8d2c4);
    private static final Color FOOT_EDGE = new Color(0xa39d8f);

    private MapRenderer() {
    }

    static Path2D path(Polyline line) {
        Path2D p = new Path2D.Double();
        Vec2 first = line.points().get(0);
        p.moveTo(first.x(), first.y());
        for (int i = 1; i < line.points().size(); i++) {
            Vec2 v = line.points().get(i);
            p.lineTo(v.x(), v.y());
        }
        return p;
    }

    public static void drawDetailed(Graphics2D g, RoadNetwork network, Map<String, SortedSet<Integer>> reservations) {
        // Seitenraum (Bankett/Parkstreifen) rechts der rechten Spur: Ausweichfläche für Einsatzfahrten (S11).
        g.setColor(SHOULDER);
        for (Lane lane : network.lanes().values()) {
            double shoulder = lane.road().roadClass().shoulderM();
            if (lane.index() == 0 && shoulder > 0 && lane.road().kind() == EdgeKind.ROAD) {
                g.setStroke(new BasicStroke((float) shoulder, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.draw(path(lane.geometry().offset(lane.widthM() / 2.0 + shoulder / 2.0)));
            }
        }
        drawPaths(g, network);
        g.setColor(ASPHALT);
        for (Lane lane : network.lanes().values()) {
            if (lane.road().kind() != EdgeKind.ROAD) {
                continue;
            }
            g.setStroke(new BasicStroke((float) lane.widthM() + 0.05f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(path(lane.geometry()));
        }
        drawTracks(g, network);
        for (Intersection node : network.intersections().values()) {
            double r = node.radiusM();
            if (r > 1.5) {
                g.fill(new Ellipse2D.Double(node.position().x() - r, node.position().y() - r, 2 * r, 2 * r));
            }
        }
        for (Movement m : network.movements().values()) {
            EdgeKind to = m.toLane().road().kind();
            EdgeKind from = m.fromLane().road().kind();
            if (from == EdgeKind.FOOT_PATH) {
                continue;
            }
            g.setColor(from == EdgeKind.BIKE_PATH && to == EdgeKind.BIKE_PATH ? BIKE_PATH : ASPHALT);
            g.setStroke(new BasicStroke((float) Math.min(m.fromLane().widthM(), m.toLane().widthM()), BasicStroke.CAP_BUTT,
                    BasicStroke.JOIN_ROUND));
            g.draw(path(m.geometry()));
        }
        g.setColor(ASPHALT);
        drawMarkings(g, network);
        g.setColor(RESERVED);
        for (String movementId : reservations.keySet()) {
            Movement m = network.movement(movementId);
            g.setStroke(new BasicStroke((float) m.fromLane().widthM() * 0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path(m.geometry()));
        }
    }

    /** Gleise: Schotterbett, Schwellen und zwei Schienen im Abstand der Normalspur (1,435 m). */
    private static void drawTracks(Graphics2D g, RoadNetwork network) {
        for (Lane lane : network.lanes().values()) {
            if (lane.road().kind() != EdgeKind.TRACK) {
                continue;
            }
            g.setColor(BALLAST);
            g.setStroke(new BasicStroke((float) lane.widthM(), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(path(lane.geometry()));
            g.setColor(SLEEPER);
            g.setStroke(new BasicStroke((float) lane.widthM() * 0.9f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND,
                    10f, new float[] {0.25f, 0.6f}, 0f));
            g.draw(path(lane.geometry()));
            g.setColor(RAIL);
            g.setStroke(new BasicStroke(0.12f));
            g.draw(path(lane.geometry().offset(0.7175)));
            g.draw(path(lane.geometry().offset(-0.7175)));
        }
    }

    /**
     * Gehwege (Pflaster mit Kante) und Radwege (rot eingefärbt, gestrichelte Mitte bei Gegenrichtung) unter den
     * Fahrbahnen; Querungen liegen damit unter dem Asphalt und werden von {@link #drawCrossings} markiert.
     */
    private static void drawPaths(Graphics2D g, RoadNetwork network) {
        for (Lane lane : network.lanes().values()) {
            if (lane.road().kind() == EdgeKind.FOOT_PATH) {
                g.setColor(FOOT_EDGE);
                g.setStroke(new BasicStroke((float) lane.widthM() + 0.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(path(lane.geometry()));
            }
        }
        for (Lane lane : network.lanes().values()) {
            if (lane.road().kind() == EdgeKind.FOOT_PATH) {
                g.setColor(FOOT_PATH);
                g.setStroke(new BasicStroke((float) lane.widthM(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(path(lane.geometry()));
            }
        }
        for (Lane lane : network.lanes().values()) {
            if (lane.road().kind() == EdgeKind.BIKE_PATH) {
                g.setColor(BIKE_PATH);
                g.setStroke(new BasicStroke((float) lane.widthM() + 0.05f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.draw(path(lane.geometry()));
            }
        }
        g.setColor(MARKING);
        g.setStroke(new BasicStroke(0.12f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[] {1.5f, 1.5f}, 0f));
        for (Road road : network.roads().values()) {
            if (road.kind() == EdgeKind.BIKE_PATH && road.id().compareTo(road.oppositeRoadId().orElse("~")) < 0) {
                Lane lane = road.lane(0);
                g.draw(path(lane.geometry().offset(-lane.widthM() / 2.0)));
            }
        }
    }

    private static void drawMarkings(Graphics2D g, RoadNetwork network) {
        g.setColor(MARKING);
        BasicStroke solid = new BasicStroke(0.15f);
        BasicStroke dashed = new BasicStroke(0.15f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[] {3f, 3f}, 0f);
        for (Road road : network.roads().values()) {
            if (road.kind() != EdgeKind.ROAD) {
                continue;
            }
            for (Lane lane : road.lanes()) {
                double half = lane.widthM() / 2.0;
                if (lane.index() == 0) {
                    g.setStroke(solid);
                    g.draw(path(lane.geometry().offset(half - 0.2)));
                }
                if (lane.index() < road.lanes().size() - 1) {
                    g.setStroke(dashed);
                    g.draw(path(lane.geometry().offset(-half)));
                } else if (road.isOneWay()) {
                    g.setStroke(solid);
                    g.draw(path(lane.geometry().offset(-half + 0.2)));
                } else if (road.id().compareTo(road.oppositeRoadId().orElse("")) < 0) {
                    g.setStroke(dashed);
                    g.draw(path(lane.geometry().offset(-half)));
                }
                if (network.intersection(road.toId()).radiusM() > 1.5) {
                    Vec2 end = lane.geometry().end();
                    Vec2 normal = lane.geometry().poseAt(lane.lengthM()).direction().rightNormal();
                    g.setStroke(new BasicStroke(0.4f));
                    g.draw(new Line2D.Double(end.plus(normal.times(half)).x(), end.plus(normal.times(half)).y(),
                            end.minus(normal.times(half)).x(), end.minus(normal.times(half)).y()));
                }
            }
        }
    }

    /** Signalgeber rechts neben jeder Haltelinie eines Ampelknotens; Farbe plus Kürzel (siehe SimulationView). */
    public static void drawSignals(Graphics2D g, RoadNetwork network, Map<String, SimulationSnapshot.SignalView> signals) {
        for (SimulationSnapshot.SignalView view : signals.values()) {
            for (Map.Entry<String, SignalColor> e : view.laneColors().entrySet()) {
                Vec2 p = signalPosition(network.lane(e.getKey()));
                g.setColor(new Color(0x212121));
                g.fill(new Ellipse2D.Double(p.x() - 1.5, p.y() - 1.5, 3.0, 3.0));
                g.setColor(signalColor(e.getValue()));
                g.fill(new Ellipse2D.Double(p.x() - 1.1, p.y() - 1.1, 2.2, 2.2));
            }
        }
    }

    private static final Color SENSOR_OK = new Color(0x00838f);
    private static final Color SENSOR_HIT = new Color(0xff6f00);
    private static final Color SENSOR_FAILED = new Color(0x757575);

    /**
     * Analyseansicht: Messbereiche der Sensoren. Schleife als Rechteck im Messfeld (orange bei
     * Belegung), Radar und Kamera als dünne Linie bis zur wirksamen Reichweite; ausgefallene Sensoren
     * grau gestrichelt. Beschriftungen (S/R/K, „?“) zeichnet die Ansicht.
     */
    public static void drawSensors(Graphics2D g, RoadNetwork network, Map<String, SimulationSnapshot.SignalView> signals,
                                   double scale) {
        float px = (float) (1.0 / scale);
        for (SimulationSnapshot.SignalView view : signals.values()) {
            if (view.diagnostics() == null) {
                continue;
            }
            for (de.verkehrssimulation.traffic.sensor.SensorReading r : view.diagnostics().readings()) {
                if (!network.hasLane(r.sensor().laneId())) {
                    continue;
                }
                Lane lane = network.lane(r.sensor().laneId());
                double len = lane.lengthM();
                if (r.sensor().type() == de.verkehrssimulation.traffic.sensor.SensorType.LOOP) {
                    double from = Math.max(0, len - de.verkehrssimulation.traffic.sensor.SensorNetwork.LOOP_FAR_EDGE_M);
                    double to = Math.max(from, len - de.verkehrssimulation.traffic.sensor.SensorNetwork.LOOP_FAR_EDGE_M
                            + de.verkehrssimulation.traffic.sensor.SensorNetwork.LOOP_LENGTH_M);
                    g.setColor(!r.healthy() ? SENSOR_FAILED : r.occupied() ? SENSOR_HIT : SENSOR_OK);
                    g.setStroke(new BasicStroke((float) Math.max(lane.widthM() * 0.7, 3 * px), BasicStroke.CAP_BUTT,
                            BasicStroke.JOIN_ROUND));
                    g.draw(path(lane.geometry().sub(from, to)));
                } else {
                    double range = r.healthy() ? r.rangeM() : r.sensor().type().rangeM(false);
                    double from = Math.max(0, len - range);
                    Vec2 offset = lane.geometry().poseAt(len).direction().rightNormal()
                            .times(r.sensor().type() == de.verkehrssimulation.traffic.sensor.SensorType.RADAR ? -0.6 : 0.6);
                    Path2D line = path(lane.geometry().sub(from, len));
                    line.transform(java.awt.geom.AffineTransform.getTranslateInstance(offset.x(), offset.y()));
                    g.setColor(r.healthy() ? (r.vehicleIds().isEmpty() ? SENSOR_OK : SENSOR_HIT) : SENSOR_FAILED);
                    g.setStroke(r.healthy() ? new BasicStroke(1.4f * px)
                            : new BasicStroke(1.4f * px, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {5 * px, 4 * px}, 0f));
                    g.draw(line);
                }
            }
        }
    }

    static Vec2 signalPosition(Lane lane) {
        Vec2 end = lane.geometry().end();
        Vec2 normal = lane.geometry().poseAt(lane.lengthM()).direction().rightNormal();
        return end.plus(normal.times(lane.widthM() / 2 + 1.6));
    }

    static Color signalColor(SignalColor c) {
        return switch (c) {
            case GREEN -> new Color(0x2ecc40);
            case YELLOW -> new Color(0xffc107);
            case RED -> new Color(0xe53935);
            case OFF -> new Color(0x9e9e9e);
        };
    }

    private static final Color JAM = new Color(229, 57, 53, 120);
    private static final Color JAM_EDGE = new Color(0xb71c1c);

    /**
     * Hebt aktive Staus entlang aller Spuren der Straße zwischen hinterem und vorderem Ende der
     * Warteschlange hervor (halbtransparent, gestrichelter Rand); die Beschriftung zeichnet die Ansicht.
     */
    public static void drawJams(Graphics2D g, RoadNetwork network, java.util.List<SimulationSnapshot.JamView> jams, double scale) {
        float px = (float) (1.0 / scale);
        for (SimulationSnapshot.JamView jam : jams) {
            if (!network.hasRoad(jam.roadId())) {
                continue;
            }
            for (Lane lane : network.road(jam.roadId()).lanes()) {
                double from = Math.max(0.0, Math.min(jam.fromM(), lane.lengthM()));
                double to = Math.max(from, Math.min(jam.toM(), lane.lengthM()));
                if (to - from < 0.5) {
                    continue;
                }
                Path2D band = path(lane.geometry().sub(from, to));
                g.setColor(JAM);
                g.setStroke(new BasicStroke((float) Math.max(lane.widthM() + 1.6, 7 * px), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.draw(band);
                g.setColor(JAM_EDGE);
                g.setStroke(new BasicStroke(1.2f * px, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f,
                        new float[] {6 * px, 4 * px}, 0f));
                g.draw(band);
            }
        }
    }

    private static final Color BARRIER = new Color(0xc62828);
    private static final Color BARRIER_STRIPE = new Color(255, 255, 255, 235);
    private static final Color BARRIER_EDGE = new Color(0x7f0000);
    private static final Color LIMIT_ZONE = new Color(255, 160, 0, 120);
    private static final Color LIMIT_EDGE = new Color(0xe65100);

    /**
     * Wirkungen aktiver Ereignisse (S10): gesperrte Spurabschnitte rot-weiß schraffiert wie eine
     * Absperrbake, Geschwindigkeitsauflagen orange mit gestricheltem Rand. Die Beschriftung mit
     * Ereignis-ID, Art, Ursache und Limit zeichnet die Ansicht im Bildschirmsystem.
     */
    public static void drawEvents(Graphics2D g, RoadNetwork network, java.util.List<SimulationSnapshot.EventView> events,
                                  double scale) {
        float px = (float) (1.0 / scale);
        for (SimulationSnapshot.EventView e : events) {
            if (!e.active()) {
                continue;
            }
            for (de.verkehrssimulation.events.LaneRestriction r : e.restrictions()) {
                if (!network.hasLane(r.laneId())) {
                    continue;
                }
                Lane lane = network.lane(r.laneId());
                double from = Math.max(0.0, Math.min(r.fromM(), lane.lengthM()));
                double to = Math.max(from + 0.3, Math.min(r.toM(), lane.lengthM()));
                Path2D band = path(lane.geometry().sub(from, Math.min(to, lane.lengthM())));
                float width = (float) Math.max(lane.widthM() - 0.4, 4 * px);
                if (r.blocked()) {
                    g.setColor(BARRIER);
                    g.setStroke(new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                    g.draw(band);
                    g.setColor(BARRIER_STRIPE);
                    g.setStroke(new BasicStroke(width * 0.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f,
                            new float[] {1.0f, 1.0f}, 0f));
                    g.draw(band);
                    g.setColor(BARRIER_EDGE);
                    g.setStroke(new BasicStroke(1.2f * px));
                    Vec2 a = lane.geometry().poseAt(from).position();
                    Vec2 b = lane.geometry().poseAt(Math.min(to, lane.lengthM())).position();
                    double r0 = Math.max(0.8, 3 * px);
                    g.draw(new Ellipse2D.Double(a.x() - r0, a.y() - r0, 2 * r0, 2 * r0));
                    g.draw(new Ellipse2D.Double(b.x() - r0, b.y() - r0, 2 * r0, 2 * r0));
                } else {
                    g.setColor(LIMIT_ZONE);
                    g.setStroke(new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                    g.draw(band);
                    g.setColor(LIMIT_EDGE);
                    g.setStroke(new BasicStroke(1.2f * px, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f,
                            new float[] {5 * px, 3 * px}, 0f));
                    g.draw(band);
                }
            }
        }
    }

    /** Beschriftungspunkt eines Ereignisses: Mitte der ersten Sperrfläche bzw. Auflage oder {@code null}. */
    public static Vec2 eventAnchor(RoadNetwork network, SimulationSnapshot.EventView e) {
        for (de.verkehrssimulation.events.LaneRestriction r : e.restrictions()) {
            if (network.hasLane(r.laneId())) {
                Lane lane = network.lane(r.laneId());
                double mid = Math.max(0.0, Math.min(lane.lengthM(), (r.fromM() + r.toM()) / 2.0));
                return lane.geometry().poseAt(mid).position();
            }
        }
        return null;
    }

    /**
     * Warnzeichen über einem außer Betrieb stehenden Fahrzeug (Dreieck mit Ausrufezeichen), damit
     * Unfall- und Pannenfahrzeuge auch ohne Farbunterscheidung erkennbar sind.
     */
    public static void drawWarning(Graphics2D g, Vec2 at, double scale) {
        double s = Math.max(1.1, 9.0 / scale);
        Path2D tri = new Path2D.Double();
        tri.moveTo(at.x(), at.y() - s);
        tri.lineTo(at.x() + s * 0.9, at.y() + s * 0.6);
        tri.lineTo(at.x() - s * 0.9, at.y() + s * 0.6);
        tri.closePath();
        g.setColor(new Color(0xffd600));
        g.fill(tri);
        g.setColor(new Color(0x212121));
        g.setStroke(new BasicStroke((float) (s * 0.12)));
        g.draw(tri);
        g.draw(new Line2D.Double(at.x(), at.y() - s * 0.55, at.x(), at.y() + s * 0.1));
        double d = s * 0.09;
        g.fill(new Ellipse2D.Double(at.x() - d, at.y() + s * 0.3 - d, 2 * d, 2 * d));
    }

    /** Mitte eines Staus für die Beschriftung. */
    public static Vec2 jamCenter(RoadNetwork network, SimulationSnapshot.JamView jam) {
        Lane lane = network.road(jam.roadId()).lanes().get(0);
        double mid = Math.max(0.0, Math.min(lane.lengthM(), (jam.fromM() + jam.toM()) / 2.0));
        return lane.geometry().poseAt(mid).position();
    }

    public static void drawAnalysis(Graphics2D g, RoadNetwork network, Map<String, SortedSet<Integer>> reservations, double scale) {
        float px = (float) (1.0 / scale);
        g.setColor(new Color(0xb0b4b8));
        g.setStroke(new BasicStroke(px * 1.0f));
        for (Movement m : network.movements().values()) {
            g.draw(path(m.geometry()));
        }
        for (Lane lane : network.lanes().values()) {
            switch (lane.road().kind()) {
                case FOOT_PATH -> {
                    g.setColor(new Color(0x9e9e9e));
                    g.setStroke(new BasicStroke(px * 1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f,
                            new float[] {3 * px, 2 * px}, 0f));
                }
                case BIKE_PATH -> {
                    g.setColor(BIKE_PATH);
                    g.setStroke(new BasicStroke(px * 1.6f));
                }
                default -> {
                    g.setColor(new Color(0x546e7a));
                    g.setStroke(new BasicStroke(px * 2.0f));
                }
            }
            g.draw(path(lane.geometry()));
        }
        g.setColor(RESERVED_ANALYSIS);
        g.setStroke(new BasicStroke(px * 4.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (String movementId : reservations.keySet()) {
            g.draw(path(network.movement(movementId).geometry()));
        }
        g.setColor(new Color(0x263238));
        g.setStroke(new BasicStroke(px * 1.0f));
        for (Intersection node : network.intersections().values()) {
            if (isFootNode(network, node.id())) {
                continue;
            }
            double r = Math.max(node.radiusM(), 4 * px);
            g.draw(new Ellipse2D.Double(node.position().x() - r, node.position().y() - r, 2 * r, 2 * r));
        }
    }

    /** Knoten, an dem nur Gehwege enden (keine Kreuzung im Sinne des Fahrverkehrs). */
    static boolean isFootNode(RoadNetwork network, String nodeId) {
        boolean any = false;
        for (Road r : network.outgoingRoads(nodeId)) {
            if (r.kind() != EdgeKind.FOOT_PATH) {
                return false;
            }
            any = true;
        }
        for (Road r : network.incomingRoads(nodeId)) {
            if (r.kind() != EdgeKind.FOOT_PATH) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private static final Color PED_RED = new Color(0xe53935);
    private static final Color PED_GREEN = new Color(0x2ecc40);
    private static final Color PED_YELLOW = new Color(0xffc107);

    /**
     * Markierte Übergänge (S12): Zebrastreifen als weiße Balken quer zur Gehrichtung, Fußgängerampel als zwei
     * Begrenzungslinien mit Haltelinien und Signalgebern für Fahrzeuge (Kreis) und Fußgänger (Quadrat).
     * Farbe plus Zustandstext in der Beschriftung (nicht nur Farbe).
     */
    public static void drawCrossings(Graphics2D g, RoadNetwork network, java.util.List<SimulationSnapshot.CrossingView> views,
                                     double scale) {
        for (SimulationSnapshot.CrossingView view : views) {
            de.verkehrssimulation.map.Crossing c = network.crossings().get(view.id());
            if (c == null) {
                continue;
            }
            Road foot = network.road(c.footRoadIds().get(0));
            Polyline line = foot.centerline();
            double half = c.halfWidthM();
            if (c.type() == de.verkehrssimulation.map.CrossingType.ZEBRA) {
                g.setColor(MARKING);
                g.setStroke(new BasicStroke(0.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                for (double s = 0.5; s < line.length() - 0.2; s += 1.0) {
                    Vec2 p = line.pointAt(s);
                    Vec2 n = line.poseAt(s).direction().rightNormal().times(half);
                    g.draw(new Line2D.Double(p.x() - n.x(), p.y() - n.y(), p.x() + n.x(), p.y() + n.y()));
                }
            } else {
                g.setColor(MARKING);
                g.setStroke(new BasicStroke(0.25f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {0.6f, 0.4f}, 0f));
                g.draw(path(line.offset(half)));
                g.draw(path(line.offset(-half)));
                Color vehicleColor = view.vehiclesMayPass() ? PED_GREEN
                        : view.stateLabel().contains("gelb") ? PED_YELLOW : PED_RED;
                for (de.verkehrssimulation.map.Crossing.CrossedLane cl : c.lanes()) {
                    Lane lane = network.lane(cl.laneId());
                    double stop = Math.max(0.0, cl.positionM() - half - 1.0);
                    de.verkehrssimulation.map.Pose pose = lane.poseAt(stop);
                    Vec2 n = pose.direction().rightNormal().times(lane.widthM() / 2.0);
                    g.setColor(MARKING);
                    g.setStroke(new BasicStroke(0.4f));
                    g.draw(new Line2D.Double(pose.position().x() - n.x(), pose.position().y() - n.y(),
                            pose.position().x() + n.x(), pose.position().y() + n.y()));
                    if (lane.index() != 0) {
                        continue; // ein Signalgeber je Fahrtrichtung am rechten Rand
                    }
                    Vec2 head = pose.position().plus(pose.direction().rightNormal().times(lane.widthM() / 2.0 + 1.3));
                    g.setColor(new Color(0x212121));
                    g.fill(new Ellipse2D.Double(head.x() - 1.2, head.y() - 1.2, 2.4, 2.4));
                    g.setColor(vehicleColor);
                    g.fill(new Ellipse2D.Double(head.x() - 0.85, head.y() - 0.85, 1.7, 1.7));
                }
                Color pedColor = view.pedestriansMayEnter() ? PED_GREEN : PED_RED;
                Vec2 along = line.poseAt(0).direction();
                for (Vec2 side : java.util.List.of(line.start().minus(along.times(1.6)), line.end().plus(along.times(1.6)))) {
                    g.setColor(new Color(0x212121));
                    g.fill(new java.awt.geom.Rectangle2D.Double(side.x() - 0.9, side.y() - 0.9, 1.8, 1.8));
                    g.setColor(pedColor);
                    g.fill(new java.awt.geom.Rectangle2D.Double(side.x() - 0.6, side.y() - 0.6, 1.2, 1.2));
                }
            }
        }
    }

    private static final Color STOP_SIGN = new Color(0xffd600);
    private static final Color STOP_SIGN_TEXT = new Color(0x1b5e20);
    private static final Color PLATFORM = new Color(0xbdbdbd);

    /**
     * Haltestellen (S12): Bushaltestelle mit gelber Bordmarkierung über 12 m vor dem Haltepunkt, Straßenbahnhalt
     * als Bahnsteig; an jeder Haltestelle ein gelbes Schild mit grünem „H“.
     */
    public static void drawStops(Graphics2D g, RoadNetwork network, SimulationSnapshot.TransitView transit, double scale) {
        for (SimulationSnapshot.StopView stop : transit.stops()) {
            if (stop.roadId() != null && network.hasRoad(stop.roadId())) {
                Lane lane = network.road(stop.roadId()).lane(0);
                double to = Math.min(lane.lengthM(), stop.positionM());
                double from = Math.max(0.0, to - (stop.tram() ? 30.0 : 12.0));
                if (stop.tram()) {
                    g.setColor(PLATFORM);
                    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                    g.draw(path(lane.geometry().sub(from, to).offset(lane.widthM() / 2.0 + 1.3)));
                } else {
                    g.setColor(STOP_SIGN);
                    g.setStroke(new BasicStroke(0.3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {1.0f, 0.6f}, 0f));
                    g.draw(path(lane.geometry().sub(from, to).offset(lane.widthM() / 2.0 - 0.4)));
                }
            }
            double r = Math.max(1.3, 5.0 / scale);
            Vec2 p = stop.signPosition();
            g.setColor(STOP_SIGN_TEXT);
            g.fill(new Ellipse2D.Double(p.x() - r * 1.15, p.y() - r * 1.15, 2.3 * r, 2.3 * r));
            g.setColor(STOP_SIGN);
            g.fill(new Ellipse2D.Double(p.x() - r, p.y() - r, 2 * r, 2 * r));
            g.setColor(STOP_SIGN_TEXT);
            g.setStroke(new BasicStroke((float) (r * 0.28)));
            g.draw(new Line2D.Double(p.x() - r * 0.4, p.y() - r * 0.55, p.x() - r * 0.4, p.y() + r * 0.55));
            g.draw(new Line2D.Double(p.x() + r * 0.4, p.y() - r * 0.55, p.x() + r * 0.4, p.y() + r * 0.55));
            g.draw(new Line2D.Double(p.x() - r * 0.4, p.y(), p.x() + r * 0.4, p.y()));
        }
    }

    static final Color PEDESTRIAN = new Color(0x283593);
    static final Color PEDESTRIAN_WAITING = new Color(0xef6c00);
    static final Color PEDESTRIAN_CROSSING = new Color(0x00897b);

    /** Gehende Personen als Punkte (Durchmesser 0,7 m, mindestens 4 px); Farbe nach Zustand, Text in Details. */
    public static void drawPedestrians(Graphics2D g, java.util.List<SimulationSnapshot.PedestrianView> people, double scale) {
        double r = Math.max(0.35, 2.0 / scale);
        for (SimulationSnapshot.PedestrianView p : people) {
            g.setColor(Color.WHITE);
            g.fill(new Ellipse2D.Double(p.position().x() - r * 1.3, p.position().y() - r * 1.3, 2.6 * r, 2.6 * r));
            g.setColor(p.onCrossing() ? PEDESTRIAN_CROSSING
                    : p.stateLabel().equals(de.verkehrssimulation.walking.PedestrianState.WAITING_AT_CROSSING.label())
                    ? PEDESTRIAN_WAITING : PEDESTRIAN);
            g.fill(new Ellipse2D.Double(p.position().x() - r, p.position().y() - r, 2 * r, 2 * r));
        }
    }
}
