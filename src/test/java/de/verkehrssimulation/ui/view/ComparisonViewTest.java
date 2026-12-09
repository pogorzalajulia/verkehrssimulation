package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.experiment.ComparisonRunner;
import de.verkehrssimulation.experiment.Experiment;
import de.verkehrssimulation.experiment.ExperimentPlan;
import de.verkehrssimulation.statistics.Comparison;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** S15: Diagramm und Vergleichsansicht (ohne Fenster prüfbar). */
public final class ComparisonViewTest {

    private ComparisonViewTest() {
    }

    public static void register(TestRegistry r) {
        r.add("Diagramm: Blockmittel und Blockhöchstwert – eine kurze Spitze geht beim Verdichten nicht verloren", () -> {
            List<Double> values = new ArrayList<>();
            for (int i = 0; i < 3600; i++) {
                values.add(i == 1234 ? 50.0 : 1.0);
            }
            values.set(10, Double.NaN);
            double[][] b = ChartPanel.blocks(values, 360);
            Check.equal(360, b[0].length, "360 Blöcke zu je 10 s");
            Check.near(50.0, b[1][123], 0.0, "Spitze im Höchstwert");
            Check.near((9 * 1.0 + 50.0) / 10.0, b[0][123], 1e-12, "Mittel des Blocks");
            Check.near(1.0, b[0][1], 0.0, "fehlender Wert zählt nicht mit");
            double[][] few = ChartPanel.blocks(List.of(2.0, 4.0), 360);
            Check.equal(2, few[0].length, "nie mehr Blöcke als Werte");
            Check.equal(6 * 3600 + 10 * 60, ChartPanel.parseTime("06:10:00"), "Uhrzeit der Achse");
        });

        r.add("Vergleichsansicht: absolute Werte beider Läufe, signierte Differenz, Fälle, Hinweis und überlagerte Zeitreihen", () -> {
            Comparison.Pair p = ComparisonRunner.pair(Experiment.LOW_TRAFFIC, 42, "Test", "jetzt");
            Comparison c = Comparison.of("schwach", "Schwacher Verkehr", ExperimentPlan.QUESTION, List.of(p), "Test");
            JPanel content = ComparisonDialog.content(c);
            JLabel head = StorageViewTest.find(content, JLabel.class);
            Check.contains(head.getText(), "Messfenster [06:10:00, 07:10:00)", "Fenster im Kopf");
            Check.contains(head.getText(), "Differenz = adaptiv − fest", "Vorzeichenregel erklärt");
            JTable table = StorageViewTest.find(content, JTable.class);
            Check.equal(p.differences().size(), table.getRowCount(), "eine Zeile je Kennzahl");
            Check.equal("Differenz (adaptiv − fest)", table.getColumnName(3), "Spalte");
            int row = -1;
            for (int i = 0; i < table.getRowCount(); i++) {
                if (p.differences().get(i).metricId().equals("averageWaitingTime")) {
                    row = i;
                }
            }
            Comparison.Difference d = p.difference("averageWaitingTime");
            Check.equal(ResultDialog.value(d.fixed(), "s"), table.getValueAt(row, 1), "fester Wert");
            Check.equal(ResultDialog.value(d.adaptive(), "s"), table.getValueAt(row, 2), "adaptiver Wert");
            Check.equal(ComparisonDialog.signed(d.difference()) + " s", table.getValueAt(row, 3), "Differenz mit Vorzeichen und Einheit");
            Check.equal(d.samplesFixed() + " / " + d.samplesAdaptive(), table.getValueAt(row, 5), "Fallzahlen");
            Check.equal("+1,5", ComparisonDialog.signed(1.5).replace('.', ','), "Pluszeichen");
            ChartPanel chart = StorageViewTest.find(content, ChartPanel.class);
            chart.setSize(700, 260);
            BufferedImage img = new BufferedImage(700, 260, BufferedImage.TYPE_INT_RGB);
            chart.paint(img.getGraphics());
            boolean blue = false;
            boolean orange = false;
            for (int x = 0; x < 700; x++) {
                for (int y = 0; y < 260; y++) {
                    blue |= img.getRGB(x, y) == 0xff1565c0;
                    orange |= img.getRGB(x, y) == 0xffe65100;
                }
            }
            Check.isTrue(blue && orange, "Linien „fest“ und „adaptiv“ übereinander");
        });
    }
}
