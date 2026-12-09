package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.ui.controller.LoadMode;
import de.verkehrssimulation.ui.controller.SimulationController;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Hauptfenster: oben Modellzeit, Laufstatus und alle Kernaktionen als sichtbare Bedienelemente,
 * in der Mitte die Karte, rechts die Details der Auswahl und die Kennzahlen, unten die Ereignisse.
 * Ein Swing-Timer mit 33 ms (Ziel 30 Bilder/s) zeichnet regelmäßig neu – auch ohne Ereignis.
 */
public final class MainWindow extends JFrame {

    private static final long serialVersionUID = 1L;
    /** Zeichentakt in ms für das Darstellungsziel von 30 Bildern pro Sekunde. */
    public static final int FRAME_INTERVAL_MS = 33;

    private final transient SimulationController controller;
    private final SimulationView view = new SimulationView();
    private final DetailPanel details = new DetailPanel();
    private final StatisticsPanel statistics = new StatisticsPanel();
    private final EventLogPanel events = new EventLogPanel();
    private final EventListPanel eventList;
    private final SandboxPanel sandbox;
    private final EditorPanel editorPanel;
    private String notice;
    /** Zieltick eines laufenden Vorspulens bis zum Messende, sonst −1. */
    private long fastForwardTarget = -1;
    private JComboBox<String> scenarioBox;
    private JComboBox<String> lightsBox;
    private java.util.List<String> libraryIds;
    /** Zuletzt in der Liste gezeigtes Szenario (Objekt, nicht ID: zwei Vergleichsläufe fest/adaptiv teilen ihre ID). */
    private Scenario shownScenario;
    private final boolean[] syncing = {false};
    private FileMenu fileMenu;
    private final JLabel clockLabel = new JLabel();
    private final JLabel statusLabel = new JLabel();
    private final JButton startPause = new JButton("Start");
    private final JButton step = new JButton("+1 s");
    private final Timer frameTimer;

    static {
        // Dialogschaltflächen auf Deutsch, unabhängig von der Systemsprache
        javax.swing.UIManager.put("OptionPane.okButtonText", "OK");
        javax.swing.UIManager.put("OptionPane.cancelButtonText", "Abbrechen");
        javax.swing.UIManager.put("OptionPane.yesButtonText", "Ja");
        javax.swing.UIManager.put("OptionPane.noButtonText", "Nein");
    }

