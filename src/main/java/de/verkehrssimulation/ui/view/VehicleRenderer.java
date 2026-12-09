package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.simulation.VehicleSnapshot;
import de.verkehrssimulation.vehicle.VehicleType;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Prozedurale Draufsicht aller zehn Fahrzeugtypen mit Java2D (keine Bilddateien). Gezeichnet wird
 * im Fahrzeuglokalsystem in Metern: x zeigt nach vorn, die Front liegt bei x = 0, das Heck bei
 * x = −Länge, y quer zur Fahrtrichtung. Sichtbare Größe und Belegung kommen aus denselben Maßen.
 */
public final class VehicleRenderer {

    private static final Color[] PALETTE = {
        new Color(0x2f6fb5), new Color(0xc0392b), new Color(0x27ae60), new Color(0x8e44ad),
        new Color(0xd68910), new Color(0x16a085), new Color(0x7f8c8d), new Color(0x34495e),
        new Color(0xb9770e), new Color(0x1f618d)
    };
    private static final Color GLASS = new Color(0x9ec9e8);
    private static final Color DARK = new Color(0x222222);
    private static final Color LIGHT = new Color(0xfff6c4);
    private static final Color BRAKE = new Color(0xff2020);

    private VehicleRenderer() {
    }

    /** Lackfarbe nach ID; gleiche Farbe bei zwei Fahrzeugen ändert nichts an ihren verschiedenen IDs. */
    public static Color paint(int id) {
        return PALETTE[Math.floorMod(id * 7, PALETTE.length)];
    }

    /**
     * Zeichnet ein Fahrzeug in der Detailansicht. {@code g} trägt bereits die Kameratransformation.
     */
    public static void drawDetailed(Graphics2D g, VehicleType type, int id, Vec2 front, Vec2 rear,
                                    boolean braking, boolean selected) {
        AffineTransform saved = g.getTransform();
        Vec2 dir = front.minus(rear);
        double heading = dir.length() < 1e-9 ? 0 : dir.heading();
        g.translate(front.x(), front.y());
        g.rotate(heading);
        double l = type.lengthM();
        double w = type.widthM();
        Color body = paint(id);
        switch (type) {
            case CAR -> drawCar(g, l, w, body, false);
            case POLICE -> drawPolice(g, l, w);
            case AMBULANCE -> drawAmbulance(g, l, w);
            case TRUCK -> drawTruck(g, l, w, body);
            case FIRE_ENGINE -> drawFireEngine(g, l, w);
            case TOW_TRUCK -> drawTowTruck(g, l, w);
            case BUS -> drawBus(g, l, w);
            case TRAM -> drawTram(g, l, w);
            case MOTORCYCLE -> drawTwoWheeler(g, l, w, body, true);
            case BICYCLE -> drawTwoWheeler(g, l, w, body, false);
        }
        if (braking && type != VehicleType.BICYCLE) {
            g.setColor(BRAKE);
            double lw = Math.min(0.5, w * 0.2);
            g.fill(new Rectangle2D.Double(-l, -w / 2 + 0.1, 0.25, lw));
            g.fill(new Rectangle2D.Double(-l, w / 2 - 0.1 - lw, 0.25, lw));
        }
        if (selected) {
            g.setColor(new Color(255, 215, 0));
            g.setStroke(new BasicStroke(0.35f));
            g.draw(new RoundRectangle2D.Double(-l - 0.6, -w / 2 - 0.6, l + 1.2, w + 1.2, 1, 1));
        }
        g.setTransform(saved);
    }

