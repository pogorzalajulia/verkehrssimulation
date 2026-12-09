package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.simulation.RunMeasurement;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JTable;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.List;

/** S14: Menü „Datei“ und Ergebnisansicht (ohne Fenster prüfbar). */
public final class StorageViewTest {

    private StorageViewTest() {
    }

    static <T extends Component> T find(Container root, Class<T> type) {
        for (Component c : root.getComponents()) {
            if (type.isInstance(c)) {
                return type.cast(c);
            }
            if (c instanceof Container inner) {
                T found = find(inner, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    public static void register(TestRegistry r) {
        r.add("Menü „Datei“ bietet Stand, Karte und Ergebnis zum Speichern und Öffnen an", () -> {
            de.verkehrssimulation.ui.controller.SimulationController controller =
                    new de.verkehrssimulation.ui.controller.SimulationController(ScenarioLibrary.starter());
            try {
                JMenu menu = new FileMenu(new JPanel(), controller, null).build();
                Check.equal("Datei", menu.getText(), "Titel");
                Check.equal(List.of("Stand speichern …", "Stand öffnen …", "Karte speichern …", "Karte öffnen …", "Ergebnis anzeigen",
                        "Ergebnis speichern …", "Ergebnis öffnen …"), FileMenu.labels(menu), "Einträge");
                JMenu analysis = new FileMenu(new JPanel(), controller, null).buildAnalysis();
                Check.equal(List.of("Vergleichslauf vorbereiten …", "Bis Messende rechnen", "Ergebnisse vergleichen (fest/adaptiv) …",
                        "Automatischer Vergleich …", "Ergebnis anzeigen"), FileMenu.labels(analysis), "Auswertung");
            } finally {
                controller.shutdown();
            }
        });

        r.add("Ergebnisansicht: Kopf mit Karte und Fenster, Tabelle aller Kennzahlen, „keine Daten“, Zeitreihe zeichnet", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(240);
            RunResult res = RunMeasurement.measure(sim, 0, 240, "Test", "jetzt");
            JPanel content = ResultDialog.content(res);
            JTable table = find(content, JTable.class);
            Check.equal(res.metrics().size(), table.getRowCount(), "eine Zeile je Kennzahl");
            Check.equal("Kennzahl", table.getColumnName(0), "Spalte");
            Check.equal("Fälle", table.getColumnName(3), "Stichprobengröße sichtbar");
            JLabel head = find(content, JLabel.class);
            Check.contains(head.getText(), "Messfenster", "Kopf");
            boolean noData = false;
            for (int i = 0; i < table.getRowCount(); i++) {
                noData |= "keine Daten".equals(table.getValueAt(i, 1));
            }
            Check.isTrue(noData || res.metrics().stream().noneMatch(m -> Double.isNaN(m.value())), "fehlende Werte als „keine Daten“");
            ChartPanel chart = find(content, ChartPanel.class);
            chart.setSize(600, 240);
            BufferedImage img = new BufferedImage(600, 240, BufferedImage.TYPE_INT_RGB);
            chart.paint(img.getGraphics());
            boolean blue = false;
            for (int x = 0; x < 600 && !blue; x++) {
                for (int y = 0; y < 240 && !blue; y++) {
                    blue = img.getRGB(x, y) == 0xff1565c0;
                }
            }
            Check.isTrue(blue, "Linie der Zeitreihe gezeichnet");
        });
    }
}
