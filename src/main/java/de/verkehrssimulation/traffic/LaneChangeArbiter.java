package de.verkehrssimulation.traffic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Reservierungslogik für gleichzeitige Spurwechsel (Abschnitt 4.4). Alle Absichten eines Subschritts
 * wurden aus demselben Vorzustand ermittelt und einzeln als sicher geprüft. Der Schiedsrichter
 * vergibt nun die Zielintervalle: zuerst notwendige Wechsel (Abbiegezwang), dann nach Zeitpunkt der
 * ersten Anforderung, bei Gleichstand nach kleinerer Fahrzeug-ID. Ein Wechsel wird abgelehnt, wenn
 * sein Zielintervall einem bereits vergebenen auf derselben Spur näher kommt als der Standabstand
 * zuzüglich des in der Wechseldauer aufgeholten Geschwindigkeitsunterschieds.
 */
public final class LaneChangeArbiter {

    /**
     * Eine geprüfte Absicht.
     *
     * @param rearM  Heck auf der Zielspur nach Übertragung (m)
     * @param frontM Front auf der Zielspur nach Übertragung (m)
     * @param order  Subschritt der ersten Anforderung (kleiner = älter)
     */
    public record Request(int vehicleId, String sourceLaneId, String targetLaneId, double rearM, double frontM,
                          double speedMps, boolean mandatory, long order) {
    }

    /** Entscheidung je Absicht; abgelehnte nennen den Grund und das Fahrzeug mit der Reservierung. */
    public record Decision(Request request, boolean granted, String detail, int blockingVehicleId) {
    }

    private static final Comparator<Request> PRIORITY = Comparator
            .comparing((Request r) -> !r.mandatory())
            .thenComparingLong(Request::order)
            .thenComparingInt(Request::vehicleId);

    private final double standstillGapM;
    private final double durationS;

    public LaneChangeArbiter(double standstillGapM, double durationS) {
        this.standstillGapM = standstillGapM;
        this.durationS = durationS;
    }

    /** Entscheidet alle Absichten; das Ergebnis ist in Vergabereihenfolge sortiert. */
    public List<Decision> arbitrate(List<Request> requests) {
        List<Request> sorted = new ArrayList<>(requests);
        sorted.sort(PRIORITY);
        List<Request> granted = new ArrayList<>();
        List<Decision> decisions = new ArrayList<>();
        for (Request r : sorted) {
            Request blocker = null;
            for (Request g : granted) {
                if (g.targetLaneId().equals(r.targetLaneId()) && tooClose(g, r)) {
                    blocker = g;
                    break;
                }
            }
            if (blocker == null) {
                granted.add(r);
                decisions.add(new Decision(r, true, "Lücke auf " + r.targetLaneId() + " reserviert", -1));
            } else {
                String why = blocker.mandatory() && !r.mandatory() ? "notwendiger Wechsel hat Vorrang"
                        : blocker.order() < r.order() ? "ältere Anforderung" : "gleichzeitige Anforderung, kleinere ID";
                decisions.add(new Decision(r, false, "Lücke auf " + r.targetLaneId() + " ist für V" + blocker.vehicleId()
                        + " reserviert (" + why + ")", blocker.vehicleId()));
            }
        }
        return decisions;
    }

    private boolean tooClose(Request a, Request b) {
        Request ahead = a.frontM() >= b.frontM() ? a : b;
        Request behind = ahead == a ? b : a;
        double required = standstillGapM + Math.max(0.0, (behind.speedMps() - ahead.speedMps()) * durationS);
        return ahead.rearM() - behind.frontM() < required;
    }
}
