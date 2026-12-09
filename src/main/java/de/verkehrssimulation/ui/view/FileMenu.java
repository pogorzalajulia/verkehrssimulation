package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.storage.FileKind;
import de.verkehrssimulation.storage.ProjectFiles;
import de.verkehrssimulation.storage.SafeFileWriter;
import de.verkehrssimulation.storage.StateCodec;
import de.verkehrssimulation.storage.StorageException;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.ui.controller.SimulationController;

import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Menüs „Datei“ (S14) und „Auswertung“ (S15): Karte, Simulationsstand und Ergebnis speichern und öffnen; Vergleichsläufe
 * vorbereiten, bis zum Messende rechnen, zwei Ergebnisse manuell vergleichen oder den automatischen Vergleich starten. Lesen und Prüfen laufen im
 * Hintergrund; erst ein vollständig geprüfter Stand ersetzt den aktiven Lauf. Bei einem Fehler nennt der Dialog Datei,
 * Pfad bzw. Position und Befund; ist die Hauptdatei defekt und eine geprüfte Sicherung vorhanden, wird sie mit
 * Beschreibung des Standes zum Öffnen angeboten. Eine misslungene Speicherung erscheint nie als Erfolg.
 */
final class FileMenu {

    /** Rückmeldungen an das Hauptfenster. */
    interface Host {
        /** Lädt ein Szenario (schließt vorher den Editor). */
        void loadScenario(de.verkehrssimulation.simulation.Scenario scenario, String notice);

        /** Vor dem Ersetzen des Laufs: Editor schließen, Auswahl aufheben. */
        void beforeReplace();

        void notice(String text);

        /** Vorspulen bis zum Messende hat begonnen; das Fenster meldet Ende oder Abbruch. */
        default void fastForwardStarted(long targetTick) {
        }
    }

    private final Component parent;
    private final SimulationController controller;
    private final Host host;
    private final ProjectFiles files = new ProjectFiles();
    private File directory;

    FileMenu(Component parent, SimulationController controller, Host host) {
        this.parent = parent;
        this.controller = controller;
        this.host = host;
    }

    JMenu build() {
        JMenu menu = new JMenu("Datei");
        menu.add(item("Stand speichern …", this::saveState));
        menu.add(item("Stand öffnen …", this::openState));
        menu.addSeparator();
        menu.add(item("Karte speichern …", this::saveMap));
        menu.add(item("Karte öffnen …", this::openMap));
        menu.addSeparator();
        menu.add(item("Ergebnis anzeigen", this::showCurrentResult));
        menu.add(item("Ergebnis speichern …", this::saveResult));
        menu.add(item("Ergebnis öffnen …", this::openResult));
        return menu;
    }

    /** Menü „Auswertung“ (S15). */
    JMenu buildAnalysis() {
        JMenu menu = new JMenu("Auswertung");
        menu.add(item("Vergleichslauf vorbereiten …", this::prepareComparisonRun));
        menu.add(item("Bis Messende rechnen", this::runToWindowEnd));
        menu.addSeparator();
        menu.add(item("Ergebnisse vergleichen (fest/adaptiv) …", this::compareResultFiles));
        menu.add(item("Automatischer Vergleich …", this::automaticComparison));
        menu.addSeparator();
        menu.add(item("Ergebnis anzeigen", this::showCurrentResult));
        return menu;
    }

    // ===== Auswertung ===================================================================

