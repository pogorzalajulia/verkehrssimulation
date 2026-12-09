package de.verkehrssimulation.simulation;

/**
 * Fachlicher Befehl an die Simulation (Start einer Fahrt, Fahrzeug hinzufügen, später Sperrungen,
 * Wetter, Kartenänderungen). Befehle werden nie sofort ausgeführt, sondern zu Beginn des nächsten
 * Ticks in der Reihenfolge (Zieltick, Sequenznummer) angewendet. So ist reproduzierbar, in welchem
 * Tick eine Bedienung wirksam wurde.
 */
@FunctionalInterface
public interface SimulationCommand {

    /** Führt den Befehl aus; wird nur vom Simulationsthread an einer Tickgrenze aufgerufen. */
    void apply(Simulation simulation);

    /** Beschreibung für das Ereignisprotokoll. */
    default String description() {
        return getClass().getSimpleName();
    }
}
