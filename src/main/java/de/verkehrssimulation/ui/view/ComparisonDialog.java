package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.statistics.Comparison;
import de.verkehrssimulation.statistics.RunResult;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.List;
import java.util.function.Consumer;

/**
 * Vergleichsansicht „fest gegen adaptiv“ (S15): je Startwert beide absoluten Werte, die signierte Differenz
 * {@code adaptiv − fest} mit Einheit, der Prozentwert, die Fallzahlen beider Läufe und ein Hinweis bei fehlender
 * Stichprobe oder unterschiedlichen Stichprobengrößen; bei mehreren Startwerten Mittelwert und Spannweite der
 * Paardifferenzen. Ein Diagramm legt die Zeitreihen beider Läufe übereinander.
 */
final class ComparisonDialog {

    private ComparisonDialog() {
    }

    /** Öffnet die Ansicht; {@code save} speichert den Vergleich als Ergebnisdatei (oder {@code null}). */
    static JDialog show(Component parent, Comparison comparison, String title, Consumer<Comparison> save) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(parent), title, java.awt.Dialog.ModalityType.MODELESS);
        JPanel root = content(comparison);
        if (save != null) {
            JButton button = new JButton("Vergleich speichern …");
            button.addActionListener(e -> save.accept(comparison));
            JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            south.add(button);
            root.add(south, BorderLayout.SOUTH);
        }
        dialog.setContentPane(root);
        dialog.setSize(1100, 800);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        return dialog;
    }

    static JPanel content(Comparison c) {
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(new JLabel(header(c)), BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        JComboBox<String> seed = new JComboBox<>();
        for (Comparison.Pair p : c.pairs()) {
            seed.addItem("Startwert " + p.seed());
        }
        DefaultTableModel pairModel = ResultDialog.readOnly("Kennzahl", "fest", "adaptiv", "Differenz (adaptiv − fest)", "%",
                "Fälle fest / adaptiv", "Hinweis");
        JTable pairTable = new JTable(pairModel);
        ResultDialog.widths(pairTable, 300, 80, 80, 150, 70, 110, 320);
        ChartPanel chart = new ChartPanel();
        JComboBox<String> series = new JComboBox<>();
        RunResult first = c.pairs().get(0).fixed();
        for (RunResult.Series s : first.series()) {
            series.addItem(s.label() + " (" + s.unit() + ")");
        }
        Runnable refresh = () -> {
            Comparison.Pair p = c.pairs().get(Math.max(0, seed.getSelectedIndex()));
            fillPair(pairModel, p);
            int i = Math.max(0, series.getSelectedIndex());
            RunResult.Series f = p.fixed().series().get(i);
            RunResult.Series a = p.adaptive().series().get(i);
            chart.show(f.label() + " – Startwert " + p.seed(), f.unit(), ChartPanel.parseTime(p.fixed().run().startTimeOfDay()),
                    List.of(new ChartPanel.Line("fest", f.firstTick(), f.values()), new ChartPanel.Line("adaptiv", a.firstTick(), a.values())));
        };
        seed.addActionListener(e -> refresh.run());
        series.addActionListener(e -> refresh.run());
        JPanel pairPanel = new JPanel(new BorderLayout());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Paar:"));
        top.add(seed);
        top.add(new JLabel("Zeitreihe:"));
        top.add(series);
        pairPanel.add(top, BorderLayout.NORTH);
        javax.swing.JSplitPane split = new javax.swing.JSplitPane(javax.swing.JSplitPane.VERTICAL_SPLIT, ResultDialog.scroll(pairTable), chart);
        split.setResizeWeight(0.6);
        pairPanel.add(split, BorderLayout.CENTER);
        tabs.addTab("Paarvergleich je Startwert", pairPanel);
        DefaultTableModel sumModel = ResultDialog.readOnly("Kennzahl", "Einheit", "Paare mit Wert", "Mittel der Differenzen", "kleinste",
                "größte");
        for (Comparison.Summary s : c.summary()) {
            sumModel.addRow(new Object[] {s.label(), s.unit(), s.pairs(), signed(s.meanDifference()), signed(s.minDifference()),
                    signed(s.maxDifference())});
        }
        JTable sumTable = new JTable(sumModel);
        ResultDialog.widths(sumTable, 340, 70, 100, 150, 110, 110);
        tabs.addTab("Zusammenfassung über " + c.pairs().size() + " Startwert(e)", ResultDialog.scroll(sumTable));
        tabs.addTab("Kreuzungen fest", ResultDialog.scroll(ResultDialog.intersectionTable(first)));
        tabs.addTab("Kreuzungen adaptiv", ResultDialog.scroll(ResultDialog.intersectionTable(c.pairs().get(0).adaptive())));
        root.add(tabs, BorderLayout.CENTER);
        refresh.run();
        return root;
    }

    static void fillPair(DefaultTableModel model, Comparison.Pair p) {
        model.setRowCount(0);
        for (Comparison.Difference d : p.differences()) {
            model.addRow(new Object[] {d.label(), ResultDialog.value(d.fixed(), d.unit()), ResultDialog.value(d.adaptive(), d.unit()),
                    Double.isNaN(d.difference()) ? "–" : signed(d.difference()) + " " + d.unit(),
                    Double.isNaN(d.percent()) ? "–" : signed(d.percent()), d.samplesFixed() + " / " + d.samplesAdaptive(),
                    d.note() == null ? "" : d.note()});
        }
    }

    static String header(Comparison c) {
        RunResult f = c.pairs().get(0).fixed();
        StringBuilder seeds = new StringBuilder();
        for (Comparison.Pair p : c.pairs()) {
            seeds.append(seeds.isEmpty() ? "" : ", ").append(p.seed());
        }
        return "<html><b>Vergleich fest gegen adaptiv: " + ResultDialog.esc(c.experimentLabel()) + "</b> · Startwerte " + seeds
                + " · Messfenster [" + f.window().from() + ", " + f.window().to() + ") · Vergleichskreuzung " + f.run().focusIntersection()
                + "<br>" + ResultDialog.esc(c.question()) + "<br>" + ResultDialog.esc(c.note() == null ? "" : c.note())
                + "<br>Differenz = adaptiv − fest in der Einheit der Kennzahl; negative Wartezeit-Differenz = adaptiv kürzer.</html>";
    }

    static String signed(double v) {
        if (Double.isNaN(v)) {
            return "–";
        }
        String s = Units.format("%.1f", v);
        return v > 0 ? "+" + s : s;
    }
}