    private static void drawCar(Graphics2D g, double l, double w, Color body, boolean keepRoof) {
        g.setColor(body);
        g.fill(new RoundRectangle2D.Double(-l, -w / 2, l, w, 1.0, 1.0));
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-l * 0.40, -w / 2 + 0.18, l * 0.12, w - 0.36)); // Frontscheibe
        g.fill(new Rectangle2D.Double(-l * 0.86, -w / 2 + 0.22, l * 0.08, w - 0.44)); // Heckscheibe
        g.setColor(keepRoof ? body : body.darker());
        g.fill(new Rectangle2D.Double(-l * 0.76, -w / 2 + 0.22, l * 0.36, w - 0.44)); // Dach
        g.setColor(DARK);
        double wheel = 0.35;
        for (double x : new double[] {-l * 0.22, -l * 0.80}) {
            g.fill(new Rectangle2D.Double(x - 0.3, -w / 2 - 0.05, 0.6, wheel * 0.4));
            g.fill(new Rectangle2D.Double(x - 0.3, w / 2 - wheel * 0.4 + 0.05, 0.6, wheel * 0.4));
        }
        g.setColor(LIGHT);
        g.fill(new Ellipse2D.Double(-0.25, -w / 2 + 0.15, 0.22, 0.35));
        g.fill(new Ellipse2D.Double(-0.25, w / 2 - 0.5, 0.22, 0.35));
    }

    private static void drawPolice(Graphics2D g, double l, double w) {
        drawCar(g, l, w, new Color(0xf2f2f2), false);
        g.setColor(new Color(0x1a5e20));
        g.fill(new Rectangle2D.Double(-l * 0.95, -w / 2, l * 0.9, 0.18)); // Seitenmarkierung
        g.fill(new Rectangle2D.Double(-l * 0.95, w / 2 - 0.18, l * 0.9, 0.18));
        g.setColor(new Color(0x1565c0));
        g.fill(new Rectangle2D.Double(-l * 0.60, -w / 2 + 0.25, 0.3, w - 0.5)); // Dachbalken
    }

    private static void drawAmbulance(Graphics2D g, double l, double w) {
        g.setColor(new Color(0xfafafa));
        g.fill(new RoundRectangle2D.Double(-l, -w / 2, l, w, 0.6, 0.6));
        g.setColor(new Color(0xe0e0e0));
        g.fill(new Rectangle2D.Double(-l, -w / 2, l * 0.70, w)); // Kastenaufbau
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-1.1, -w / 2 + 0.2, 0.35, w - 0.4));
        g.setColor(new Color(0xd32f2f));
        double cx = -l * 0.38;
        g.fill(new Rectangle2D.Double(cx - 0.9, -0.25, 1.8, 0.5)); // medizinisches Kreuz
        g.fill(new Rectangle2D.Double(cx - 0.25, -0.9, 0.5, 1.8));
        g.setColor(new Color(0xff6f00));
        g.fill(new Rectangle2D.Double(-l, -w / 2, l, 0.15));
        g.fill(new Rectangle2D.Double(-l, w / 2 - 0.15, l, 0.15));
    }

    private static void drawTruck(Graphics2D g, double l, double w, Color body) {
        double cab = 2.3;
        g.setColor(new Color(0xd5d8dc));
        g.fill(new Rectangle2D.Double(-l, -w / 2, l - cab - 0.3, w)); // Kofferaufbau
        g.setColor(new Color(0xaab7b8));
        for (double x = -l + 1.5; x < -cab - 0.5; x += 1.5) {
            g.draw(new Line2D.Double(x, -w / 2, x, w / 2));
        }
        g.setColor(body);
        g.fill(new RoundRectangle2D.Double(-cab, -w / 2, cab, w, 0.5, 0.5)); // abgesetztes Fahrerhaus
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-0.7, -w / 2 + 0.2, 0.4, w - 0.4));
    }

    private static void drawFireEngine(Graphics2D g, double l, double w) {
        g.setColor(new Color(0xc62828));
        g.fill(new Rectangle2D.Double(-l, -w / 2, l, w));
        g.setColor(new Color(0x8e1b1b));
        for (double x = -l + 0.8; x < -2.6; x += 1.4) {
            g.fill(new Rectangle2D.Double(x, -w / 2, 1.0, 0.25)); // Gerätefächer
            g.fill(new Rectangle2D.Double(x, w / 2 - 0.25, 1.0, 0.25));
        }
        g.setColor(new Color(0xbdbdbd));
        g.setStroke(new BasicStroke(0.12f));
        g.draw(new Line2D.Double(-l + 0.5, -0.45, -1.5, -0.45)); // Leiter
        g.draw(new Line2D.Double(-l + 0.5, 0.45, -1.5, 0.45));
        for (double x = -l + 0.8; x < -1.5; x += 0.6) {
            g.draw(new Line2D.Double(x, -0.45, x, 0.45));
        }
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-0.7, -w / 2 + 0.2, 0.4, w - 0.4));
    }

    private static void drawTowTruck(Graphics2D g, double l, double w) {
        double cab = 2.4;
        g.setColor(new Color(0x616161));
        g.fill(new Rectangle2D.Double(-l, -w / 2, l - cab, w)); // Ladeplattform
        g.setColor(new Color(0x9e9e9e));
        g.setStroke(new BasicStroke(0.1f));
        for (double x = -l + 0.5; x < -cab; x += 0.7) {
            g.draw(new Line2D.Double(x, -w / 2 + 0.1, x, w / 2 - 0.1));
        }
        g.setColor(new Color(0xf9a825));
        g.fill(new RoundRectangle2D.Double(-cab, -w / 2, cab, w, 0.5, 0.5));
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-0.7, -w / 2 + 0.2, 0.4, w - 0.4));
        g.setColor(new Color(0xff6f00));
        g.fill(new Rectangle2D.Double(-cab + 0.3, -0.5, 0.3, 1.0)); // Warnlicht
    }

    private static void drawBus(Graphics2D g, double l, double w) {
        g.setColor(new Color(0xf4d03f));
        g.fill(new RoundRectangle2D.Double(-l, -w / 2, l, w, 0.8, 0.8));
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-l + 0.6, -w / 2 + 0.1, l - 1.4, 0.3)); // Fensterband
        g.fill(new Rectangle2D.Double(-l + 0.6, w / 2 - 0.4, l - 1.4, 0.3));
        g.fill(new Rectangle2D.Double(-0.5, -w / 2 + 0.2, 0.35, w - 0.4));
        g.setColor(DARK);
        for (double x : new double[] {-1.8, -l / 2, -l + 1.6}) {
            g.fill(new Rectangle2D.Double(x - 0.5, w / 2 - 0.12, 1.0, 0.12)); // Türausschnitte
        }
    }

    private static void drawTram(Graphics2D g, double l, double w) {
        int modules = 3;
        double gap = 0.4;
        double moduleLength = (l - gap * (modules - 1)) / modules;
        for (int i = 0; i < modules; i++) {
            double x = -(i + 1) * moduleLength - i * gap;
            g.setColor(new Color(0xe74c3c));
            g.fill(new RoundRectangle2D.Double(x, -w / 2, moduleLength, w, 0.6, 0.6));
            g.setColor(GLASS);
            g.fill(new Rectangle2D.Double(x + 0.5, -w / 2 + 0.1, moduleLength - 1.0, 0.28));
            g.fill(new Rectangle2D.Double(x + 0.5, w / 2 - 0.38, moduleLength - 1.0, 0.28));
            if (i < modules - 1) {
                g.setColor(DARK);
                g.fill(new Rectangle2D.Double(x - gap, -w / 2 + 0.3, gap, w - 0.6)); // Gelenk
            }
        }
        g.setColor(GLASS);
        g.fill(new Rectangle2D.Double(-0.6, -w / 2 + 0.25, 0.4, w - 0.5)); // Frontscheibe
        g.setColor(DARK);
        g.setStroke(new BasicStroke(0.12f));
        double px = -moduleLength * 0.5;
        g.draw(new Line2D.Double(px - 0.8, 0, px + 0.8, 0)); // Stromabnehmer
        g.draw(new Line2D.Double(px - 0.8, -0.6, px - 0.8, 0.6));
        g.draw(new Line2D.Double(px + 0.8, -0.6, px + 0.8, 0.6));
    }

    private static void drawTwoWheeler(Graphics2D g, double l, double w, Color body, boolean motor) {
        g.setColor(DARK);
        double r = motor ? 0.32 : 0.34;
        g.fill(new Ellipse2D.Double(-r * 2, -0.08, r * 2, 0.16)); // Vorderrad
        g.fill(new Ellipse2D.Double(-l, -0.08, r * 2, 0.16)); // Hinterrad
        g.setColor(motor ? body : new Color(0x455a64));
        g.setStroke(new BasicStroke(motor ? 0.3f : 0.08f));
        g.draw(new Line2D.Double(-l + r, 0, -r, 0)); // Rahmen bzw. Verkleidung
        g.setStroke(new BasicStroke(0.08f));
        g.setColor(DARK);
        g.draw(new Line2D.Double(-r * 1.6, -w / 2, -r * 1.6, w / 2)); // Lenker
        g.setColor(motor ? DARK : body);
        g.fill(new Ellipse2D.Double(-l * 0.62, -0.22, 0.45, 0.44)); // Person
        g.setColor(new Color(0xf0c8a0));
        g.fill(new Ellipse2D.Double(-l * 0.55, -0.12, 0.24, 0.24));
    }

    /**
     * Blaulicht eines Einsatzfahrzeugs (S11): auf Anfahrt ein blinkender blauer Schein um das Fahrzeug,
     * an der Einsatzstelle ein ruhiger gelber Rahmen („vor Ort“). Mindestgröße in Bildpunkten, damit es
     * auch in der Übersicht erkennbar bleibt.
     */
    public static void drawBeacon(Graphics2D g, VehicleSnapshot.BodyPose pose, boolean blink, double scale, boolean active) {
        Vec2 c = pose.center();
        double r = Math.max(pose.front().distanceTo(pose.rear()) * 0.75, 9.0 / scale);
        if (active) {
            g.setColor(blink ? new Color(30, 110, 255, 120) : new Color(120, 180, 255, 55));
            g.fill(new java.awt.geom.Ellipse2D.Double(c.x() - r, c.y() - r, 2 * r, 2 * r));
            g.setColor(blink ? new Color(0, 70, 230) : new Color(90, 150, 255));
            g.setStroke(new BasicStroke((float) Math.max(0.3, 1.5 / scale)));
            g.draw(new java.awt.geom.Ellipse2D.Double(c.x() - r, c.y() - r, 2 * r, 2 * r));
        } else {
            g.setColor(new Color(255, 193, 7, 200));
            g.setStroke(new BasicStroke((float) Math.max(0.3, 1.5 / scale), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    10f, new float[]{(float) (3 / scale), (float) (2 / scale)}, 0f));
            g.draw(new java.awt.geom.Ellipse2D.Double(c.x() - r, c.y() - r, 2 * r, 2 * r));
        }
    }

    /** Vereinfachte Form der Analyseansicht: Rechteck, Richtungskeil, Farbe nach Tempo. */
    public static void drawAnalysis(Graphics2D g, VehicleType type, Vec2 front, Vec2 rear, double speedRatio, boolean selected) {
        AffineTransform saved = g.getTransform();
        Vec2 dir = front.minus(rear);
        g.translate(front.x(), front.y());
        g.rotate(dir.length() < 1e-9 ? 0 : dir.heading());
        double l = type.lengthM();
        double w = Math.max(1.2, type.widthM());
        float ratio = (float) Math.max(0.0, Math.min(1.0, speedRatio));
        g.setColor(Color.getHSBColor(ratio * 0.33f, 0.85f, 0.85f)); // rot = steht, grün = frei
        g.fill(new Rectangle2D.Double(-l, -w / 2, l, w));
        Path2D wedge = new Path2D.Double();
        wedge.moveTo(0, 0);
        wedge.lineTo(-Math.min(1.5, l * 0.4), -w / 2);
        wedge.lineTo(-Math.min(1.5, l * 0.4), w / 2);
        wedge.closePath();
        g.setColor(DARK);
        g.fill(wedge);
        if (selected) {
            g.setColor(new Color(0x1565c0));
            g.setStroke(new BasicStroke(0.5f));
            g.draw(new Rectangle2D.Double(-l - 0.8, -w / 2 - 0.8, l + 1.6, w + 1.6));
        }
        g.setTransform(saved);
    }
}
