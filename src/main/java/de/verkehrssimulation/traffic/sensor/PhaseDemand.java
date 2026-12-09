package de.verkehrssimulation.traffic.sensor;

import java.util.List;

/**
 * Nachfrage einer anfordernden Gruppe (= Signalphase) aus den verfügbaren Sensordaten.
 *
 * @param queued     Q: erkannte Fahrzeuge, die auf die Freigabe warten (langsamer als 2 m/s)
 * @param arriving   A: erkannte fahrende Ankömmlinge mit voraussichtlicher Ankunft in ≤ 8 s (ohne Q)
 * @param observed   mindestens eine Spur der Gruppe liefert verlässliche Messwerte
 * @param limited    eingeschränkte Beobachtbarkeit (nur Schleife oder eine Spur ohne Messung)
 * @param estimated  Q enthält geschätzte Anforderungen (Schleifenbelegung, Ersatzanforderung)
 * @param vehicleIds einzeln erkannte Fahrzeuge der Gruppe, jedes höchstens einmal
 * @param note       Erläuterung der Einschränkung oder leer
 */
public record PhaseDemand(String phaseId, String label, int queued, int arriving, boolean observed, boolean limited,
                          boolean estimated, List<Integer> vehicleIds, String note) {

    public PhaseDemand {
        vehicleIds = List.copyOf(vehicleIds);
    }

    public boolean hasDemand() {
        return queued + arriving > 0;
    }
}