    /** Lädt den vorbereiteten Start eines Vergleichspaares mit der gewählten Ampelsteuerung (manueller Lauf). */
    void prepareComparisonRun() {
        JComboBox<de.verkehrssimulation.experiment.Experiment> experiment = experimentChoice();
        javax.swing.JTextField seed = new javax.swing.JTextField(Long.toString(de.verkehrssimulation.experiment.ExperimentPlan.REFERENCE_SEED), 6);
        JComboBox<String> mode = new JComboBox<>(new String[] {"fest", "adaptiv"});
        JPanel p = new JPanel(new java.awt.GridLayout(0, 2, 6, 4));
        p.add(new JLabel("Versuch"));
        p.add(experiment);
        p.add(new JLabel("Startwert"));
        p.add(seed);
        p.add(new JLabel("Ampeln (alle Anlagen)"));
        p.add(mode);
        p.add(new JLabel("Messfenster"));
        p.add(new JLabel("06:10–07:10 (Aufwärmzeit 600 s)"));
        if (JOptionPane.showConfirmDialog(parent, p, "Vergleichslauf vorbereiten", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        long s;
        try {
            s = Long.parseLong(seed.getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(parent, "Startwert: „" + seed.getText() + "“ ist keine ganze Zahl.", "Eingabe prüfen",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        de.verkehrssimulation.experiment.Experiment e = (de.verkehrssimulation.experiment.Experiment) experiment.getSelectedItem();
        de.verkehrssimulation.traffic.SignalMode m = mode.getSelectedIndex() == 0 ? de.verkehrssimulation.traffic.SignalMode.FIXED
                : de.verkehrssimulation.traffic.SignalMode.ADAPTIVE;
        host.loadScenario(de.verkehrssimulation.experiment.ComparisonScenarios.build(e, s, m), "Vergleichslauf bereit: " + e.label()
                + ", Startwert " + s + ", Ampeln " + mode.getSelectedItem() + " – Start oder „Bis Messende rechnen“");
    }

    void runToWindowEnd() {
        de.verkehrssimulation.simulation.Scenario sc = controller.scenario();
        long target = sc.window() != null ? sc.window().toTick() : de.verkehrssimulation.experiment.ExperimentPlan.END_TICK;
        if (controller.snapshot().tick() >= target) {
            host.notice("Messende Tick " + target + " bereits erreicht");
            return;
        }
        host.beforeReplace();
        controller.fastForwardTo(target);
        host.notice("rechnet bis Tick " + target + " (Genauigkeitsmodus) – Pause bricht ab");
        host.fastForwardStarted(target);
    }

    /** Manueller Vergleich: zwei gespeicherte Einzelergebnisse mit derselben Ausgangslage. */
    void compareResultFiles() {
        Path fixed = choose(false, "Ergebnis des festen Laufs wählen", null);
        if (fixed == null) {
            return;
        }
        Path adaptive = choose(false, "Ergebnis des adaptiven Laufs wählen", null);
        if (adaptive == null) {
            return;
        }
        background("Ergebnisse werden gelesen und gepaart …", () -> {
            RunResult f = files.loadResult(fixed);
            RunResult a = files.loadResult(adaptive);
            de.verkehrssimulation.statistics.Comparison.Pair pair = de.verkehrssimulation.statistics.Comparison.pair(f, a);
            String key = f.run().scenarioId().startsWith("vergleich-") ? f.run().scenarioId() : "manuell";
            return de.verkehrssimulation.statistics.Comparison.of(key, f.run().scenarioName().replace(" · Ampeln fest", ""),
                    de.verkehrssimulation.experiment.ExperimentPlan.QUESTION, List.of(pair),
                    "Manueller Vergleich aus " + fixed.getFileName() + " und " + adaptive.getFileName() + "; Differenz = adaptiv − fest.");
        }, c -> ComparisonDialog.show(parent, c, "Manueller Vergleich", this::saveComparison), ex -> error("Ergebnisse vergleichen", ex, null, null));
    }

    /** Automatischer Vergleich ohne Darstellung für einen oder fünf Startwerte. */
    void automaticComparison() {
        JComboBox<de.verkehrssimulation.experiment.Experiment> experiment = experimentChoice();
        JComboBox<String> seeds = new JComboBox<>(new String[] {"Startwert 42 (Referenzpaar)", "Startwerte 42–46 (Gegenprobe)"});
        JPanel p = new JPanel(new java.awt.GridLayout(0, 2, 6, 4));
        p.add(new JLabel("Versuch"));
        p.add(experiment);
        p.add(new JLabel("Startwerte"));
        p.add(seeds);
        if (JOptionPane.showConfirmDialog(parent, p, "Automatischer Vergleich fest gegen adaptiv", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        de.verkehrssimulation.experiment.Experiment e = (de.verkehrssimulation.experiment.Experiment) experiment.getSelectedItem();
        List<Long> list = seeds.getSelectedIndex() == 0 ? List.of(de.verkehrssimulation.experiment.ExperimentPlan.REFERENCE_SEED)
                : de.verkehrssimulation.experiment.ExperimentPlan.REPETITION_SEEDS;
        background("Vergleich „" + e.label() + "“ läuft (" + list.size() * 2 + " Läufe bis 07:10) …",
                () -> de.verkehrssimulation.experiment.ComparisonRunner.compare(e, list, de.verkehrssimulation.storage.ProgramInfo.text(),
                        de.verkehrssimulation.storage.ProgramInfo.now(), null),
                c -> ComparisonDialog.show(parent, c, "Automatischer Vergleich: " + e.label(), this::saveComparison),
                ex -> error("Automatischer Vergleich", ex, null, null));
    }

    void saveComparison(de.verkehrssimulation.statistics.Comparison c) {
        Path target = choose(true, "Vergleich speichern", "vergleich-" + c.experiment() + ".json");
        if (target != null) {
            background("Vergleich wird gespeichert …", () -> files.saveComparison(target, c),
                    outcome -> success("Vergleich gespeichert", outcome, "Vergleich „" + c.experimentLabel() + "“ mit " + c.pairs().size()
                            + " Paar(en) gespeichert und geprüft."),
                    ex -> error("Vergleich speichern", ex, null, null));
        }
    }

    private static JComboBox<de.verkehrssimulation.experiment.Experiment> experimentChoice() {
        JComboBox<de.verkehrssimulation.experiment.Experiment> box = new JComboBox<>(de.verkehrssimulation.experiment.Experiment.values());
        box.setSelectedItem(de.verkehrssimulation.experiment.Experiment.MAIN_AND_SIDE);
        box.setRenderer(new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof de.verkehrssimulation.experiment.Experiment x
                        ? x.label() : value, index, selected, focus);
            }
        });
        return box;
    }

    private static JMenuItem item(String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        return item;
    }

    // ===== Stand ========================================================================

    void saveState() {
        Path target = choose(true, "Simulationsstand speichern", "stand.json");
        if (target != null) {
            saveStateTo(target);
        }
    }

    /** Speichert den Stand der nächsten Tickgrenze nach {@code target} (ohne Dateiauswahl, auch für die Vorführung). */
    void saveStateTo(Path target) {
        JsonValue.Obj doc;
        try {
            doc = controller.captureState();
        } catch (Exception ex) {
            error("Stand speichern", ex, null, null);
            return;
        }
        long tick = ((JsonValue.Num) ((JsonValue.Obj) doc.get("summary")).get("tick")).asLongOrNull();
        background("Stand wird gespeichert und durch Nachrechnen bis Tick " + tick + " geprüft …",
                () -> files.saveState(target, doc, true),
                outcome -> success("Stand gespeichert", outcome, "Stand bei Tick " + tick
                        + " gespeichert; die Datei wurde gelesen, nachgerechnet und stimmt mit dem Lauf überein."),
                ex -> error("Stand speichern", ex, null, null));
    }

    void openState() {
        Path file = choose(false, "Simulationsstand öffnen", null);
        if (file != null) {
            loadState(file);
        }
    }

    /** Öffnet einen Stand (ohne Dateiauswahl). */
    void loadState(Path file) {
        StateCodec.Document[] doc = new StateCodec.Document[1];
        background("Stand wird gelesen, nachgerechnet und geprüft …", () -> {
            doc[0] = files.readState(file);
            return files.loadState(file, null);
        }, (Simulation sim) -> {
            host.beforeReplace();
            controller.adopt(sim);
            host.notice("Stand geladen: " + doc[0].summary().scenarioName() + ", Tick " + doc[0].summary().tick() + " (pausiert)");
        }, ex -> error("Stand öffnen", ex, file, FileKind.STATE));
    }

    // ===== Karte ========================================================================

    void saveMap() {
        RoadNetwork network = controller.snapshot().network();
        Path target = choose(true, "Karte speichern", network.id() + ".json");
        if (target != null) {
            background("Karte wird gespeichert und geprüft …", () -> files.saveMap(target, network),
                    outcome -> success("Karte gespeichert", outcome, "Karte „" + network.name() + "“ (Revision " + network.revision()
                            + ") gespeichert und geprüft."),
                    ex -> error("Karte speichern", ex, null, null));
        }
    }

    void openMap() {
        Path file = choose(false, "Karte öffnen", null);
        if (file != null) {
            loadMap(file);
        }
    }

    void loadMap(Path file) {
        background("Karte wird gelesen und geprüft …", () -> ScenarioLibrary.forLoadedMap(files.loadMap(file)), loaded -> {
            host.loadScenario(loaded.scenario(), "Karte geladen: " + loaded.scenario().network().name());
            if (loaded.note() != null) {
                JOptionPane.showMessageDialog(parent, loaded.note(), "Karte geladen – Hinweis", JOptionPane.INFORMATION_MESSAGE);
            }
        }, ex -> error("Karte öffnen", ex, file, FileKind.MAP));
    }

    // ===== Ergebnis =====================================================================

    void showCurrentResult() {
        try {
            if (controller.snapshot().tick() == 0) {
                JOptionPane.showMessageDialog(parent, "Noch keine vollendete Sekunde – bitte zuerst simulieren.", "Ergebnis",
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            ResultDialog.show(parent, controller.captureScenarioResult(), "Ergebnis des laufenden Laufs (nicht gespeichert)");
        } catch (Exception ex) {
            error("Ergebnis", ex, null, null);
        }
    }

    void saveResult() {
        if (controller.snapshot().tick() == 0) {
            JOptionPane.showMessageDialog(parent, "Noch keine vollendete Sekunde – es gibt nichts auszuwerten.", "Ergebnis speichern",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Path target = choose(true, "Ergebnis speichern", "ergebnis.json");
        if (target == null) {
            return;
        }
        RunResult result;
        try {
            result = controller.captureScenarioResult();
        } catch (Exception ex) {
            error("Ergebnis speichern", ex, null, null);
            return;
        }
        background("Ergebnis wird gespeichert …", () -> files.saveResult(target, result),
                outcome -> success("Ergebnis gespeichert", outcome, "Ergebnis für " + result.window().from() + "–" + result.window().to()
                        + " gespeichert und geprüft."),
                ex -> error("Ergebnis speichern", ex, null, null));
    }

    void openResult() {
        Path file = choose(false, "Ergebnis öffnen", null);
        if (file != null) {
            loadResult(file);
        }
    }

    void loadResult(Path file) {
        background("Ergebnis wird gelesen …", () -> files.loadResultDocument(file), d -> {
            if (d.comparison() != null) {
                ComparisonDialog.show(parent, d.comparison(), "Gespeicherter Vergleich: " + file.getFileName(), null);
            } else {
                ResultDialog.show(parent, d.single(), "Gespeichertes Ergebnis: " + file.getFileName());
            }
        }, ex -> error("Ergebnis öffnen", ex, file, FileKind.RESULT));
    }

    // ===== Hilfen =======================================================================

    private Path choose(boolean save, String title, String suggestion) {
        JFileChooser chooser = new JFileChooser(directory);
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter("JSON-Dateien (*.json)", "json"));
        if (suggestion != null) {
            chooser.setSelectedFile(new File(directory, suggestion));
        }
        int answer = save ? chooser.showSaveDialog(parent) : chooser.showOpenDialog(parent);
        if (answer != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        File f = chooser.getSelectedFile();
        directory = f.getParentFile();
        if (save && !f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
            f = new File(f.getParentFile(), f.getName() + ".json");
        }
        if (save && f.exists() && JOptionPane.showConfirmDialog(parent, f.getName() + " ersetzen? Die bisherige Fassung wird als "
                + SafeFileWriter.backupOf(f.toPath()).getFileName() + " gesichert, wenn sie gültig ist.", title,
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return null;
        }
        return f.toPath();
    }

    interface Job<T> {
        T run() throws Exception;
    }

    /** Arbeit im Hintergrund mit Wartedialog; Ergebnis bzw. Fehler auf dem Event Dispatch Thread. */
    private <T> void background(String waitText, Job<T> job, Consumer<T> done, Consumer<Exception> failed) {
        JDialog wait = new JDialog(SwingUtilities.getWindowAncestor(parent), "Bitte warten", java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(javax.swing.BorderFactory.createEmptyBorder(12, 16, 12, 16));
        p.add(new JLabel(waitText), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        p.add(bar, BorderLayout.CENTER);
        wait.setContentPane(p);
        wait.pack();
        wait.setLocationRelativeTo(parent);
        wait.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return job.run();
            }

            @Override
            protected void done() {
                wait.dispose();
                try {
                    done.accept(get());
                } catch (java.util.concurrent.ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    failed.accept(cause instanceof Exception e ? e : new IllegalStateException(cause));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
        wait.setVisible(true);
    }

    private void success(String title, SafeFileWriter.Outcome outcome, String text) {
        StringBuilder sb = new StringBuilder(text).append("\n\nDatei: ").append(outcome.target()).append(" (")
                .append(outcome.bytes() / 1024).append(" KiB)");
        if (outcome.backup() != null) {
            sb.append("\nVorherige gültige Fassung gesichert als ").append(outcome.backup().getFileName());
        }
        for (String note : outcome.notes()) {
            sb.append("\nHinweis: ").append(note);
        }
        host.notice(title + ": " + outcome.target().getFileName());
        JOptionPane.showMessageDialog(parent, sb.toString(), title, JOptionPane.INFORMATION_MESSAGE);
    }

    /** Fehlermeldung mit Datei, Pfad und Befund; bei defekter Hauptdatei Angebot der geprüften Sicherung. */
    private void error(String title, Exception ex, Path file, FileKind kind) {
        String text = ex instanceof StorageException se ? se.getMessage() : ex.getMessage() == null ? ex.toString() : ex.getMessage();
        host.notice(title + " fehlgeschlagen");
        String backup = file == null || kind == null ? null : files.describeBackup(file, kind);
        if (backup == null) {
            JOptionPane.showMessageDialog(parent, wrap(text) + "\n\nDer aktive Lauf ist unverändert.", title + " fehlgeschlagen",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        int answer = JOptionPane.showConfirmDialog(parent, wrap(text) + "\n\nEs gibt eine geprüfte Sicherung:\n" + wrap(backup)
                + "\n\nSicherung öffnen?", title + " fehlgeschlagen", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) {
            Path b = SafeFileWriter.backupOf(file);
            switch (kind) {
                case STATE -> loadState(b);
                case MAP -> loadMap(b);
                case RESULT -> loadResult(b);
            }
        }
    }

    private static String wrap(String text) {
        StringBuilder sb = new StringBuilder();
        int col = 0;
        for (String word : text.split(" ")) {
            if (col + word.length() > 100 && col > 0) {
                sb.append('\n');
                col = 0;
            }
            sb.append(word).append(' ');
            col += word.length() + 1;
        }
        return sb.toString().trim();
    }

    /** Für Tests: verfügbare Menüeinträge. */
    static List<String> labels(JMenu menu) {
        List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < menu.getItemCount(); i++) {
            if (menu.getItem(i) != null) {
                out.add(menu.getItem(i).getText());
            }
        }
        return out;
    }
}
