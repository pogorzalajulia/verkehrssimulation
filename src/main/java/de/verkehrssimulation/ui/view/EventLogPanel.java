package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.simulation.LogEntry;
import de.verkehrssimulation.simulation.SimulationSnapshot;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.util.List;

/** Ereignisprotokoll: Abfahrten, Ankünfte, Routenentscheidungen, Befehle und Warnungen. */
public final class EventLogPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final JTextArea area = new JTextArea();
    private long lastSequence = -1;

    public EventLogPanel() {
        super(new BorderLayout());
        setBorder(BorderFactory.createTitledBorder("Ereignisse"));
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(400, 130));
        add(scroll, BorderLayout.CENTER);
    }

    public void update(SimulationSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        List<LogEntry> entries = snapshot.recentLog();
        long newest = entries.isEmpty() ? -1 : entries.get(entries.size() - 1).sequence();
        if (newest == lastSequence) {
            return;
        }
        lastSequence = newest;
        StringBuilder sb = new StringBuilder();
        for (LogEntry e : entries) {
            sb.append(e.format()).append('\n');
        }
        area.setText(sb.toString());
        area.setCaretPosition(area.getDocument().getLength());
    }
}
