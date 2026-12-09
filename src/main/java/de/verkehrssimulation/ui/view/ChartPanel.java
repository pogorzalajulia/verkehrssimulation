package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Liniendiagramm für Zeitreihen je Sekunde (S15, Abschnitt 9.1 „Zeitreihen“). Mehrere Reihen (z. B. fest und adaptiv)
 * teilen Achsen und Legende. Lange Reihen werden zu Anzeigeblöcken zusammengefasst: die Linie zeigt das Blockmittel,
 * ein heller Streifen den Höchstwert des Blocks – so verschwindet eine kurze Spitze (etwa eine kurze Schlange) nicht im
 * Mittelwert. Fehlende Werte unterbrechen die Linie. Die x-Achse zeigt Uhrzeiten, wenn die Startzeit bekannt ist.
 */
final class ChartPanel extends JComponent {

    private static final long serialVersionUID = 1L;
    static final Color[] COLORS = {new Color(0x1565c0), new Color(0xe65100), new Color(0x2e7d32), new Color(0x6a1b9a)};

    /** Eine Reihe: Wert i gehört zum Zeitstempel {@code firstTick + i}. */
    record Line(String name, long firstTick, List<Double> values) {
    }

    private transient List<Line> lines = List.of();
    private String unit = "";
    private int startSecondOfDay = -1;
    private String title = "";

    ChartPanel() {
        setPreferredSize(new Dimension(900, 260));
    }

    void show(String chartTitle, String chartUnit, int startSecond, List<Line> data) {
        this.title = chartTitle == null ? "" : chartTitle;
        this.unit = chartUnit == null ? "" : chartUnit;
        this.startSecondOfDay = startSecond;
        this.lines = List.copyOf(data);
        repaint();
    }

    /** Blockbildung: je Block Mittel und Höchstwert der vorhandenen Werte ({@code NaN}, wenn der Block leer ist). */
    static double[][] blocks(List<Double> values, int blockCount) {
        int n = values.size();
        int blocks = Math.max(1, Math.min(n, blockCount));
        double[][] out = new double[2][blocks];
        for (int b = 0; b < blocks; b++) {
            int from = (int) ((long) b * n / blocks);
            int to = (int) ((long) (b + 1) * n / blocks);
            double sum = 0;
            double max = Double.NaN;
            int count = 0;
            for (int i = from; i < to; i++) {
                double v = values.get(i);
                if (!Double.isNaN(v)) {
                    sum += v;
                    max = Double.isNaN(max) ? v : Math.max(max, v);
                    count++;
                }
            }
            out[0][b] = count == 0 ? Double.NaN : sum / count;
            out[1][b] = max;
        }
        return out;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, getWidth(), getHeight());
        FontMetrics fm = g.getFontMetrics();
        boolean any = lines.stream().anyMatch(l -> !l.values().isEmpty());
        if (!any) {
            g.setColor(Color.DARK_GRAY);
            g.drawString("keine Zeitreihenwerte im Messfenster", 20, 30);
            g.dispose();
            return;
        }
        int left = 64;
        int right = getWidth() - 16;
        int top = 22;
        int bottom = getHeight() - 30;
        int plotWidth = Math.max(10, right - left);
        long firstTick = Long.MAX_VALUE;
        long lastTick = Long.MIN_VALUE;
        double max = 0;
        List<double[][]> agg = new ArrayList<>();
        for (Line l : lines) {
            double[][] b = blocks(l.values(), plotWidth / 2);
            agg.add(b);
            if (!l.values().isEmpty()) {
                firstTick = Math.min(firstTick, l.firstTick());
                lastTick = Math.max(lastTick, l.firstTick() + l.values().size() - 1);
            }
            for (double v : b[1]) {
                if (!Double.isNaN(v)) {
                    max = Math.max(max, v);
                }
            }
        }
        max = max <= 0 ? 1 : niceCeiling(max * 1.05);
        long span = Math.max(1, lastTick - firstTick);
        g.setColor(new Color(0xeeeeee));
        for (int i = 0; i <= 4; i++) {
            int y = bottom - (bottom - top) * i / 4;
            g.drawLine(left, y, right, y);
            g.setColor(Color.DARK_GRAY);
            String label = Units.format(max >= 20 ? "%.0f" : "%.1f", max * i / 4);
            g.drawString(label, left - 6 - fm.stringWidth(label), y + 4);
            g.setColor(new Color(0xeeeeee));
        }
        g.setColor(Color.DARK_GRAY);
        g.drawLine(left, bottom, right, bottom);
        for (int i = 0; i <= 4; i++) {
            long t = firstTick + span * i / 4;
            String label = startSecondOfDay >= 0 ? Units.formatTimeOfDay(startSecondOfDay + t).substring(0, 5) : "Tick " + t;
            int x = left + plotWidth * i / 4;
            g.drawLine(x, bottom, x, bottom + 3);
            g.drawString(label, Math.min(right - fm.stringWidth(label), Math.max(left, x - fm.stringWidth(label) / 2)), bottom + 17);
        }
        g.drawString(title + (unit.isEmpty() ? "" : " (" + unit + ")"), left, 14);
        for (int li = 0; li < lines.size(); li++) {
            Line l = lines.get(li);
            double[][] b = agg.get(li);
            int blocks = b[0].length;
            Color c = COLORS[li % COLORS.length];
            double t0 = l.firstTick() - firstTick;
            double perBlock = l.values().size() / (double) blocks;
            if (perBlock > 1.0) {
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 50));
                for (int k = 0; k < blocks; k++) {
                    if (!Double.isNaN(b[1][k]) && !Double.isNaN(b[0][k])) {
                        int x = (int) (left + plotWidth * (t0 + k * perBlock) / span);
                        int w = Math.max(1, (int) Math.ceil(plotWidth * perBlock / span));
                        int yMax = (int) (bottom - (bottom - top) * b[1][k] / max);
                        int yMean = (int) (bottom - (bottom - top) * b[0][k] / max);
                        g.fillRect(x, yMax, w, Math.max(1, yMean - yMax));
                    }
                }
            }
            Path2D path = new Path2D.Double();
            boolean open = false;
            for (int k = 0; k < blocks; k++) {
                double v = b[0][k];
                double x = left + plotWidth * (t0 + (k + 0.5) * perBlock) / span;
                if (Double.isNaN(v)) {
                    open = false;
                    continue;
                }
                double y = bottom - (bottom - top) * v / max;
                if (open) {
                    path.lineTo(x, y);
                } else {
                    path.moveTo(x, y);
                    open = true;
                }
            }
            g.setColor(c);
            g.setStroke(new BasicStroke(1.6f));
            g.draw(path);
            int lx = right - 160;
            int ly = top + 4 + li * 16;
            g.fillRect(lx, ly - 8, 14, 4);
            g.setColor(Color.DARK_GRAY);
            g.drawString(l.name(), lx + 20, ly - 2);
        }
        g.dispose();
    }

    private static double niceCeiling(double v) {
        double magnitude = Math.pow(10, Math.floor(Math.log10(v)));
        for (double step : new double[] {1, 2, 2.5, 5, 10}) {
            if (step * magnitude >= v) {
                return step * magnitude;
            }
        }
        return 10 * magnitude;
    }

    /** Sekunde des Tages aus „HH:MM:SS“ oder −1. */
    static int parseTime(String hhmmss) {
        try {
            String[] p = hhmmss.split(":");
            return Integer.parseInt(p[0]) * 3600 + Integer.parseInt(p[1]) * 60 + (p.length > 2 ? Integer.parseInt(p[2]) : 0);
        } catch (RuntimeException ex) {
            return -1;
        }
    }
}
