package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.RoadNetwork;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongConsumer;

/**
 * Eingabejournal eines Laufs und seine deterministische Wiederholung (S14, Abschnitt 8.4).
 *
 * <p>Der Simulationskern ist bei gleichem Szenario, gleichem Startwert und gleichen Eingaben vollständig
 * deterministisch: Zufall entsteht nur aus den fünf benannten Strömen, Gleichstände werden über IDs bzw.
 * Sequenznummern aufgelöst. Ein Lauf ist deshalb durch drei Angaben eindeutig bestimmt:</p>
 * <ol>
 *   <li>das Ausgangsszenario samt wirksamer Konfiguration ({@link Simulation#origin()}),</li>
 *   <li>die angewendeten Eingaben in ihrer Reihenfolge – Befehle mit Tick und Sequenznummer sowie
 *       Kartenänderungen mit der vollständigen neuen Karte und dem Tick ihrer Schrittgrenze –,</li>
 *   <li>die zum Speicherzeitpunkt noch ausstehenden Befehle und die nächste Befehlsnummer.</li>
 * </ol>
 * <p>{@link #replay} erzeugt daraus einen frischen Lauf und rechnet ihn bis zum gespeicherten Tick nach. Der
 * dabei entstehende Zustand ist bitgenau derselbe wie im ununterbrochenen Lauf – auch alle inneren Zwischenstände
 * (Signalgeber, Anforderungen, Stauzeiten, Einsatzfortschritt, Zufallsstände), die keine Datei vollständig
 * beschreiben müsste. Die Zustandsdatei enthält zusätzlich das Abbild des Standes; der Lader vergleicht es nach
 * dem Nachrechnen Feld für Feld (siehe {@code storage.StateCodec}).</p>
 */
public final class Journal {

    private Journal() {
    }

    /** Eintrag des Journals; {@link #tick()} ist der Tick, in dem bzw. vor dem die Eingabe wirksam wurde. */
    public sealed interface Entry permits CommandApplied, MapChangeRequested {
        long tick();
    }

    /**
     * Ein Befehl wurde zu Beginn des Ticks {@code tick} angewendet (auch wenn er dabei abgewiesen wurde).
     *
     * @param sequence ursprüngliche Befehlsnummer (Reihenfolge bei gleichem Tick)
     */
    public record CommandApplied(long tick, long sequence, SimulationCommand command) implements Entry {
    }

    /**
     * An der Schrittgrenze vor Tick {@code tick} wurde eine Kartenänderung verlangt.
     *
     * @param accepted ob sie übernommen wurde (eine abgewiesene Änderung hinterlässt einen Protokolleintrag)
     */
    public record MapChangeRequested(long tick, RoadNetwork network, boolean accepted) implements Entry {
    }

    /**
     * Ausstehender Befehl zum Speicherzeitpunkt.
     *
     * @param targetTick Zieltick oder −1 für „zu Beginn des nächsten Ticks“
     */
    public record PendingCommand(long targetTick, long sequence, SimulationCommand command) {
    }

    /** Abweichung beim Nachrechnen (z. B. Kartenänderung wird jetzt anders entschieden als beim Speichern). */
    public static final class ReplayException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public ReplayException(String message) {
            super(message);
        }
    }

    /**
     * Rechnet einen Lauf aus Szenario und Journal bis {@code untilTick} nach und stellt die ausstehenden Befehle
     * wieder her. Der neue Lauf ist danach bereit zur Fortsetzung.
     *
     * @param progress erhält nach jedem nachgerechneten Tick den erreichten Tick (Fortschrittsanzeige) oder {@code null}
     */
    public static Simulation replay(Scenario origin, List<Entry> entries, long untilTick, List<PendingCommand> pending,
                                    long nextSequence, LongConsumer progress) {
        if (untilTick < 0) {
            throw new ReplayException("Tick " + untilTick + " ist negativ.");
        }
        Map<Long, List<CommandApplied>> commands = new TreeMap<>();
        Map<Long, List<MapChangeRequested>> mapChanges = new TreeMap<>();
        long lastTick = -1;
        long lastCommandTick = -1;
        long lastSequence = -1;
        for (Entry e : entries) {
            if (e.tick() < lastTick) {
                throw new ReplayException("Journal nicht nach Ticks geordnet (" + e.tick() + " nach " + lastTick + ").");
            }
            lastTick = e.tick();
            switch (e) {
                case CommandApplied c -> {
                    if (c.tick() >= untilTick) {
                        throw new ReplayException("Befehl #" + c.sequence() + " bei Tick " + c.tick() + " liegt nicht vor dem Speichertick "
                                + untilTick + ".");
                    }
                    if (c.tick() == lastCommandTick && c.sequence() <= lastSequence) {
                        throw new ReplayException("Befehl #" + c.sequence() + " steht in Tick " + c.tick() + " nicht in Nummernfolge.");
                    }
                    lastCommandTick = c.tick();
                    lastSequence = c.sequence();
                    commands.computeIfAbsent(c.tick(), k -> new ArrayList<>()).add(c);
                }
                case MapChangeRequested m -> {
                    if (m.tick() > untilTick) {
                        throw new ReplayException("Kartenänderung bei Tick " + m.tick() + " liegt nach dem Speichertick " + untilTick + ".");
                    }
                    mapChanges.computeIfAbsent(m.tick(), k -> new ArrayList<>()).add(m);
                }
            }
        }
        Simulation sim = origin.createSimulation();
        if (sim.clock().tick() != 0) {
            throw new ReplayException("Ein frischer Lauf beginnt nicht bei Tick 0.");
        }
        while (true) {
            long t = sim.clock().tick();
            for (MapChangeRequested m : mapChanges.getOrDefault(t, List.of())) {
                MapChange.Impact impact = sim.applyMapChange(m.network());
                if (impact.blocked() == m.accepted()) {
                    throw new ReplayException("Kartenänderung auf Revision " + m.network().revision() + " vor Tick " + t
                            + " wurde beim Nachrechnen " + (m.accepted() ? "abgewiesen" : "übernommen") + ", beim Speichern "
                            + (m.accepted() ? "übernommen" : "abgewiesen") + ".");
                }
            }
            if (t >= untilTick) {
                break;
            }
            for (CommandApplied c : commands.getOrDefault(t, List.of())) {
                sim.restoreCommand(t, c.sequence(), c.command());
            }
            sim.step();
            if (progress != null) {
                progress.accept(sim.clock().tick());
            }
        }
        for (PendingCommand p : pending) {
            if (p.targetTick() >= 0 && p.targetTick() < untilTick) {
                throw new ReplayException("Ausstehender Befehl #" + p.sequence() + " hat den vergangenen Zieltick " + p.targetTick() + ".");
            }
            if (p.sequence() >= nextSequence) {
                throw new ReplayException("Ausstehender Befehl #" + p.sequence() + " liegt nicht unter der nächsten Nummer " + nextSequence + ".");
            }
            sim.restoreCommand(p.targetTick(), p.sequence(), p.command());
        }
        sim.restoreCommandSequence(nextSequence);
        return sim;
    }
}
