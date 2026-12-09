package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.simulation.SandboxCommands;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.ui.controller.SimulationController;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Liste der aktiven und zuletzt beendeten Ereignisse mit Ursache, Wirkung, Ende-Bedingung und Stand
 * (Abschnitt 6.5 „Die Ansicht zeigt Ereignis und Auswirkungen“). Eine gewählte Sperrung lässt sich
 * mit einem protokollierten Befehl genau für diesen Grund freigeben.
 */
public final class EventListPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final transient SimulationController controller;
    private final DefaultListModel<String> model = new DefaultListModel<>();
    private final JList<String> list = new JList<>(model);
    private final JButton release = new JButton("Sperrgrund freigeben");
    private final JLabel hint = new JLabel(" ");
    private final List<String> ids = new ArrayList<>();
    private List<String> lastLines = List.of();
    private transient SimulationSnapshot last;

    public EventListPanel(SimulationController controller) {
        super(new BorderLayout());
        this.controller = controller;
        setBorder(BorderFactory.createTitledBorder("Ereignisse und Wirkungen"));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFocusable(false);
        list.setVisibleRowCount(6);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(520, 130));
        add(scroll, BorderLayout.CENTER);
        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        release.setFocusable(false);
        release.setEnabled(false);
        south.add(release);
        south.add(hint);
        add(south, BorderLayout.SOUTH);
        list.addListSelectionListener(e -> updateButton());
        release.addActionListener(e -> {
            String id = selectedId();
            if (id != null) {
                controller.submit(new SandboxCommands.ReleaseClosure(id));
                hint.setText("Freigabe " + id + " beauftragt");
            }
        });
    }

    private String selectedId() {
        int i = list.getSelectedIndex();
        return i >= 0 && i < ids.size() ? ids.get(i) : null;
    }

    private void updateButton() {
        String id = selectedId();
        SimulationSnapshot.EventView e = id == null || last == null ? null : last.event(id);
        release.setEnabled(e != null && e.active() && e.type() == EventType.CLOSURE);
    }

    /** Zeilen der Liste: aktive zuerst, dann beendete; öffentlich für Tests. */
    public static List<String> lines(SimulationSnapshot snapshot, List<String> idsOut) {
        List<String> lines = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            for (SimulationSnapshot.EventView e : snapshot.events()) {
                if (e.active() != (pass == 0)) {
                    continue;
                }
                StringBuilder sb = new StringBuilder(e.active() ? "● " : "○ ").append(e.title()).append(" · ")
                        .append(e.location()).append(" · ab ").append(snapshot.timeOfDayAt(e.startTick()));
                if (e.active()) {
                    sb.append(" · Ende: ").append(e.endCondition());
                    if (e.plannedEndTick() >= 0) {
                        sb.append(' ').append(snapshot.timeOfDayAt(e.plannedEndTick()));
                    }
                } else {
                    sb.append(" bis ").append(snapshot.timeOfDayAt(e.endTick()));
                }
                sb.append(" · ").append(e.effects());
                if (!e.status().isEmpty()) {
                    sb.append(" · ").append(e.status());
                }
                if (e.active() && !e.missionLines().isEmpty()) {
                    // Stand je Einsatzart (ohne Chronik), z. B. „Rettungswagen: offen – kein freier Rettungswagen“.
                    for (String line : e.missionLines()) {
                        if (!line.startsWith("t = ")) {
                            sb.append(" · ").append(line);
                        }
                    }
                }
                lines.add(sb.toString());
                if (idsOut != null) {
                    idsOut.add(e.id());
                }
            }
        }
        if (lines.isEmpty()) {
            lines.add("keine Ereignisse");
            if (idsOut != null) {
                idsOut.add(null);
            }
        }
        return lines;
    }

    public void update(SimulationSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        last = snapshot;
        List<String> newIds = new ArrayList<>();
        List<String> lines = lines(snapshot, newIds);
        if (!lines.equals(lastLines)) {
            String selected = selectedId();
            lastLines = lines;
            ids.clear();
            ids.addAll(newIds);
            model.clear();
            lines.forEach(model::addElement);
            int index = selected == null ? -1 : ids.indexOf(selected);
            if (index >= 0) {
                list.setSelectedIndex(index);
            }
        }
        updateButton();
    }
}
