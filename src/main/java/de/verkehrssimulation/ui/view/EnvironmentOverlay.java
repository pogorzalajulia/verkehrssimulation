package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.simulation.SimulationSnapshot;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.MultipleGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;

/**
 * Darstellung von Wetter und Umgebungshelligkeit im Bildschirmsystem (S10, Abschnitt 6.6.1). Die
 * Überlagerung ist rein darstellend: Sie verändert kein Modell, und die Wirkungen (Tempo, Bremsen,
 * Sicht, Sensoren) stehen zusätzlich als Text in der Kopfzeile der Karte und in den Kennzahlen.
 * Regen- und Schneemuster bewegen sich mit dem Modelltick, nicht mit der Bildrate.
 */
final class EnvironmentOverlay {

    /** Deckkraft der Nachtabdunklung (0–255); Karte und Fahrzeuge bleiben auch nachts erkennbar. */
    static final int MAX_NIGHT_ALPHA = 105;

    private EnvironmentOverlay() {
    }

    static void paint(Graphics2D g, int width, int height, SimulationSnapshot.EnvironmentView env, long tick) {
        if (env == null) {
            return;
        }
        Weather w = env.weather();
        switch (w) {
            case RAIN -> {
                g.setColor(new Color(40, 60, 95, 45));
                g.fillRect(0, 0, width, height);
                g.setColor(new Color(200, 215, 235, 110));
                g.setStroke(new BasicStroke(1.2f));
                for (int i = 0; i < 160; i++) {
                    double x = Math.floorMod(i * 7919L + tick * 37L, Math.max(1, width + 40)) - 20;
                    double y = Math.floorMod(i * 104729L + tick * 53L, Math.max(1, height + 40)) - 20;
                    g.draw(new Line2D.Double(x, y, x - 4, y + 13));
                }
            }
            case SNOW -> {
                g.setColor(new Color(235, 240, 248, 60));
                g.fillRect(0, 0, width, height);
                g.setColor(new Color(255, 255, 255, 210));
                for (int i = 0; i < 180; i++) {
                    double x = Math.floorMod(i * 7919L + tick * 5L, Math.max(1, width));
                    double y = Math.floorMod(i * 104729L + tick * 11L, Math.max(1, height));
                    double r = 1.2 + (i % 3) * 0.7;
                    g.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
                }
            }
            case ICE -> {
                g.setColor(new Color(190, 225, 255, 55));
                g.fillRect(0, 0, width, height);
                frame(g, width, height, new Color(225, 245, 255, 150));
            }
            case FOG -> {
                g.setColor(new Color(235, 238, 240, 95));
                g.fillRect(0, 0, width, height);
                frame(g, width, height, new Color(240, 242, 244, 200));
            }
            case CLEAR -> {
                // keine Überlagerung
            }
        }
        double darkness = 1.0 - env.brightness();
        if (darkness > 0.0) {
            g.setColor(new Color(8, 16, 48, (int) Math.round(MAX_NIGHT_ALPHA * darkness)));
            g.fillRect(0, 0, width, height);
        }
    }

    /** Randabschattung von außen nach innen (Nebelschleier bzw. Raureif). */
    private static void frame(Graphics2D g, int width, int height, Color edge) {
        float radius = (float) Math.max(1.0, Math.hypot(width, height) / 2.0);
        RadialGradientPaint paint = new RadialGradientPaint(new Point2D.Double(width / 2.0, height / 2.0), radius,
                new float[] {0.45f, 1.0f}, new Color[] {new Color(edge.getRed(), edge.getGreen(), edge.getBlue(), 0), edge},
                MultipleGradientPaint.CycleMethod.NO_CYCLE);
        g.setPaint(paint);
        g.fillRect(0, 0, width, height);
    }
}
