package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.editor.EditSession;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.MapChange;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.ui.controller.SimulationController;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;

/**
 * Bedienfeld des Karteneditors (S13, Abschnitt 8.2 und 8.2.1). Bearbeiten ist nur in Pause möglich; der
 * Entwurf beruht auf der aktuellen Revision und wird über „Übernehmen …“ geprüft: Ein Dialog nennt die Folgen
 * für den laufenden Zustand (entfernte Fahrzeuge, neue Routen, Linien, Einsätze, Ereignisse, Ampeln). Erst
 * die Bestätigung übernimmt die Änderung; „Abbrechen“ lässt Karte, Fahrzeuge und Reservierungen unverändert.
 */
public final class EditorPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final transient SimulationController controller;
    private final SimulationView view;
    private final JCheckBox active = new JCheckBox("Karte bearbeiten (nur in Pause)");
    private final JComboBox<EditSession.Tool> tool = new JComboBox<>(EditSession.Tool.values());
    private final JComboBox<RoadClass> roadClass = new JComboBox<>(new RoadClass[] {RoadClass.MAIN, RoadClass.COLLECTOR,
        RoadClass.RESIDENTIAL, RoadClass.BIKE_PATH});
    private final JSpinner forward = new JSpinner(new SpinnerNumberModel(1, 1, 4, 1));
    private final JSpinner backward = new JSpinner(new SpinnerNumberModel(1, 0, 4, 1));
    private final JCheckBox grid = new JCheckBox("Raster 5 m", true);
    private final JCheckBox both = new JCheckBox("beide Richtungen", true);
    private final JComboBox<IntersectionControl> control = new JComboBox<>(IntersectionControl.values());
    private final JComboBox<PlaceKind> placeKind = new JComboBox<>(PlaceKind.values());
    private final JTextField placeName = new JTextField(10);
    private final JSpinner capacity = new JSpinner(new SpinnerNumberModel(0, 0, 50, 1));
    private final JButton undo = new JButton("Rückgängig");
    private final JButton discard = new JButton("Verwerfen");
    private final JButton commit = new JButton("Übernehmen …");
    private final JTextArea text = new JTextArea(6, 30);
    private transient EditSession session;

    public EditorPanel(SimulationController controller, SimulationView view) {
        this.controller = controller;
        this.view = view;
        setBorder(BorderFactory.createTitledBorder("Karteneditor"));
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        control.setSelectedItem(IntersectionControl.RIGHT_BEFORE_LEFT);
        tool.setSelectedItem(EditSession.Tool.STRAIGHT);
        roadClass.setSelectedItem(RoadClass.RESIDENTIAL);
        roadClass.setRenderer(labels());
        control.setRenderer(labels());
        placeKind.setRenderer(labels());
        add(row(active));
        add(row(new JLabel("Werkzeug:"), tool, grid));
        add(row(new JLabel("Typ:"), roadClass, new JLabel("Spuren hin"), forward, new JLabel("zurück (0 = Einbahn)"), backward));
        add(row(new JLabel("Regelung:"), control, both));
        add(row(new JLabel("Ziel:"), placeKind, placeName, new JLabel("Plätze"), capacity));
        add(row(undo, discard, commit));
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        JScrollPane scroll = new JScrollPane(text);
        scroll.setPreferredSize(new Dimension(380, 110));
        scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        add(scroll);
        active.addActionListener(e -> setActive(active.isSelected()));
        tool.addActionListener(e -> settings());
        roadClass.addActionListener(e -> settings());
        forward.addChangeListener(e -> settings());
        backward.addChangeListener(e -> settings());
        grid.addActionListener(e -> settings());
        both.addActionListener(e -> settings());
        control.addActionListener(e -> settings());
        placeKind.addActionListener(e -> settings());
        capacity.addChangeListener(e -> settings());
        placeName.addActionListener(e -> settings());
        undo.addActionListener(e -> {
            if (session != null) {
                session.undo();
                refreshText();
                view.repaint();
            }
        });
        discard.addActionListener(e -> {
            if (session != null) {
                session.reset(controller.snapshot().network());
                refreshText();
                view.repaint();
            }
        });
        commit.addActionListener(e -> commit());
        enableControls(false);
    }

    /** Editor ein- oder ausschalten; beim Einschalten wird pausiert. */
    public void setActive(boolean on) {
        if (on) {
            controller.pause();
            session = new EditSession(controller.snapshot().network());
            settings();
            view.setEditor(session, f -> refreshText());
        } else {
            if (session != null && session.draft().changed()) {
                int answer = JOptionPane.showConfirmDialog(this, "Der Entwurf enthält " + session.draft().changes().size()
                        + " nicht übernommene Änderung(en). Verwerfen?", "Karteneditor schließen", JOptionPane.OK_CANCEL_OPTION);
                if (answer != JOptionPane.OK_OPTION) {
                    active.setSelected(true);
                    return;
                }
            }
            session = null;
            view.setEditor(null, null);
        }
        active.setSelected(on);
        enableControls(on);
        refreshText();
    }

    public boolean isActive() {
        return session != null;
    }

    /** Ob ein Start den offenen Entwurf übergehen würde (dann bleibt der Lauf pausiert). */
    public boolean hasPendingChanges() {
        return session != null && session.draft().changed();
    }

    public EditSession session() {
        return session;
    }

    private void settings() {
        if (session == null) {
            return;
        }
        session.setTool((EditSession.Tool) tool.getSelectedItem());
        session.setRoadClass((RoadClass) roadClass.getSelectedItem());
        session.setLanes((Integer) forward.getValue(), (Integer) backward.getValue());
        session.setGrid(grid.isSelected());
        session.setBothDirections(both.isSelected());
        session.setControl((IntersectionControl) control.getSelectedItem());
        session.setPlace((PlaceKind) placeKind.getSelectedItem(), placeName.getText(), (Integer) capacity.getValue());
        view.repaint();
    }

    /** Werkzeug und Straßeneinstellungen über die Bedienelemente setzen (Vorführung, Tests). */
    void choose(EditSession.Tool t, RoadClass cls, int lanesForward, int lanesBackward) {
        tool.setSelectedItem(t);
        roadClass.setSelectedItem(cls);
        forward.setValue(lanesForward);
        backward.setValue(lanesBackward);
        settings();
    }

    /** „Übernehmen …“ auslösen (auch für die Vorführung ohne Maus). */
    void requestCommit() {
        commit();
    }

    /** Prüft den Entwurf, zeigt die Folgen und übernimmt erst nach Bestätigung. */
    private void commit() {
        if (session == null || !session.draft().changed()) {
            text.setText("Keine Änderung im Entwurf.");
            return;
        }
        RoadNetwork candidate;
        try {
            candidate = session.draft().build();
        } catch (MapValidationException ex) {
            text.setText("Entwurf ungültig: " + ex.getMessage());
            return;
        }
        MapChange.Impact impact;
        try {
            impact = controller.previewMapChange(candidate);
        } catch (IllegalStateException ex) {
            text.setText(ex.getMessage());
            return;
        }
        JTextArea area = new JTextArea(String.join("\n", impact.describe()), 18, 70);
        area.setEditable(false);
        JScrollPane pane = new JScrollPane(area);
        if (impact.blocked()) {
            JOptionPane.showMessageDialog(this, pane, "Übernahme nicht möglich – Karte bleibt unverändert", JOptionPane.WARNING_MESSAGE);
            text.setText("Übernahme nicht möglich: " + String.join("; ", impact.blocking()));
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this, pane, "Kartenänderung übernehmen? (Abbrechen lässt alles unverändert)",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            text.setText("Abgebrochen – Karte, Fahrzeuge und Reservierungen unverändert; der Entwurf bleibt offen.");
            return;
        }
        MapChange.Impact applied = controller.applyMapChange(candidate);
        if (applied.blocked()) {
            text.setText("Übernahme abgewiesen: " + String.join("; ", applied.blocking()));
            return;
        }
        session.reset(controller.snapshot().network());
        refreshText();
        text.append("\nÜbernommen: Revision " + applied.fromRevision() + " → " + applied.toRevision() + ", "
                + applied.removedVehicleIds().size() + " Fahrzeug(e) entfernt, " + applied.newRoutes().size() + " neue Route(n).");
        view.repaint();
    }

    private void refreshText() {
        if (session == null) {
            text.setText("Editor aus. Einschalten pausiert den Lauf; Änderungen wirken erst nach „Übernehmen …“.");
            return;
        }
        StringBuilder sb = new StringBuilder(session.lastFeedback().error() ? "FEHLER: " : "");
        sb.append(session.lastFeedback().text()).append('\n');
        List<String> changes = session.draft().changes();
        sb.append("Entwurf auf Revision ").append(session.draft().baseRevision()).append(": ")
                .append(changes.isEmpty() ? "keine Änderung" : changes.size() + " Änderung(en)");
        for (String c : changes) {
            sb.append("\n• ").append(c);
        }
        text.setText(sb.toString());
    }

    /** Lädt der Nutzer ein anderes Szenario, endet die Bearbeitung ohne Rückfrage (der Entwurf passt nicht mehr). */
    public void update(SimulationSnapshot snapshot) {
        if (session != null && snapshot != null && !snapshot.network().id().equals(session.draft().preview().id())) {
            session = null;
            view.setEditor(null, null);
            active.setSelected(false);
            enableControls(false);
            refreshText();
        }
    }

    private void enableControls(boolean on) {
        for (Component c : List.of(tool, roadClass, forward, backward, grid, both, control, placeKind, placeName, capacity, undo,
                discard, commit)) {
            c.setEnabled(on);
        }
    }

    private static JPanel row(Component... components) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        for (Component c : components) {
            p.add(c);
        }
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private static javax.swing.ListCellRenderer<Object> labels() {
        return new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                Object shown = value instanceof RoadClass r ? r.label() : value instanceof IntersectionControl c ? c.label()
                        : value instanceof PlaceKind k ? k.label() : value;
                return super.getListCellRendererComponent(list, shown, index, selected, focus);
            }
        };
    }
}
