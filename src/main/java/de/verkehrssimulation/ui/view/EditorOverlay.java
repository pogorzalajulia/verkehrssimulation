package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.editor.EditSession;
import de.verkehrssimulation.editor.MapDraft;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.List;
import java.util.function.Function;

/**
 * Zeichnet den Kartenentwurf über die laufende Karte (S13): Raster (5 m), neue oder geänderte Straßen blau mit
 * Spurmittellinien und Richtungspfeilen, im Entwurf gelöschte Straßen rot durchgestrichen, neue Knoten blau,
 * das von einer Fehlermeldung betroffene Objekt rot umrandet und die angefangene Verbindung bis zur Maus mit
 * Länge. Die laufende Simulation bleibt bis zur Übernahme unverändert.
 */
final class EditorOverlay {

    private static final Color GRID = new Color(255, 255, 255, 60);
    private static final Color ADDED = new Color(30, 136, 229, 150);
    private static final Color ADDED_EDGE = new Color(0x0d47a1);
    private static final Color REMOVED = new Color(229, 57, 53, 140);
    private static final Color ERROR = new Color(0xd50000);
    private static final Color PENDING = new Color(0xffd600);

    private EditorOverlay() {
    }

    static void paint(Graphics2D g, RoadNetwork live, EditSession session, Vec2 mouse, double scale, Vec2 topLeft, Vec2 bottomRight) {
        float px = (float) (1.0 / scale);
        if (session.grid() && scale >= 0.8) {
            g.setColor(GRID);
            g.setStroke(new BasicStroke(px));
            double step = scale >= 2.0 ? MapDraft.GRID_M : MapDraft.GRID_M * 5;
            for (double x = Math.floor(topLeft.x() / step) * step; x <= bottomRight.x(); x += step) {
                g.draw(new Line2D.Double(x, topLeft.y(), x, bottomRight.y()));
            }
            for (double y = Math.floor(topLeft.y() / step) * step; y <= bottomRight.y(); y += step) {
                g.draw(new Line2D.Double(topLeft.x(), y, bottomRight.x(), y));
            }
        }
        RoadNetwork draft = session.draft().preview();
        for (Road r : draft.roads().values()) {
            boolean added = !live.hasRoad(r.id()) || live.road(r.id()).lanes().size() != r.lanes().size();
            if (!added) {
                continue;
            }
            for (Lane lane : r.lanes()) {
                g.setColor(ADDED);
                g.setStroke(new BasicStroke((float) lane.widthM(), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.draw(MapRenderer.path(lane.geometry()));
                g.setColor(ADDED_EDGE);
                g.setStroke(new BasicStroke(1.2f * px, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {6 * px, 4 * px}, 0f));
                g.draw(MapRenderer.path(lane.geometry()));
                arrow(g, lane, px);
            }
        }
        for (Road r : live.roads().values()) {
            if (draft.hasRoad(r.id())) {
                continue;
            }
            for (Lane lane : r.lanes()) {
                g.setColor(REMOVED);
                g.setStroke(new BasicStroke((float) lane.widthM() + 0.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.draw(MapRenderer.path(lane.geometry()));
                g.setColor(ERROR);
                g.setStroke(new BasicStroke(1.5f * px));
                for (double s = 4; s < lane.lengthM(); s += 12) {
                    Vec2 p = lane.geometry().pointAt(s);
                    double d = lane.widthM() / 2;
                    g.draw(new Line2D.Double(p.x() - d, p.y() - d, p.x() + d, p.y() + d));
                    g.draw(new Line2D.Double(p.x() - d, p.y() + d, p.x() + d, p.y() - d));
                }
            }
        }
        for (Intersection n : draft.intersections().values()) {
            if (!live.hasIntersection(n.id()) || !live.intersection(n.id()).control().equals(n.control())) {
                double r = Math.max(2.0, 5 * px);
                g.setColor(ADDED_EDGE);
                g.setStroke(new BasicStroke(2f * px));
                g.draw(new Ellipse2D.Double(n.position().x() - r, n.position().y() - r, 2 * r, 2 * r));
            }
        }
        for (de.verkehrssimulation.map.Place p : draft.places().values()) {
            if (!live.places().containsKey(p.id())) {
                double r = Math.max(2.0, 5 * px);
                g.setColor(ADDED);
                g.fill(new java.awt.geom.Rectangle2D.Double(p.position().x() - r, p.position().y() - r, 2 * r, 2 * r));
                g.setColor(ADDED_EDGE);
                g.setStroke(new BasicStroke(1.5f * px));
                g.draw(new Line2D.Double(p.position().x(), p.position().y(),
                        draft.intersection(p.accessIntersectionId()).position().x(), draft.intersection(p.accessIntersectionId()).position().y()));
            }
        }
        if (session.startNode() != null && draft.hasIntersection(session.startNode())) {
            Vec2 p = draft.intersection(session.startNode()).position();
            double r = Math.max(2.5, 7 * px);
            g.setColor(PENDING);
            g.setStroke(new BasicStroke(3f * px));
            g.draw(new Ellipse2D.Double(p.x() - r, p.y() - r, 2 * r, 2 * r));
        }
        if (session.controlPoint() != null) {
            Vec2 c = session.controlPoint();
            double r = Math.max(1.5, 4 * px);
            g.setColor(PENDING);
            g.fill(new Ellipse2D.Double(c.x() - r, c.y() - r, 2 * r, 2 * r));
        }
        EditSession.Preview preview = mouse == null ? null : session.pendingPreview(mouse);
        if (preview != null) {
            Path2D path = new Path2D.Double();
            List<Vec2> pts = preview.points();
            path.moveTo(pts.get(0).x(), pts.get(0).y());
            for (int i = 1; i < pts.size(); i++) {
                path.lineTo(pts.get(i).x(), pts.get(i).y());
            }
            g.setColor(PENDING);
            g.setStroke(new BasicStroke(2.5f * px, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {8 * px, 5 * px}, 0f));
            g.draw(path);
        }
        String object = session.lastFeedback().error() ? session.lastFeedback().objectId() : null;
        if (object != null) {
            g.setColor(ERROR);
            g.setStroke(new BasicStroke(3f * px));
            RoadNetwork net = draft.hasIntersection(object) || draft.hasRoad(object) ? draft : live;
            if (net.hasIntersection(object)) {
                Vec2 p = net.intersection(object).position();
                double r = Math.max(4.0, 9 * px);
                g.draw(new Ellipse2D.Double(p.x() - r, p.y() - r, 2 * r, 2 * r));
            } else if (net.hasRoad(object)) {
                for (Lane lane : net.road(object).lanes()) {
                    g.draw(MapRenderer.path(lane.geometry()));
                }
            }
        }
    }

    private static void arrow(Graphics2D g, Lane lane, float px) {
        double s = lane.lengthM() / 2;
        de.verkehrssimulation.map.Pose pose = lane.geometry().poseAt(s);
        Vec2 p = pose.position();
        Vec2 d = pose.direction();
        Vec2 n = d.rightNormal();
        double len = Math.max(1.5, 6 * px);
        Path2D tri = new Path2D.Double();
        tri.moveTo(p.x() + d.x() * len, p.y() + d.y() * len);
        tri.lineTo(p.x() - d.x() * len + n.x() * len * 0.6, p.y() - d.y() * len + n.y() * len * 0.6);
        tri.lineTo(p.x() - d.x() * len - n.x() * len * 0.6, p.y() - d.y() * len - n.y() * len * 0.6);
        tri.closePath();
        g.setColor(Color.WHITE);
        g.fill(tri);
    }

    /** Beschriftungen im Bildschirmsystem: Länge und Spuren der angefangenen Verbindung, letzte Rückmeldung. */
    static void paintLabels(Graphics2D g, EditSession session, Vec2 mouse, Function<Vec2, Point2D> toScreen) {
        RoadNetwork draft = session.draft().preview();
        for (de.verkehrssimulation.map.Place p : draft.places().values()) {
            if (session.draft().changed() && !session.draft().source().places().isEmpty()
                    && session.draft().changes().stream().anyMatch(c -> c.startsWith("Ziel " + p.id() + " "))) {
                Point2D sp = toScreen.apply(p.position());
                label(g, p.name() + " (" + p.kind().label() + ", neu)", sp.getX() + 10, sp.getY() + 4, new Color(13, 71, 161, 210), Color.WHITE);
            }
        }
        EditSession.Preview preview = mouse == null ? null : session.pendingPreview(mouse);
        if (preview != null) {
            Point2D sp = toScreen.apply(mouse);
            label(g, preview.text(), sp.getX() + 14, sp.getY() - 10, new Color(255, 214, 0, 235), new Color(0x212121));
        }
        EditSession.Feedback f = session.lastFeedback();
        if (f != null) {
            label(g, f.text(), 12, 52, f.error() ? new Color(213, 0, 0, 230) : new Color(13, 71, 161, 220), Color.WHITE);
        }
    }

    private static void label(Graphics2D g, String text, double x, double y, Color bg, Color fg) {
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text) + 8;
        g.setColor(bg);
        g.fillRoundRect((int) x - 4, (int) y - fm.getAscent() - 2, w, fm.getHeight() + 4, 8, 8);
        g.setColor(fg);
        g.drawString(text, (float) x, (float) y);
    }
}
