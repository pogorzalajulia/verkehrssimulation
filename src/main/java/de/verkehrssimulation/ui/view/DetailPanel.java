package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.traffic.SignalPlant;
import de.verkehrssimulation.simulation.VehicleSnapshot;

import javax.swing.BorderFactory;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.util.Map;
import java.util.SortedSet;

/**
 * Zeigt die fachlichen Details der Auswahl: bei Fahrzeugen u. a. ID, Typ, Zustand, Tempo, Ziel,
 * Route und den konkreten Grund für Bremsen oder Warten – als Text, nicht nur über Farben.
 */
public final class DetailPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final JEditorPane text = new JEditorPane("text/html", "");
    private String lastHtml = "";

    public DetailPanel() {
        super(new BorderLayout());
        setBorder(BorderFactory.createTitledBorder("Auswahl"));
        text.setEditable(false);
        text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        add(new JScrollPane(text), BorderLayout.CENTER);
    }

    public void update(SimulationSnapshot snapshot, Selection selection) {
        String html = render(snapshot, selection);
        if (!html.equals(lastHtml)) {
            lastHtml = html;
            text.setText(html);
            text.setCaretPosition(0);
        }
    }

    /** Erzeugt den Detailtext; öffentlich für Tests und die Dokumentation. */
    public static String render(SimulationSnapshot snapshot, Selection selection) {
        StringBuilder sb = new StringBuilder("<html><body style='font-family:sans-serif;font-size:11px'>");
        if (snapshot == null || selection == null) {
            sb.append("<p>Fahrzeug, Kreuzung oder Straße in der Karte anklicken.</p>"
                    + "<p><b>Bedienung:</b> Leertaste Start/Pause, Punkt = eine Sekunde weiter, Mausrad zoomt, "
                    + "mittlere/rechte Maustaste verschiebt.</p>");
        } else {
            switch (selection.kind()) {
                case VEHICLE -> vehicle(sb, snapshot, selection.vehicleId());
                case INTERSECTION -> intersection(sb, snapshot, selection.id());
                case ROAD -> road(sb, snapshot, selection.id());
            }
        }
        return sb.append("</body></html>").toString();
    }

    private static void vehicle(StringBuilder sb, SimulationSnapshot s, int id) {
        VehicleSnapshot v = s.vehicle(id);
        if (v == null) {
            sb.append("<p>Fahrzeug V").append(id).append(" existiert nicht mehr.</p>");
            return;
        }
        sb.append("<h3>").append(v.label()).append(" – ").append(v.type().label()).append("</h3><table>");
        row(sb, "Zustand", v.state().label());
        row(sb, "Fahrprofil", v.profileLabel());
        if (v.onRoad()) {
            row(sb, "Geschwindigkeit", Units.format("%.1f km/h", Units.mpsToKmh(v.speedMps())));
            row(sb, "Beschleunigung", Units.format("%+.2f m/s²%s", v.accelerationMps2(), v.emergencyBraking() ? " (Notbremsung)" : ""));
            row(sb, "Straße / Spur", v.roadId() + (v.laneIndex() >= 0 ? " / Spur " + v.laneIndex() : " (auf Kreuzung)"));
            row(sb, "Stück / Position", v.segmentId() + Units.format(" bei %.1f m", v.frontPositionM()));
        } else if (v.currentPlaceId() != null) {
            row(sb, "Standort", escape(s.network().place(v.currentPlaceId()).name()) + " (geparkt)");
        } else if (v.locationIntersectionId() != null) {
            row(sb, "Standort", "Knoten " + v.locationIntersectionId());
        }
        if (v.homePlaceId() != null) {
            row(sb, "Heimat / Arbeit", escape(s.network().place(v.homePlaceId()).name())
                    + (v.workPlaceId() != null ? " / " + escape(s.network().place(v.workPlaceId()).name()) : ""));
        }
        if (v.nextDepartureTick() >= 0) {
            row(sb, "nächste Abfahrt", s.timeOfDayAt(v.nextDepartureTick()));
        }
        if (v.awaitingParking()) {
            row(sb, "Parken", "<b>wartet vor dem Ziel auf einen freien Stellplatz</b>");
        }
        row(sb, "Ziel", v.destinationName() == null ? "–" : v.destinationName() + " (" + v.destinationId() + ")");
        if (!v.routeRoadIds().isEmpty()) {
            StringBuilder route = new StringBuilder();
            for (int i = 0; i < v.routeRoadIds().size(); i++) {
                if (i > 0) {
                    route.append(" → ");
                }
                boolean current = v.onRoad() && i == v.routeIndex();
                route.append(current ? "<b>" : "").append(v.routeRoadIds().get(i)).append(current ? "</b>" : "");
            }
            boolean line = v.serviceText() != null && (v.type() == de.verkehrssimulation.vehicle.VehicleType.BUS
                    || v.type() == de.verkehrssimulation.vehicle.VehicleType.TRAM);
            row(sb, "Route", route + (line ? " <i>(feste Linie)</i>" : v.fixedRoute() ? " <i>(feste Teststrecke)</i>" : " <i>(berechnet)</i>"));
        }
        String reason = v.waitDetail().isEmpty() ? v.waitReason().label() : v.waitReason().label() + ": " + v.waitDetail();
        row(sb, "Grund", escape(reason));
        if (v.laneChangeText() != null) {
            row(sb, "Spurwechsel", escape(v.laneChangeText()));
        }
        if (v.rerouteText() != null) {
            row(sb, "Routenprüfung", escape(v.rerouteText()));
        }
        if (v.incidentText() != null) {
            row(sb, v.state() == de.verkehrssimulation.vehicle.VehicleState.OUT_OF_SERVICE ? "Unfall/Panne" : "Ereignis",
                    "<b>" + escape(v.incidentText()) + "</b>");
        }
        if (v.emergencyText() != null) {
            row(sb, v.type().isEmergencyType() ? "Einsatz" : "Platz machen", "<b>" + escape(v.emergencyText()) + "</b>");
        }
        if (v.serviceText() != null) {
            row(sb, v.type() == de.verkehrssimulation.vehicle.VehicleType.BUS || v.type() == de.verkehrssimulation.vehicle.VehicleType.TRAM
                    ? "Linienbetrieb" : "Wegwahl", escape(v.serviceText()).replace(" · ", "<br>"));
            transitTrips(sb, s, v.id());
        }
        row(sb, "Fahrzeit", Units.formatDuration(v.tripSeconds()));
        row(sb, "verkehrsbedingt gewartet", Units.format("%.1f s", v.tripWaitingSeconds()));
        row(sb, "Strecke", Units.format("%.0f m", v.tripDistanceM()));
        row(sb, "abgeschlossene Fahrten", Integer.toString(v.completedTrips()));
        sb.append("</table>");
        sb.append("<p><b>Fahrtenplan</b> (manuell zugewiesene Fahrten mit <i>M</i>)</p>");
        if (v.plan().isEmpty()) {
            sb.append("<p>keine offenen Fahrten</p>");
        } else {
            sb.append("<ol>");
            for (VehicleSnapshot.PlannedTripView p : v.plan()) {
                sb.append("<li>").append(p.manual() ? "<i>M</i> " : "").append(escape(p.purpose())).append(" → ")
                        .append(escape(p.destinationName()));
                if (p.parkingPlaceName() != null && !p.parkingPlaceName().equals(p.destinationName())) {
                    sb.append(" (parkt: ").append(escape(p.parkingPlaceName())).append(')');
                }
                sb.append(" · ").append(p.earliestTick() < 0 ? "nach Aufenthalt" : "ab " + s.timeOfDayAt(p.earliestTick()));
                if (p.stayS() > 0) {
                    sb.append(", bleibt ").append(Units.formatDuration(p.stayS())).append(" min");
                }
                sb.append(" · ").append(p.status());
                if (!p.note().isEmpty()) {
                    sb.append("<br><small>").append(escape(p.note())).append("</small>");
                }
                sb.append("</li>");
            }
            sb.append("</ol>");
        }
    }

    private static void intersection(StringBuilder sb, SimulationSnapshot s, String id) {
        RoadNetwork n = s.network();
        if (!n.hasIntersection(id)) {
            sb.append("<p>Knoten ").append(id).append(" existiert nicht mehr.</p>");
            return;
        }
        Intersection node = n.intersection(id);
        sb.append("<h3>Knoten ").append(node.id()).append(" – ").append(escape(node.name())).append("</h3><table>");
        row(sb, "Regelung", node.control().label());
        SimulationSnapshot.SignalView signal = s.signals().get(id);
        if (signal != null) {
            row(sb, "Ampel (" + signal.status().mode() + ")", "<b>" + escape(signal.status().describe()) + "</b>");
            StringBuilder lanes = new StringBuilder();
            signal.laneColors().forEach((lane, color) -> lanes.append(lane).append(": ").append(color.label())
                    .append(" [").append(color.symbol()).append("]<br>"));
            row(sb, "Zufahrten", lanes.toString());
            SignalPlant.Diagnostics d = signal.diagnostics();
            if (d != null) {
                row(sb, "Betrieb", escape(d.operation().label()) + (d.selectedMode() != d.activeMode() || d.sensorFallback()
                        ? " · gewählt: " + d.selectedMode().label() : ""));
                row(sb, "Begründung", escape(d.decision()));
                StringBuilder demand = new StringBuilder();
                for (de.verkehrssimulation.traffic.sensor.PhaseDemand pd : d.demand()) {
                    demand.append(escape(pd.label())).append(": Q=").append(pd.queued()).append(", A=").append(pd.arriving())
                            .append(pd.observed() ? "" : " (unbekannt)").append(pd.estimated() ? " (geschätzt)" : "")
                            .append("<br>");
                }
                if (d.activeMode() == de.verkehrssimulation.traffic.SignalMode.ADAPTIVE || d.selectedMode()
                        == de.verkehrssimulation.traffic.SignalMode.ADAPTIVE) {
                    demand.append("<i>Rang 2·Q + A + min(W,120)/15:</i><br>");
                    d.ranks().forEach(rk -> demand.append(escape(rk)).append("<br>"));
                }
                row(sb, "Nachfrage (Sensoren)", demand.toString());
                StringBuilder sensors = new StringBuilder();
                for (de.verkehrssimulation.traffic.sensor.SensorReading r : d.readings()) {
                    sensors.append(r.sensor().laneId()).append(" ").append(escape(r.describe())).append("<br>");
                }
                row(sb, "Sensoren", sensors.length() == 0 ? "keine" : sensors.toString());
                row(sb, "Beobachtbarkeit", d.limitation().isEmpty()
                        ? "Radar/Kamera bis zur Reichweite, Schleife nur im Messfeld; davor keine Erfassung"
                        : "<b>eingeschränkt:</b> " + escape(d.limitation()));
            }
        }
        for (SimulationSnapshot.EventView e : s.events()) {
            if (e.active() && id.equals(intersectionOf(e))) {
                row(sb, "Ereignis", "<b>" + escape(e.title()) + "</b> – " + escape(e.status()));
            }
        }
        row(sb, "Kreuzungsradius", Units.format("%.1f m", node.radiusM()));
        row(sb, "Zufahrten", Integer.toString(n.incomingRoads(id).size()));
        sb.append("</table><p><b>Belegte Fahrbeziehungen</b></p><ul>");
        boolean any = false;
        for (Map.Entry<String, SortedSet<Integer>> e : s.reservations().entrySet()) {
            Movement m = n.movement(e.getKey());
            if (m.intersectionId().equals(id)) {
                any = true;
                sb.append("<li>").append(m.fromLane().road().id()).append(" → ").append(m.toLane().road().id())
                        .append(" (").append(m.turnType().label()).append("): ");
                e.getValue().forEach(vid -> sb.append("V").append(vid).append(' '));
                sb.append("</li>");
            }
        }
        if (!any) {
            sb.append("<li>frei</li>");
        }
        sb.append("</ul>");
    }

    private static void road(StringBuilder sb, SimulationSnapshot s, String id) {
        RoadNetwork n = s.network();
        if (!n.hasRoad(id)) {
            sb.append("<p>Straße ").append(id).append(" existiert nicht mehr.</p>");
            return;
        }
        Road road = n.road(id);
        sb.append("<h3>Straße ").append(road.id()).append("</h3><table>");
        row(sb, "Typ", road.roadClass().label());
        row(sb, "Richtung", road.fromId() + " → " + road.toId() + (road.isOneWay() ? " (Einbahnstraße)" : " (Gegenrichtung " + road.oppositeRoadId().orElse("") + ")"));
        row(sb, "Länge", Units.format("%.1f m", road.lengthM()));
        row(sb, "Tempolimit", Units.format("%.0f km/h", Units.mpsToKmh(road.speedLimitMps())));
        row(sb, "Spuren", Integer.toString(road.lanes().size()));
        int count = 0;
        StringBuilder ids = new StringBuilder();
        for (VehicleSnapshot v : s.vehicles()) {
            if (v.onRoad() && v.segmentId() != null) {
                for (Lane lane : road.lanes()) {
                    if (lane.id().equals(v.segmentId())) {
                        count++;
                        ids.append(v.label()).append(' ');
                    }
                }
            }
        }
        row(sb, "Fahrzeuge (Front)", count + (count > 0 ? ": " + ids : ""));
        for (SimulationSnapshot.JamView jam : s.jams()) {
            if (jam.roadId().equals(road.id())) {
                row(sb, "Stau", Units.format("%s seit %s: %.0f m (%.0f–%.0f m), %d Fahrzeuge je ≥ 30 s unter 5 km/h",
                        jam.id(), s.timeOfDayAt(jam.startTick()), jam.lengthM(), jam.fromM(), jam.toM(), jam.vehicles()));
            }
        }
        StringBuilder state = new StringBuilder();
        for (SimulationSnapshot.EventView e : s.events()) {
            if (!e.active()) {
                continue;
            }
            for (de.verkehrssimulation.events.LaneRestriction r : e.restrictions()) {
                if (n.hasLane(r.laneId()) && n.lane(r.laneId()).road().id().equals(road.id())) {
                    state.append(r.blocked() ? "<b>gesperrt</b> " : Units.format("<b>max. %.0f km/h</b> ",
                            Units.mpsToKmh(r.speedLimitMps()))).append(r.laneId())
                            .append(Units.format(" %.0f–%.0f m", r.fromM(), r.toM())).append(" – ").append(escape(e.title()))
                            .append(" (Ende: ").append(escape(e.endCondition()))
                            .append(e.plannedEndTick() >= 0 ? " " + s.timeOfDayAt(e.plannedEndTick()) : "").append(")<br>");
                }
            }
        }
        row(sb, "Zustand", state.length() == 0 ? "befahrbar" : state.toString());
        for (SimulationSnapshot.StopView stop : s.transit().stops()) {
            if (road.id().equals(stop.roadId())) {
                row(sb, "Haltestelle", escape(stop.name()) + Units.format(" bei %.0f m", stop.positionM())
                        + (stop.waitingByLine().isEmpty() ? "" : " – wartend: " + stop.waitingByLine()));
            }
        }
        for (SimulationSnapshot.CrossingView c : s.crossings()) {
            de.verkehrssimulation.map.Crossing crossing = n.crossings().get(c.id());
            boolean here = crossing != null && (crossing.footRoadIds().contains(road.id())
                    || road.lanes().stream().anyMatch(l -> crossing.positionOn(l.id()) >= 0));
            if (here) {
                row(sb, c.type().label(), "<b>" + escape(c.name()) + "</b> – " + escape(c.stateLabel())
                        + " · Fahrzeuge " + (c.vehiclesMayPass() ? "dürfen passieren" : "halten")
                        + " · Personen " + (c.pedestriansMayEnter() ? "dürfen queren" : "warten")
                        + " · wartend " + c.waiting() + ", querend " + c.onCrossing()
                        + Units.format(" · Länge %.1f m", crossing.lengthM()));
            }
        }
        for (SimulationSnapshot.EventView e : s.events()) {
            if (e.missionLines().isEmpty() || !road.id().equals(e.roadIdOrNull())) {
                continue;
            }
            StringBuilder lines = new StringBuilder();
            for (String line : e.missionLines()) {
                lines.append(line.startsWith("t = ") ? "<i>" + escape(line) + "</i>" : "<b>" + escape(line) + "</b>").append("<br>");
            }
            row(sb, "Einsatz " + e.id(), lines.toString());
        }
        sb.append("</table>");
    }

    /** Letzte Fahrten der Linie eines Linienfahrzeugs mit Soll- und Istzeiten (S12). */
    private static void transitTrips(StringBuilder sb, SimulationSnapshot s, int vehicleId) {
        for (SimulationSnapshot.LineView line : s.transit().lines()) {
            if (line.vehicleIds().contains(vehicleId)) {
                StringBuilder t = new StringBuilder(escape(line.check())).append("<br>");
                line.recentTrips().stream().limit(4).forEach(trip -> t.append(escape(trip)).append("<br>"));
                row(sb, "Linie " + line.id(), t.toString());
            }
        }
    }

    /** Knoten eines Ereignisses (Ampelausfall) oder {@code null}. */
    private static String intersectionOf(SimulationSnapshot.EventView e) {
        return e.type() == de.verkehrssimulation.events.EventType.SIGNAL_FAILURE ? e.location().replace("Ampel ", "") : null;
    }

    private static void row(StringBuilder sb, String key, String value) {
        sb.append("<tr><td valign='top'><b>").append(key).append("</b></td><td>").append(value).append("</td></tr>");
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
