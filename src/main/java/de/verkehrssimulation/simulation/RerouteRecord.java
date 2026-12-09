package de.verkehrssimulation.simulation;

import de.verkehrssimulation.routing.RerouteDecision;

import java.util.List;

/**
 * Nachweis einer Routenprüfung wegen Stau (Abschnitt 5.4): Auslöser, beide Restfahrzeitschätzungen,
 * Schwelle, Wechselknoten und die danach gültige Kantenfolge ab der aktuellen Straße.
 *
 * @param tick          Zeitpunkt der Prüfung (Tickgrenze)
 * @param trigger       Auslöser, z. B. „Stau J2 auf A2-A3“
 * @param switchNodeId  Knoten am Ende der Verzweigungsstraße, ab dem sich die Wege trennen können
 * @param roadIds       danach gültige Straßenfolge ab der aktuellen Straße
 * @param switched      {@code true}, wenn die Alternative zugewiesen wurde
 * @param costModel     Beschreibung des Kostenstands (Schätzer, Signalstand)
 */
public record RerouteRecord(long tick, int vehicleId, String tripId, String trigger, RerouteDecision decision,
                            String switchNodeId, List<String> roadIds, boolean switched, String costModel) {

    public RerouteRecord {
        roadIds = List.copyOf(roadIds);
    }

    public String describe() {
        return trigger + ": " + decision.describe() + (switched ? ", Wechsel an " + switchNodeId : "");
    }
}