    public MainWindow(SimulationController controller, String title) {
        super(title);
        this.controller = controller;
        this.sandbox = new SandboxPanel(controller, view::selection);
        this.eventList = new EventListPanel(controller);
        this.editorPanel = new EditorPanel(controller, view);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                MainWindow.this.controller.shutdown();
            }
        });
        setLayout(new BorderLayout());
        add(buildToolbar(), BorderLayout.NORTH);
        setJMenuBar(buildMenu());
        add(view, BorderLayout.CENTER);
        JPanel lower = new JPanel();
        lower.setLayout(new javax.swing.BoxLayout(lower, javax.swing.BoxLayout.Y_AXIS));
        lower.add(statistics);
        lower.add(editorPanel);
        lower.add(sandbox);
        javax.swing.JScrollPane lowerScroll = new javax.swing.JScrollPane(lower);
        // Auswahl und Kennzahlen/Sandbox teilen sich die Höhe; ohne Vorgabe verdrängt die längere Sandbox die Details.
        lowerScroll.setPreferredSize(new Dimension(400, 360));
        details.setPreferredSize(new Dimension(400, 360));
        javax.swing.JSplitPane side = new javax.swing.JSplitPane(javax.swing.JSplitPane.VERTICAL_SPLIT, details, lowerScroll);
        side.setResizeWeight(0.5);
        side.setPreferredSize(new Dimension(400, 600));
        add(side, BorderLayout.EAST);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(events, BorderLayout.CENTER);
        bottom.add(eventList, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);
        view.addSelectionListener(s -> details.update(controller.snapshot(), s));
        installKeyBindings();
        frameTimer = new Timer(FRAME_INTERVAL_MS, e -> refresh());
        frameTimer.start();
        pack();
        setLocationByPlatform(true);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                view.requestFocusInWindow();
            }
        });
    }

    private JToolBar buildToolbar() {
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        clockLabel.setFont(clockLabel.getFont().deriveFont(Font.BOLD, 16f));
        bar.add(clockLabel);
        bar.addSeparator();
        bar.add(statusLabel);
        bar.addSeparator();

        java.util.List<String> ids = ScenarioLibrary.ids();
        libraryIds = ids;
        JComboBox<String> scenarios = new JComboBox<>(ids.stream().map(ScenarioLibrary::name).toArray(String[]::new));
        scenarioBox = scenarios;
        scenarios.setSelectedIndex(Math.max(0, ids.indexOf(controller.scenario().id())));
        shownScenario = controller.scenario();
        scenarios.setToolTipText("Szenario wählen (lädt pausiert neu)");
        scenarios.setMaximumSize(scenarios.getPreferredSize());
        JComboBox<String> lights = new JComboBox<>(new String[] {"Ampeln fest", "Ampeln adaptiv"});
        lightsBox = lights;
        lights.setSelectedIndex(controller.citySignalMode() == de.verkehrssimulation.traffic.SignalMode.ADAPTIVE ? 1 : 0);
        lights.setToolTipText("Stadtweite Ampelvorgabe (wirkt an der nächsten sicheren Phasengrenze); einzelne Kreuzungen "
                + "lassen sich in der Sandbox überschreiben");
        lights.setMaximumSize(lights.getPreferredSize());
        lights.addActionListener(e -> {
            if (!syncing[0]) {
                controller.setCitySignalMode(lights.getSelectedIndex() == 1
                        ? de.verkehrssimulation.traffic.SignalMode.ADAPTIVE : de.verkehrssimulation.traffic.SignalMode.FIXED);
            }
        });
        scenarios.addActionListener(e -> {
            if (syncing[0] || scenarios.getSelectedIndex() < 0 || scenarios.getSelectedIndex() >= ids.size()) {
                return;
            }
            if (editorPanel.isActive()) {
                editorPanel.setActive(false);
            }
            view.select(null);
            Scenario chosen = ScenarioLibrary.byId(ids.get(scenarios.getSelectedIndex()));
            controller.loadScenario(chosen);
            syncing[0] = true;
            lights.setSelectedIndex(chosen.config().signalMode() == de.verkehrssimulation.traffic.SignalMode.ADAPTIVE ? 1 : 0);
            syncing[0] = false;
        });
        bar.add(new JLabel("Szenario "));
        bar.add(scenarios);
        JSpinner threshold = new JSpinner(new SpinnerNumberModel(controller.rerouteThresholdS(), 30, 60, 1));
        threshold.setToolTipText("Mindestersparnis einer Stauumleitung in s (30–60); startet das Szenario pausiert neu");
        ((JSpinner.DefaultEditor) threshold.getEditor()).getTextField().setEditable(false);
        ((JSpinner.DefaultEditor) threshold.getEditor()).getTextField().setFocusable(false);
        threshold.setMaximumSize(threshold.getPreferredSize());
        threshold.addChangeListener(e -> {
            view.select(null);
            controller.setRerouteThresholdAndReload((Integer) threshold.getValue());
        });
        bar.add(new JLabel(" "));
        bar.add(lights);
        bar.add(new JLabel(" Umleitung ab "));
        bar.add(threshold);
        bar.add(new JLabel(" s"));
        bar.addSeparator();

        startPause.setToolTipText("Start/Pause (Leertaste)");
        startPause.addActionListener(e -> toggleRun());
        bar.add(startPause);
        step.setToolTipText("Genau eine Modellsekunde weiter – nur in Pause (Punkt-Taste)");
        step.addActionListener(e -> controller.stepOnce());
        bar.add(step);
        bar.addSeparator();

        JComboBox<String> speeds = new JComboBox<>();
        for (double s : SimulationController.SPEEDS) {
            speeds.addItem(formatSpeed(s));
        }
        speeds.setSelectedItem(formatSpeed(1.0));
        speeds.setMaximumSize(speeds.getPreferredSize());
        speeds.addActionListener(e -> controller.setSpeed(SimulationController.SPEEDS.get(speeds.getSelectedIndex())));
        bar.add(new JLabel("Tempo "));
        bar.add(speeds);
        bar.addSeparator();

        JComboBox<ViewMode> modes = new JComboBox<>(ViewMode.values());
        modes.setMaximumSize(modes.getPreferredSize());
        modes.addActionListener(e -> view.setMode((ViewMode) modes.getSelectedItem()));
        bar.add(modes);

        JComboBox<LoadMode> load = new JComboBox<>(LoadMode.values());
        load.setToolTipText("Verhalten unter Last");
        load.setMaximumSize(load.getPreferredSize());
        load.addActionListener(e -> controller.setLoadMode((LoadMode) load.getSelectedItem()));
        bar.add(load);
        bar.addSeparator();

        JCheckBox showStats = new JCheckBox("Kennzahlen", true);
        showStats.addActionListener(e -> {
            statistics.setVisible(showStats.isSelected());
            revalidate();
        });
        bar.add(showStats);
        JCheckBox showEvents = new JCheckBox("Ereignisse", true);
        showEvents.addActionListener(e -> {
            events.setVisible(showEvents.isSelected());
            eventList.setVisible(showEvents.isSelected());
            revalidate();
        });
        bar.add(showEvents);
        // Bedienelemente der Leiste nehmen keinen Tastaturfokus: Leertaste und Punkt sollen immer
        // Start/Pause bzw. Einzelschritt auslösen und nicht eine Schaltfläche oder Auswahlliste bedienen.
        for (java.awt.Component c : bar.getComponents()) {
            c.setFocusable(false);
        }
        return bar;
    }

    /** Menüleiste: Speichern und Laden (S14), Laufeinstellungen, Kartenerzeugung und Karteneditor (S13). */
    private javax.swing.JMenuBar buildMenu() {
        javax.swing.JMenuBar menu = new javax.swing.JMenuBar();
        fileMenu = new FileMenu(this, controller, new FileMenu.Host() {
            @Override
            public void loadScenario(Scenario scenario, String text) {
                load(scenario);
                notice = text;
            }

            @Override
            public void beforeReplace() {
                if (editorPanel.isActive()) {
                    editorPanel.setActive(false);
                }
                view.select(null);
            }

            @Override
            public void notice(String text) {
                notice = text;
            }

            @Override
            public void fastForwardStarted(long targetTick) {
                fastForwardTarget = targetTick;
            }
        });
        menu.add(fileMenu.build());
        javax.swing.JMenu analysis = fileMenu.buildAnalysis();
        javax.swing.JMenu run = new javax.swing.JMenu("Lauf");
        javax.swing.JMenuItem settings = new javax.swing.JMenuItem("Laufeinstellungen …");
        settings.addActionListener(e -> {
            Scenario s = RunSettingsDialog.show(this, controller.scenario());
            if (s != null) {
                load(s);
            }
        });
        javax.swing.JMenuItem generate = new javax.swing.JMenuItem("Karte erzeugen …");
        generate.addActionListener(e -> {
            Scenario s = RunSettingsDialog.generate(this);
            if (s != null) {
                load(s);
            }
        });
        run.add(settings);
        run.add(generate);
        javax.swing.JMenu map = new javax.swing.JMenu("Karte");
        javax.swing.JMenuItem edit = new javax.swing.JMenuItem("Bearbeiten ein/aus (pausiert)");
        edit.addActionListener(e -> editorPanel.setActive(!editorPanel.isActive()));
        map.add(edit);
        menu.add(run);
        menu.add(map);
        menu.add(analysis);
        return menu;
    }

    private void load(Scenario s) {
        if (editorPanel.isActive()) {
            editorPanel.setActive(false);
        }
        view.select(null);
        controller.loadScenario(s);
        notice = "geladen: " + s.name();
    }

    /** Start/Pause; ein offener Kartenentwurf verhindert den Start (Bearbeiten nur in Pause). */
    void toggleRun() {
        if (!controller.isRunning() && editorPanel.hasPendingChanges()) {
            notice = "Offener Kartenentwurf – erst übernehmen oder verwerfen";
            return;
        }
        if (!controller.isRunning() && editorPanel.isActive()) {
            editorPanel.setActive(false);
        }
        notice = null;
        controller.toggleRunning();
    }

    /**
     * Hält Szenarioauswahl und Ampelvorgabe der Werkzeugleiste beim tatsächlich geladenen Lauf: Ein Szenario außerhalb der
     * Bibliothek (Vergleichslauf, Zustands- oder Kartendatei, erzeugte Karte) erscheint als zusätzlicher Eintrag
     * „… (geladen)“, statt dass die Liste das vorherige Szenario weiter anzeigt.
     */
    private void syncToolbar() {
        Scenario sc = controller.scenario();
        syncing[0] = true;
        try {
            if (sc != null && sc != shownScenario) {
                shownScenario = sc;
                if (scenarioBox.getItemCount() > libraryIds.size()) {
                    scenarioBox.removeItemAt(libraryIds.size());
                }
                int index = libraryIds.indexOf(sc.id());
                if (index >= 0) {
                    scenarioBox.setSelectedIndex(index);
                } else {
                    scenarioBox.addItem(sc.name() + " (geladen)");
                    scenarioBox.setSelectedIndex(libraryIds.size());
                }
            }
            int mode = controller.citySignalMode() == de.verkehrssimulation.traffic.SignalMode.ADAPTIVE ? 1 : 0;
            if (lightsBox.getSelectedIndex() != mode) {
                lightsBox.setSelectedIndex(mode);
            }
        } finally {
            syncing[0] = false;
        }
    }

    EditorPanel editorPanel() {
        return editorPanel;
    }

    FileMenu fileMenu() {
        return fileMenu;
    }

    private static String formatSpeed(double s) {
        return (s == Math.rint(s) ? String.valueOf((int) s) : String.valueOf(s).replace('.', ',')) + "×";
    }

    private void installKeyBindings() {
        JComponent root = getRootPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "toggle");
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_PERIOD, 0), "step");
        root.getActionMap().put("toggle", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                if (!textHasFocus()) {
                    toggleRun();
                }
            }
        });
        root.getActionMap().put("step", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                if (!textHasFocus()) {
                    controller.stepOnce();
                }
            }
        });
    }

    private static boolean textHasFocus() {
        return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent;
    }

    private void refresh() {
        SimulationSnapshot snapshot = controller.snapshot();
        view.update(snapshot, controller.isRunning() || controller.interpolationFraction() < 1.0
                ? controller.interpolationFraction() : 1.0);
        if (snapshot == null) {
            return;
        }
        clockLabel.setText(snapshot.timeOfDayText() + " · Tag " + snapshot.day());
        syncToolbar();
        if (fastForwardTarget >= 0 && !controller.isFastForwarding()) {
            notice = snapshot.tick() >= fastForwardTarget ? "Messende erreicht (Tick " + fastForwardTarget
                    + ") – Auswertung › Ergebnis anzeigen" : "Vorspulen bei Tick " + snapshot.tick() + " abgebrochen";
            fastForwardTarget = -1;
        }
        String state = controller.isRunning() ? "läuft" : controller.isFastForwarding() ? "rechnet vor" : "pausiert";
        StringBuilder status = new StringBuilder(state + " · Tick " + snapshot.tick() + " · " + snapshot.subStepsPerSecond()
                + " Subschritte/s · " + controller.loadMode().label());
        if (controller.droppedTicks() > 0) {
            status.append(" · ").append(controller.droppedTicks()).append(" Ticks verworfen");
        }
        if (controller.lastError() != null) {
            status.append(" · ").append(controller.lastError());
        }
        if (notice != null) {
            status.append(" · ").append(notice);
        }
        if (snapshot.network().revision() > 1) {
            status.append(" · Karte Rev. ").append(snapshot.network().revision());
        }
        statusLabel.setText(status.toString());
        startPause.setText(controller.isRunning() ? "Pause" : "Start");
        step.setEnabled(!controller.isRunning());
        details.update(snapshot, view.selection());
        statistics.update(snapshot);
        events.update(snapshot);
        eventList.update(snapshot);
        sandbox.update(snapshot);
        editorPanel.update(snapshot);
    }

    public SimulationView view() {
        return view;
    }
}
