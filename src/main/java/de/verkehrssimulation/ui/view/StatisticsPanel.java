package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.simulation.ParkingManager;
import de.verkehrssimulation.simulation.SimulationSnapshot;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.BoxLayout;

/**
 * Ein- und ausblendbare Kennzahlen des aktuellen Standes. Fehlende Stichproben werden ausdrücklich
 * benannt und nie als 0 angezeigt. Abgeschlossene, laufende, nicht angetretene und abgebrochene
 * Fahrten stehen getrennt. Diagramme und vollständige Messungen folgen in S15.
 */
public final class StatisticsPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final JLabel fleet = new JLabel();
    private final JLabel driving = new JLabel();
    private final JLabel trips = new JLabel();
    private final JLabel travel = new JLabel();
    private final JLabel waiting = new JLabel();
    private final JLabel speed = new JLabel();
    private final JLabel parking = new JLabel();
    private final JLabel traffic = new JLabel();
    private final JLabel incidents = new JLabel();
    private final JLabel transit = new JLabel();

    public StatisticsPanel() {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createTitledBorder("Kennzahlen"));
        add(fleet);
        add(driving);
        add(trips);
        add(travel);
        add(waiting);
        add(speed);
        add(traffic);
        add(incidents);
        add(transit);
        add(parking);
    }

    public void update(SimulationSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        SimulationSnapshot.Stats s = snapshot.stats();
        fleet.setText("Flotte: " + s.fleetSize() + " Fahrzeuge · " + snapshot.dayProfileLabel());
        driving.setText("unterwegs: " + s.driving() + " · geparkt: " + s.parked()
                + (s.departureBlocked() > 0 ? " · Einfahrt belegt: " + s.departureBlocked() : ""));
        trips.setText("Fahrten: " + s.completedTrips() + " abgeschlossen, " + s.driving() + " laufend, "
                + s.rejectedTrips() + " nicht angetreten, " + s.cancelledTrips() + " abgebrochen");
        travel.setText("Ø Fahrzeit: " + (Double.isNaN(s.averageTravelSeconds())
                ? "noch keine abgeschlossenen Fahrten" : Units.formatDuration(s.averageTravelSeconds())));
        waiting.setText("Ø Wartezeit je Fahrt: " + (Double.isNaN(s.averageWaitingSeconds())
                ? "noch keine abgeschlossenen Fahrten" : Units.format("%.1f s", s.averageWaitingSeconds())));
        speed.setText("Ø Tempo (fahrende): " + (Double.isNaN(s.averageSpeedKmh())
                ? "kein Fahrzeug unterwegs" : Units.format("%.1f km/h", s.averageSpeedKmh())));
        traffic.setText(trafficText(snapshot));
        incidents.setText(incidentText(snapshot));
        transit.setText(transitText(snapshot));
        StringBuilder p = new StringBuilder("<html>Parken (" + snapshot.parkingProfileLabel() + ")");
        if (s.awaitingParking() > 0) {
            p.append(" · <b>").append(s.awaitingParking()).append(" warten auf Platz</b>");
        }
        for (ParkingManager.Occupancy o : snapshot.parking()) {
            p.append("<br>").append(o.name()).append(": ").append(o.occupied()).append(" belegt, ")
                    .append(o.reserved()).append(" reserviert, ").append(o.free()).append(" frei von ").append(o.capacity());
        }
        parking.setText(p.append("</html>").toString());
    }

    /**
     * Linienbetrieb und Fußverkehr (S12): je Linie Fahrten, Pünktlichkeit an den Endpunkten, unbediente Fahrten,
     * zurückgelassene Fahrgäste, Besetzung und Wartende; Fußgänger unterwegs, wartend, Querungen.
     */
    static String transitText(SimulationSnapshot snapshot) {
        SimulationSnapshot.Stats s = snapshot.stats();
        StringBuilder t = new StringBuilder("<html>");
        if (snapshot.transit().lines().isEmpty()) {
            t.append("Linien: keine<br>");
        }
        for (SimulationSnapshot.LineView l : snapshot.transit().lines()) {
            t.append(l.modeLabel()).append("linie ").append(l.id()).append(": ").append(l.completedTrips()).append(" Fahrten")
                    .append(Units.format(", Abfahrt Ø +%.0f s / max +%d s", l.averageDepartureDelayS(), l.maxDepartureDelayS()))
                    .append(", unbedient ").append(l.unservedTrips()).append(", zurückgelassen ").append(l.leftBehind())
                    .append("<br>&nbsp;&nbsp;").append(l.onBoard()).append(" an Bord, ").append(l.waiting()).append(" wartend, ")
                    .append(l.boarded()).append(" eingestiegen, ").append(l.alighted()).append(" ausgestiegen · Bestand ")
                    .append(l.vehicleIds().size()).append(" (nötig ").append(l.requiredVehicles()).append(")<br>");
        }
        t.append("Fußverkehr: ").append(s.pedestrians()).append(" unterwegs, ").append(s.pedestriansWaiting())
                .append(" warten am Übergang, ").append(s.crossingsCompleted()).append(" Querungen");
        return t.append("</html>").toString();
    }

    /** Wetter, Helligkeit, Ereignisse, Unfälle nach Ursache, Pannen und Folgen als Text (S10). */
    static String incidentText(SimulationSnapshot snapshot) {
        SimulationSnapshot.Stats s = snapshot.stats();
        StringBuilder t = new StringBuilder("<html>");
        if (snapshot.environment() != null) {
            t.append("Wetter: ").append(snapshot.environment().describe())
                    .append(Units.format(" · Helligkeit %.0f %%", 100 * snapshot.environment().brightness()));
        }
        t.append("<br>Ereignisse: ").append(s.activeEvents()).append(" aktiv · Unfälle: Kollision ").append(s.collisionAccidents())
                .append(", Zufall ").append(s.randomAccidents()).append(", vorgegeben ").append(s.specifiedAccidents())
                .append(" · Pannen ").append(s.breakdowns());
        if (s.speedingViolations() + s.redLightViolations() + s.redLightIntentions() > 0) {
            t.append("<br>Regelverstöße (Fehlverhalten): zu schnell ").append(s.speedingViolations()).append(" · Rot missachtet ")
                    .append(s.redLightViolations()).append(" (Absichten ").append(s.redLightIntentions()).append(")");
        }
        t.append("<br>außer Betrieb: ").append(s.outOfService()).append(" · unterbrochene Fahrten: ").append(s.abortedTrips())
                .append(" · vor Sperrung wartend: ").append(s.waitingAtClosures()).append(" · Zufallsversuche: ").append(s.randomAttempts());
        t.append("<br>Einsätze: ").append(s.activeMissions()).append(" aktiv, ").append(s.openRequests())
                .append(" Einsatzarten offen · Ankünfte ").append(s.emergencyArrivals());
        if (s.hinderedArrivals() > 0) {
            t.append(" (").append(s.hinderedArrivals()).append(" behindert)");
        }
        if (!Double.isNaN(s.averageResponseS())) {
            t.append(Units.format(" · Ø Alarm bis Ankunft %.0f s", s.averageResponseS()));
        }
        t.append("<br>Ampelpriorität: ").append(s.prioritySwitches()).append(" · machen Platz: ").append(s.yieldingVehicles())
                .append(" · Überführungen: ").append(s.towTransfers());
        return t.append("</html>").toString();
    }

    /** Staus (aktiv, erkannt, Spitzenlänge), Umleitungen und Spurwechsel als Text. */
    static String trafficText(SimulationSnapshot snapshot) {
        SimulationSnapshot.Stats s = snapshot.stats();
        StringBuilder t = new StringBuilder("<html>Staus: ").append(s.activeJams()).append(" aktiv, ")
                .append(s.totalJams()).append(" erkannt");
        if (s.totalJams() > 0) {
            t.append(Units.format(" · Spitze %.0f m", s.peakJamLengthM()));
        }
        for (SimulationSnapshot.JamView j : snapshot.jams()) {
            t.append("<br>&nbsp;&nbsp;").append(j.id()).append(" auf ").append(j.roadId())
                    .append(Units.format(": %.0f m, %d Fz., seit %s", j.lengthM(), j.vehicles(), snapshot.timeOfDayAt(j.startTick())));
        }
        t.append("<br>Umleitungen: ").append(s.reroutes()).append(" (davon wegen Sperrung ").append(s.closureReroutes())
                .append(") · Spurwechsel: ").append(s.laneChanges());
        if (!snapshot.signals().isEmpty()) {
            t.append("<br>Ampeln: ").append(snapshot.signals().size()).append(" (").append(s.adaptiveSignals())
                    .append(" adaptiv) · Ausfälle: Sensor ").append(s.sensorFailures()).append(", Ampel ").append(s.signalFailures());
        }
        return t.append("</html>").toString();
    }
}
