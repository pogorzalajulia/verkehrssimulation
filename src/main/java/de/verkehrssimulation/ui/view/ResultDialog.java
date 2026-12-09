package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.statistics.ServiceRecords;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ergebnisansicht (S14/S15): zeigt ein Ergebnis – aus dem laufenden Lauf oder aus einer Datei – ohne erneut zu
 * simulieren. Oben Szenario, Karte mit Revision, Startwert, Parameter, Ampelmodi und Messfenster; darunter Reiter für
 * die Kennzahlen (Wert, Einheit, Fälle, Definition; „keine Daten“ statt 0), Kreuzungen (Durchfahrten, Wartezeit und
 * Rückstau je Richtung, leere Grünzeiten), Straßen (Einfahrten, meistbefahrene Straße), Ereignisse und Einsätze sowie
 * die Zeitreihen als Diagramm.
 */
final class ResultDialog {

    private ResultDialog() {
    }

    static JDialog show(Component parent, RunResult result, String title) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(parent), title, java.awt.Dialog.ModalityType.MODELESS);
        dialog.setContentPane(content(result));
        dialog.setSize(1040, 760);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        return dialog;
    }

    static JPanel content(RunResult r) {
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(new JLabel(header(r)), BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Kennzahlen", metricsPanel(r));
        tabs.addTab("Kreuzungen", scroll(intersectionTable(r)));
        tabs.addTab("Straßen", scroll(roadTable(r)));
        tabs.addTab("Ereignisse und Einsätze", scroll(eventTable(r)));
        tabs.addTab("Zeitreihen", seriesPanel(r));
        root.add(tabs, BorderLayout.CENTER);
        root.add(new JLabel(samples(r)), BorderLayout.SOUTH);
        return root;
    }

    private static JPanel metricsPanel(RunResult r) {
        DefaultTableModel model = readOnly("Kennzahl", "Wert", "Einheit", "Fälle", "Definition");
        for (RunResult.Metric m : r.metrics()) {
            model.addRow(new Object[] {m.label(), value(m.value(), m.unit()), m.unit(), m.sampleSize(), m.definition()});
        }
        JTable table = new JTable(model);
        widths(table, 300, 90, 60, 60, 520);
        JPanel p = new JPanel(new BorderLayout());
        p.add(scroll(table), BorderLayout.CENTER);
        return p;
    }

    static JTable intersectionTable(RunResult r) {
        DefaultTableModel model = readOnly("Knoten", "Durchfahrten", "Haupt: n", "Haupt: Ø Warten (s)", "Haupt: max (s)",
                "Haupt: Rückstau (m)", "Neben: n", "Neben: Ø Warten (s)", "Neben: max (s)", "Neben: Rückstau (m)", "Grünzeiten",
                "davon leer", "Ruhe (s)");
        for (RunResult.IntersectionStats s : r.details().intersections()) {
            model.addRow(new Object[] {s.intersectionId() + (s.intersectionId().equals(r.run().focusIntersection()) ? " (Vergleich)" : ""),
                    s.passages(), s.main().passages(), value(s.main().meanWaitS(), "s"), value(s.main().maxWaitS(), "s"),
                    value(s.main().maxQueueM(), "m"), s.side().passages(), value(s.side().meanWaitS(), "s"), value(s.side().maxWaitS(), "s"),
                    value(s.side().maxQueueM(), "m"), s.signalized() ? s.greenPhases() : "–", s.signalized() ? s.emptyGreenPhases() : "–",
                    s.signalized() ? s.restSeconds() : "–"});
        }
        return new JTable(model);
    }

    static JTable roadTable(RunResult r) {
        DefaultTableModel model = readOnly("Straße (gerichtet)", "Einfahrten im Fenster", "Hinweis");
        for (RunResult.RoadCount c : r.details().roads()) {
            model.addRow(new Object[] {c.roadId(), c.entries(), r.details().mostUsedRoads().contains(c.roadId())
                    ? "meistbefahren" + (r.details().mostUsedRoads().size() > 1 ? " (Gleichstand)" : "") : ""});
        }
        return new JTable(model);
    }

    static JTable eventTable(RunResult r) {
        DefaultTableModel model = readOnly("Art", "ID", "Zeit", "Beschreibung");
        for (RunResult.Accident a : r.details().accidents()) {
            model.addRow(new Object[] {a.type().equals("ACCIDENT") ? "Unfall" : "Panne", a.eventId(), "Tick " + a.startTick(),
                    "Ursache " + a.cause() + (a.severity() == null ? "" : ", Schwere " + a.severity()) + ", " + a.location()});
        }
        for (ServiceRecords.EmergencyArrival e : r.details().emergencyArrivals()) {
            model.addRow(new Object[] {"Einsatzankunft", e.eventId() + " / V" + e.vehicleId(), "Tick " + e.arrivalTick(),
                    e.role() + ": " + e.responseSeconds() + " s nach Alarmierung" + (e.hindered() ? " (behindert)" : "")});
        }
        for (String open : r.details().openEmergencyRoles()) {
            model.addRow(new Object[] {"offene Einsatzart", "", "Messende", open});
        }
        for (RunResult.Jam j : r.details().jams()) {
            model.addRow(new Object[] {"Stau", j.id(), "Tick " + j.startTick() + "–" + (j.endTick() < 0 ? "aktiv" : j.endTick()),
                    j.roadId() + ", Spitze " + Units.format("%.1f", j.peakLengthM()) + " m"});
        }
        for (RunResult.Reroute u : r.details().reroutes()) {
            model.addRow(new Object[] {u.closure() ? "Umleitung (Sperrung)" : "Umleitung (Stau)", "V" + u.vehicleId(), "Tick " + u.tick(),
                    u.trigger() + (u.switchNodeId() == null ? "" : ", Wechsel an " + u.switchNodeId())});
        }
        for (de.verkehrssimulation.statistics.MeasurementLog.YieldStart y : r.details().yields()) {
            model.addRow(new Object[] {"Platzmachen", "V" + y.vehicleId() + " für V" + y.emergencyVehicleId(), "Tick " + y.tick(), y.cause()});
        }
        for (ServiceRecords.TransitTrip t : r.details().transitTrips()) {
            model.addRow(new Object[] {"Linienfahrt", t.lineId() + " " + t.trip(), "Tick " + t.actualDeparture(),
                    "Abfahrt " + signed(t.departureDelayS()) + " s, Ankunft " + signed(t.endDeviationS()) + " s gegenüber Soll"});
        }
        if (model.getRowCount() == 0) {
            model.addRow(new Object[] {"–", "", "", "keine Unfälle, Einsätze, Staus, Umleitungen oder Linienfahrten im Fenster"});
        }
        return new JTable(model);
    }

    private static JPanel seriesPanel(RunResult r) {
        JPanel p = new JPanel(new BorderLayout());
        ChartPanel chart = new ChartPanel();
        JComboBox<String> choice = new JComboBox<>();
        for (RunResult.Series s : r.series()) {
            choice.addItem(s.label() + " (" + s.unit() + ")");
        }
        int start = ChartPanel.parseTime(r.run().startTimeOfDay());
        Runnable update = () -> {
            RunResult.Series s = r.series().get(Math.max(0, choice.getSelectedIndex()));
            chart.show(s.label(), s.unit(), start, List.of(new ChartPanel.Line(r.run().uniformSignalMode().equals("ADAPTIVE")
                    ? "adaptiv" : r.run().uniformSignalMode().equals("FIXED") ? "fest" : "Lauf", s.firstTick(), s.values())));
        };
        choice.addActionListener(e -> update.run());
        if (!r.series().isEmpty()) {
            update.run();
        }
        JPanel top = new JPanel(new BorderLayout());
        top.add(new JLabel("Zeitreihe je Sekunde (Linie = Blockmittel, Streifen = Blockhöchstwert): "), BorderLayout.WEST);
        top.add(choice, BorderLayout.CENTER);
        p.add(top, BorderLayout.NORTH);
        p.add(chart, BorderLayout.CENTER);
        return p;
    }

    static String header(RunResult r) {
        RunResult.Run run = r.run();
        Map<String, Integer> modes = new TreeMap<>();
        run.signalModes().values().forEach(m -> modes.merge(m.equals("ADAPTIVE") ? "adaptiv" : "fest", 1, Integer::sum));
        return "<html><b>" + esc(run.scenarioName()) + "</b> (" + esc(run.scenarioId()) + ") · Karte " + esc(run.mapId()) + " Rev. "
                + run.mapRevision() + " · Startwert " + run.seed() + " · Start " + run.startTimeOfDay() + " · " + run.subStepsPerSecond()
                + " Subschritte/s · " + esc(run.dayProfile()) + "<br>Parken " + label(de.verkehrssimulation.simulation.ParkingProfile.class,
                run.parkingProfile()) + " · Umleitung ab " + run.rerouteThresholdS() + " s · Flotte " + run.fleetSize() + " · Ampeln "
                + (modes.isEmpty() ? "keine" : modes) + " · Wetter " + label(de.verkehrssimulation.environment.Weather.class, run.weather())
                + " (" + label(de.verkehrssimulation.environment.WeatherMode.class, run.weatherMode()) + ") · Zufallsunfälle "
                + (run.randomAccidents() ? "an (" + label(de.verkehrssimulation.simulation.AccidentDraws.class, run.accidentDraws()) + ")" : "aus")
                + "<br><b>Messfenster</b> [" + r.window().from() + ", " + r.window().to() + ") = Tick "
                + r.window().fromTick() + "–" + r.window().toTick() + " (" + Units.formatDuration(r.window().seconds()) + ") · "
                + esc(r.window().rule()) + (run.description() == null ? "" : "<br>" + esc(run.description()))
                + "<br>Ausgangslage " + (run.startFingerprint() == null ? "–" : run.startFingerprint().substring(0, 16) + "…") + " · "
                + esc(run.program()) + ", erstellt " + esc(run.savedAt()) + "</html>";
    }

    static String value(double v, String unit) {
        if (Double.isNaN(v)) {
            return "keine Daten";
        }
        if (unit.equals("Anzahl") && v == Math.rint(v)) {
            return Long.toString((long) v);
        }
        return Units.format("%.1f", v);
    }

    static String signed(long v) {
        return v > 0 ? "+" + v : Long.toString(v);
    }

    /** Anzeigename eines in der Datei gespeicherten Aufzählungswerts; unbekannte Werte erscheinen unverändert. */
    static <E extends Enum<E>> String label(Class<E> type, String name) {
        for (E e : type.getEnumConstants()) {
            if (e.name().equals(name)) {
                try {
                    return esc((String) type.getMethod("label").invoke(e));
                } catch (ReflectiveOperationException ex) {
                    return esc(name);
                }
            }
        }
        return esc(name);
    }

    private static String samples(RunResult r) {
        RunResult.Samples s = r.samples();
        return "Hauptstichprobe " + s.completed().size() + " Fahrten · aus der Aufwärmphase " + s.warmup() + " · am Ende laufend "
                + s.open().size() + " · abgebrochen " + s.cancelled().size() + (r.note() == null ? "" : " · " + r.note());
    }

    static DefaultTableModel readOnly(String... columns) {
        return new DefaultTableModel(columns, 0) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    static void widths(JTable table, int... widths) {
        for (int i = 0; i < widths.length && i < table.getColumnCount(); i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
    }

    static JScrollPane scroll(Component c) {
        JScrollPane s = new JScrollPane(c);
        s.setPreferredSize(new Dimension(1000, 420));
        return s;
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
