package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleType;

/**
 * Bedienbefehle der Sandbox (Katalog E3, Interviewpunkt 08). Jeder Befehl prüft seine
 * Vorbedingungen erst an der Tickgrenze im Simulationsthread; ein abgewiesener Befehl erscheint
 * mit Grund im Ereignisprotokoll und ändert nichts.
 */
public final class SandboxCommands {

    private SandboxCommands() {
    }

    /** Manuelle Zielzuweisung – steht getrennt von den automatischen Fahrten im Plan. */
    public record AssignDestination(int vehicleId, String destinationPlaceId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.assignManualDestination(vehicleId, destinationPlaceId);
        }

        @Override
        public String description() {
            return "Ziel " + destinationPlaceId + " für V" + vehicleId;
        }
    }

    /**
     * Fügt ein Fahrzeug über denselben Erzeugungsweg wie der Normalstart hinzu. Geprüft werden
     * Flottengröße (höchstens 50), Eignung des Standorts für den Typ und ein freier Stellplatz.
     */
    public record AddVehicle(VehicleType type, String placeId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            add(simulation, type, placeId, DrivingProfile.REGULAR);
        }

        @Override
        public String description() {
            return type.label() + " an " + placeId + " hinzufügen";
        }
    }

    /**
     * Wie {@link AddVehicle}, mit gewähltem Fahrprofil (S16): vorausschauend oder ein klar bezeichnetes Fehlverhalten
     * („zu schnell“, „missachtet Rot“). Eigener Befehl, damit gespeicherte {@code AddVehicle}-Befehle älterer Stände
     * unverändert lesbar bleiben.
     */
    public record AddVehicleWithProfile(VehicleType type, String placeId, String profileId) implements SimulationCommand {
        public AddVehicleWithProfile {
            DrivingProfile.byId(profileId); // unbekanntes Profil schon beim Anlegen abweisen
        }

        @Override
        public void apply(Simulation simulation) {
            add(simulation, type, placeId, DrivingProfile.byId(profileId));
        }

        @Override
        public String description() {
            return type.label() + " (" + DrivingProfile.byId(profileId).label() + ") an " + placeId + " hinzufügen";
        }
    }

    private static void add(Simulation simulation, VehicleType type, String placeId, DrivingProfile profile) {
        if (simulation.vehicles().size() >= Simulation.MAX_FLEET) {
            throw new IllegalArgumentException("Flotte hat bereits " + Simulation.MAX_FLEET + " Fahrzeuge.");
        }
        Place place = simulation.network().place(placeId);
        if (!FleetComposer.suitable(simulation.network(), type, place)) {
            throw new IllegalArgumentException(type.label() + " kann nicht an " + place.name() + " ("
                    + place.kind().label() + ") abgestellt werden.");
        }
        Vehicle v = simulation.addVehicle(type, profile, placeId, null);
        v.setAnchors(placeId, null);
        simulation.log(LogEntry.Category.COMMAND, v.label() + " (" + type.label() + ") an " + place.name() + " hinzugefügt"
                + (profile == DrivingProfile.REGULAR ? "" : " – Profil „" + profile.label() + "“"));
    }

    /** Entfernt ein Fahrzeug; Stellplätze, Freigaben und offene Fahrten werden nachvollziehbar aufgelöst. */
    public record RemoveVehicle(int vehicleId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.removeVehicle(vehicleId);
        }

        @Override
        public String description() {
            return "V" + vehicleId + " entfernen";
        }
    }

    /**
     * Ampelmodus wählen (Abschnitt 6.3 „Konfiguration“): {@code intersectionId == null} ändert die
     * Stadtvorgabe; sonst wird die Kreuzung überschrieben ({@code mode == null}: wieder Stadtvorgabe).
     * Wirksam an der nächsten sicheren Phasengrenze.
     */
    public record SetSignalMode(String intersectionId, SignalMode mode) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            if (intersectionId == null) {
                simulation.setCitySignalMode(mode);
            } else {
                simulation.setSignalOverride(intersectionId, mode);
            }
        }

        @Override
        public String description() {
            return "Ampelmodus " + (intersectionId == null ? "Stadt" : intersectionId) + " → " + (mode == null ? "Stadtvorgabe" : mode.label());
        }
    }

    /** Sensorausfall auslösen/beheben; {@code sensorId == null} betrifft alle Sensoren des Knotens. */
    public record SetSensorFailure(String intersectionId, String sensorId, boolean failed) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.setSensorFailed(intersectionId, sensorId, failed);
        }

        @Override
        public String description() {
            return (failed ? "Sensorausfall " : "Sensoren reparieren ") + intersectionId + (sensorId == null ? "" : " " + sensorId);
        }
    }

    /** Technischer Ampelausfall bzw. Wiedereinschalten. */
    public record SetSignalFailure(String intersectionId, boolean failed) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.setSignalFailed(intersectionId, failed);
        }

        @Override
        public String description() {
            return (failed ? "Ampelausfall " : "Ampel einschalten ") + intersectionId;
        }
    }

    // ----- S10: Wetter und Ereignisse -------------------------------------------------------

    /**
     * Wetter manuell setzen. Ein manueller Eingriff in einen automatischen Lauf stellt den Modus ab
     * dieser Befehlsgrenze auf „manuell“; Befehle wirken zu Tickbeginn vor der Wetterauswertung und
     * haben damit bei gleichem Zeitpunkt Vorrang vor einem Planeintrag.
     */
    public record SetWeather(Weather weather) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.setWeather(weather);
        }

        @Override
        public String description() {
            return "Wetter → " + weather.label();
        }
    }

    /** Martinshorn eines Einsatzfahrzeugs ein- oder ausschalten (Blaulicht bleibt; S11). */
    public record SetHorn(int vehicleId, boolean on) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            Vehicle v = simulation.vehicle(vehicleId);
            if (!v.type().isEmergencyType()) {
                throw new IllegalArgumentException(v.label() + " ist kein Einsatzfahrzeug.");
            }
            v.setHornActive(on);
            simulation.log(LogEntry.Category.COMMAND, v.label() + ": Martinshorn " + (on ? "ein" : "aus")
                    + (on ? "" : " – Platzmachen nur noch bei Sicht"));
        }

        @Override
        public String description() {
            return "Martinshorn V" + vehicleId + (on ? " ein" : " aus");
        }
    }

    /** Person an einem Gehweg-Endpunkt platzieren (S12); Start, sobald der Platz frei ist. */
    public record PlacePedestrian(String nodeId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.placePedestrian(nodeId);
        }

        @Override
        public String description() {
            return "Fußgänger an " + nodeId;
        }
    }

    /** Panne eines fahrenden Fahrzeugs auslösen. */
    public record TriggerBreakdown(int vehicleId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            TrafficEvent e = simulation.triggerBreakdown(vehicleId);
            simulation.log(LogEntry.Category.COMMAND, e.id() + " angelegt");
        }

        @Override
        public String description() {
            return "Panne V" + vehicleId;
        }
    }

    /** Unfall eines fahrenden Fahrzeugs mit gewählter Schwere auslösen. */
    public record TriggerAccident(int vehicleId, Severity severity) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            TrafficEvent e = simulation.triggerAccident(vehicleId, severity);
            simulation.log(LogEntry.Category.COMMAND, e.id() + " angelegt");
        }

        @Override
        public String description() {
            return "Unfall V" + vehicleId + " (" + severity.label() + ")";
        }
    }

    /** Fahrtrichtung ohne Endzeit sperren; bleibt als eigener Grund bis zur manuellen Freigabe sichtbar. */
    public record CloseRoad(String roadId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            TrafficEvent e = simulation.closeRoad(roadId);
            simulation.log(LogEntry.Category.COMMAND, e.id() + " angelegt");
        }

        @Override
        public String description() {
            return "Sperrung " + roadId;
        }
    }

    /** Freigabebefehl für genau diesen Sperrgrund. */
    public record ReleaseClosure(String eventId) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.releaseClosure(eventId);
        }

        @Override
        public String description() {
            return "Sperrung " + eventId + " freigeben";
        }
    }

    /** Baustelle auf einer Spur sofort einrichten. */
    public record StartConstruction(String laneId, double fromM, double toM, long durationS, double neighborLimitKmh)
            implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.activateNow(new PlannedEvent.Construction(0, laneId, fromM, toM, durationS, neighborLimitKmh));
        }

        @Override
        public String description() {
            return "Baustelle " + laneId;
        }
    }

    /** Ampelausfall für eine Dauer mit anschließendem geordnetem Wiederanlauf. */
    public record StartSignalFailureEvent(String intersectionId, long durationS) implements SimulationCommand {
        @Override
        public void apply(Simulation simulation) {
            simulation.activateNow(new PlannedEvent.SignalFailure(0, intersectionId, durationS));
        }

        @Override
        public String description() {
            return "Ampelausfall " + intersectionId + " für " + durationS + " s";
        }
    }
}
