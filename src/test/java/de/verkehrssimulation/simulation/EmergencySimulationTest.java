package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.DispatchPolicy;
import de.verkehrssimulation.events.EndCondition;
import de.verkehrssimulation.events.EventCause;
import de.verkehrssimulation.events.EventManager;
import de.verkehrssimulation.events.EventType;
import de.verkehrssimulation.events.Mission;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.ServiceRole;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.events.TaskKind;
import de.verkehrssimulation.events.TaskPlan;
import de.verkehrssimulation.events.TrafficEvent;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.EmergencyStatus;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * S11: Disposition, Anfahrt mit Sondersignal, Rettungsgasse und Ausweichen am Rand, Hör- und
 * Sichtwahrnehmung, Aufgabenplan bis zur Freigabe, Rückkehr und Abschleppen.
 */
public final class EmergencySimulationTest {

    private EmergencySimulationTest() {
    }

    /** Einsatzstrecke der Kartensammlung mit wählbarer Klasse der einspurigen Zufahrt A–B. */
    static RoadNetwork gasse(RoadClass approach) {
        return de.verkehrssimulation.map.SampleMaps.emergencyCorridor(approach);
    }

    /** Stern mit drei Stichstraßen ab H; Wachen an A. */
    static RoadNetwork hub() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("einsatzstern", "Einsatzstern");
        b.intersection("A", "Wachen", -300, 0, IntersectionControl.NONE);
        b.intersection("H", "Stern", 0, 0, IntersectionControl.PRIORITY_SIGNS);
        b.intersection("N1", "Ost", 300, 0, IntersectionControl.NONE);
        b.intersection("N2", "Nord", 0, -300, IntersectionControl.NONE);
        b.intersection("N3", "Süd", 0, 300, IntersectionControl.NONE);
        b.twoWayRoad("A", "H", RoadClass.MAIN, 1);
        b.twoWayRoad("H", "N1", RoadClass.MAIN, 1);
        b.twoWayRoad("H", "N2", RoadClass.MAIN, 1);
        b.twoWayRoad("H", "N3", RoadClass.MAIN, 1);
        b.place(new Place("start", "Wohnen", PlaceKind.HOME, "A", new Vec2(-312, -12), 0));
        b.place(new Place("polizei-a", "Polizei", PlaceKind.POLICE_STATION, "A", new Vec2(-324, 0), 0));
        b.place(new Place("rettung-a", "Rettungswache", PlaceKind.RESCUE_STATION, "A", new Vec2(-312, 12), 0));
        b.place(new Place("feuerwehr-a", "Feuerwache", PlaceKind.FIRE_STATION, "A", new Vec2(-300, 24), 0));
        b.place(new Place("betriebshof-a", "Betriebshof", PlaceKind.DEPOT, "A", new Vec2(-288, 12), 0));
        b.place(new Place("z1", "Ost", PlaceKind.WORK, "N1", new Vec2(312, 0), 0));
        b.place(new Place("z2", "Nord", PlaceKind.WORK, "N2", new Vec2(0, -312), 0));
        b.place(new Place("z3", "Süd", PlaceKind.WORK, "N3", new Vec2(0, 312), 0));
        return b.build();
    }

    private static SimulationConfig quiet() {
        return SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withRandomAccidents(false);
    }

    private static Vehicle add(Simulation sim, VehicleType type, String place) {
        return sim.addVehicle(type, DrivingProfile.REGULAR, place, null);
    }

    private static void cars(Simulation sim, int count, String destination, long first, long gap) {
        for (int i = 0; i < count; i++) {
            Vehicle v = add(sim, VehicleType.CAR, "start");
            sim.planTrip(v.id(), destination, first + gap * i, 0, "Pendeln", List.of());
        }
    }

    private static TrafficEvent firstOf(Simulation sim, EventType type) {
        return sim.events().all().stream().filter(e -> e.type() == type).findFirst().orElseThrow();
    }

    private static boolean logContains(Simulation sim, String text) {
        return sim.logEntries().stream().anyMatch(e -> e.message().contains(text));
    }

    /** Beobachtungen während eines Laufs (je Tick). */
    private static final class Watch {
        boolean gap;
        boolean edge;
        boolean passedAlongside;
        boolean parallelYield;
        boolean noRoomNote;
        boolean emergencyAheadOfBlocker;

        void observe(Simulation sim) {
            List<Vehicle> left = new ArrayList<>();
            List<Vehicle> right = new ArrayList<>();
            for (Vehicle v : sim.vehicles()) {
                if (v.state() != VehicleState.DRIVING) {
                    continue;
                }
                String seg = v.segmentId();
                if (v.isYielding() && "B-C-1".equals(seg) && v.lateralOffsetM() < -0.3) {
                    left.add(v);
                }
                if (v.isYielding() && "B-C-0".equals(seg) && v.lateralOffsetM() > 0.3) {
                    right.add(v);
                }
                if (v.isYielding() && "A-B-0".equals(seg) && v.lateralOffsetM() > 1.5) {
                    edge = true;
                }
                if (v.isYielding() && v.lateralTargetM() == 0.0 && v.yieldNote().contains("kein Platz zum Ausweichen")) {
                    noRoomNote = true;
                }
                if (v.isYielding() && seg != null && seg.startsWith("R-S")) {
                    parallelYield = true;
                }
            }
            gap |= !left.isEmpty() && !right.isEmpty();
            for (Vehicle e : sim.vehicles()) {
                if (!e.signalActive() || e.state() != VehicleState.DRIVING || !(sim.network().segment(e.segmentId()) instanceof Lane el)) {
                    continue;
                }
                for (Vehicle v : sim.vehicles()) {
                    if (v == e || v.state() != VehicleState.DRIVING || !(sim.network().segment(v.segmentId()) instanceof Lane vl)
                            || vl.road() != el.road()) {
                        continue;
                    }
                    double vf = OccupancyIndex.mapPosition(v.frontPositionM(), vl.lengthM(), el.lengthM());
                    boolean alongside = e.frontPositionM() > vf - v.type().lengthM() && e.frontPositionM() - e.type().lengthM() < vf;
                    if (alongside && v.isYielding()) {
                        passedAlongside = true;
                    }
                    if (vl == el && !v.isYielding() && e.frontPositionM() > vf && e.frontPositionM() - e.type().lengthM() < vf) {
                        emergencyAheadOfBlocker = true;
                    }
                }
            }
        }
    }

    public static void register(TestRegistry r) {
        r.add("Wahrnehmung: Horn bis genau 300 m entlang des Weges, 301 m ohne Sicht nicht; Nebel 30 m sichtbar", () -> {
            Check.equal(EmergencyService.Perception.HORN, EmergencyService.perceive(300.0, true, 300.0, 150.0), "genau 300 m");
            Check.equal(EmergencyService.Perception.NONE, EmergencyService.perceive(301.0, true, 300.0, 150.0), "301 m ohne Sicht");
            Check.equal(EmergencyService.Perception.SIGHT, EmergencyService.perceive(30.0, false, 300.0,
                    Weather.FOG.visibilityM()), "Nebel: 30 m sichtbar");
            Check.equal(EmergencyService.Perception.NONE, EmergencyService.perceive(36.0, false, 300.0,
                    Weather.FOG.visibilityM()), "Nebel: 36 m ohne Horn nicht");
            Check.equal(EmergencyService.Perception.HORN, EmergencyService.perceive(36.0, true, 300.0,
                    Weather.FOG.visibilityM()), "Nebel mit Horn: gehört");
            Check.equal(EmergencyService.Perception.SIGHT, EmergencyService.perceive(120.0, false, 300.0, 150.0), "klar: Sicht 150 m");
            Check.equal(300.0, SimulationConfig.defaults().hearingRangeM(), "Standard-Hörabstand");
        });
        r.add("Geometrie: Gasse zwischen linker und rechter Nachbarspur, Rand mit Seitenraum, nie Gegenverkehr", () -> {
            RoadNetwork n = gasse(RoadClass.MAIN);
            Lane left = n.lane("B-C-1");
            Lane right = n.lane("B-C-0");
            Vehicle car = new Vehicle(1, VehicleType.CAR, DrivingProfile.REGULAR, "start", "A");
            Check.near(-0.65, EmergencyGeometry.yieldTarget(left, car), 1e-9, "linke Spur rückt 0,65 m nach links");
            Check.near(0.65 + 2.0, EmergencyGeometry.yieldTarget(right, car), 1e-9, "rechte Spur rückt nach rechts bis in den Seitenraum");
            Check.equal(right, EmergencyGeometry.gapPartner(left), "Gasse zwischen linker und rechter Nachbarspur");
            double[] bounds = EmergencyPassing.bounds(left.road(), VehicleType.AMBULANCE.widthM());
            Check.near(left.lateralOffsetM() - left.widthM() / 2 + 0.2 + 1.1, bounds[0], 1e-9, "linker Rand: Mittellinie, kein Gegenverkehr");
            Check.near(right.lateralOffsetM() + right.widthM() / 2 - 0.2 - 1.1, bounds[1], 1e-9, "rechter Rand ohne Seitenraum");
            Lane mainSingle = n.lane("A-B-0");
            Check.isTrue(EmergencyGeometry.singleLaneRoom(mainSingle, car, EmergencyGeometry.yieldTarget(mainSingle, car),
                    VehicleType.FIRE_ENGINE.widthM()), "Hauptstraße: Platz für das Feuerwehrfahrzeug am Pkw vorbei");
            Lane residential = gasse(RoadClass.RESIDENTIAL).lane("A-B-0");
            Check.isFalse(EmergencyGeometry.singleLaneRoom(residential, car, EmergencyGeometry.yieldTarget(residential, car),
                    VehicleType.AMBULANCE.widthM()), "Wohnstraße: kein Platz");
            Vehicle a = new Vehicle(2, VehicleType.AMBULANCE, DrivingProfile.REGULAR, "rettung-a", "A");
            Check.isFalse(EmergencyGeometry.laterallySeparated(a, car), "beide in der Spurmitte: Berührung");
            car.yieldTo(2, 2.65, "Test");
            car.stepLateral(10.0, 1.0);
            a.setLateralTarget(-0.4);
            a.stepLateral(1.0, 1.5);
            Check.isTrue(EmergencyGeometry.laterallySeparated(a, car), "seitlich getrennt: keine Kollision trotz Längsüberdeckung");
        });
        r.add("Disposition: Warteschlange nach Schwere, Eingang, ID; Fahrzeugwahl nach Anfahrt, dann kleinerer ID", () -> {
            EventManager m = new EventManager();
            TrafficEvent light = m.open(spec(EventType.ACCIDENT, Severity.LIGHT), 10);
            TrafficEvent severe = m.open(spec(EventType.ACCIDENT, Severity.SEVERE), 20);
            TrafficEvent medium = m.open(spec(EventType.ACCIDENT, Severity.MEDIUM), 5);
            TrafficEvent severe2 = m.open(spec(EventType.ACCIDENT, Severity.SEVERE), 20);
            TrafficEvent breakdown = m.open(spec(EventType.BREAKDOWN, null), 1);
            List<Mission> list = new ArrayList<>(List.of(new Mission(light, 10), new Mission(breakdown, 1), new Mission(severe2, 20),
                    new Mission(medium, 5), new Mission(severe, 20)));
            list.sort(DispatchPolicy.QUEUE_ORDER);
            Check.equal(List.of(severe.id(), severe2.id(), medium.id(), light.id(), breakdown.id()),
                    list.stream().map(Mission::eventId).toList(), "Schwere vor Eingang, Gleichstand nach ID");
            Check.equal(Optional.of(new DispatchPolicy.Candidate(4, 40.0)), DispatchPolicy.choose(List.of(
                    new DispatchPolicy.Candidate(9, 55.0), new DispatchPolicy.Candidate(7, 40.0), new DispatchPolicy.Candidate(4, 40.0))),
                    "kürzeste legale Anfahrt, Gleichstand kleinere ID");
        });
        r.add("S11-Abnahme: schwerer Unfall startet den Aufgabenplan; Rettungsgasse; Freigabe nach der letzten Aufgabe", () -> {
            Simulation sim = new Simulation(gasse(RoadClass.MAIN), quiet());
            cars(sim, 14, "ziel", 0, 3);
            cars(sim, 3, "parallel", 40, 4);
            Vehicle police = add(sim, VehicleType.POLICE, "polizei-a");
            Vehicle ambulance = add(sim, VehicleType.AMBULANCE, "rettung-a");
            Vehicle fire = add(sim, VehicleType.FIRE_ENGINE, "feuerwehr-a");
            Vehicle tow = add(sim, VehicleType.TOW_TRUCK, "betriebshof-a");
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "B-C", 380, Severity.SEVERE));
            Watch watch = new Watch();
            TrafficEvent accident = null;
            for (int t = 0; t < 900 && (accident == null || accident.isActive()); t++) {
                sim.step();
                watch.observe(sim);
                if (accident == null && !sim.events().all().isEmpty()) {
                    accident = firstOf(sim, EventType.ACCIDENT);
                }
            }
            Check.isTrue(accident != null && !accident.isActive(), "Unfall freigegeben");
            Mission mission = sim.emergency().mission(accident.id());
            TaskPlan tasks = accident.tasks();
            long alarm = mission.alarmTick();
            Check.isTrue(logContains(sim, "Alarmierung " + accident.id()), "Alarmierung protokolliert");
            long pol = mission.assignment(ServiceRole.POLICE).arrivalTick();
            long fw = mission.assignment(ServiceRole.FIRE).arrivalTick();
            long rtw = mission.assignment(ServiceRole.AMBULANCE).arrivalTick();
            long asd = mission.assignment(ServiceRole.TOW).arrivalTick();
            Check.isTrue(pol > alarm && fw > alarm && rtw > alarm && asd > alarm, "alle Einsatzarten angekommen");
            Check.equal(police.id(), mission.assignment(ServiceRole.POLICE).vehicleId(), "Polizei zugeteilt");
            Check.equal(pol, tasks.startOf(TaskKind.SECURE), "Absichern beginnt mit der Polizei");
            long secured = tasks.endOf(TaskKind.SECURE);
            Check.equal(pol + 45, secured, "Absichern 45 s");
            Check.equal(Math.max(secured, fw), tasks.startOf(TaskKind.RESCUE), "Bergen nach Absichern und Ankunft Feuerwehr");
            Check.equal(Math.max(secured, rtw), tasks.startOf(TaskKind.TREAT), "Versorgen nach Absichern und Ankunft Rettungswagen");
            long ready = Math.max(Math.max(tasks.endOf(TaskKind.RESCUE), tasks.endOf(TaskKind.TREAT)), asd);
            Check.equal(ready, tasks.startOf(TaskKind.CLEAR), "Räumen nach Bergen, Versorgen und Ankunft Abschlepper");
            Check.equal(tasks.endOf(TaskKind.CLEAR).longValue(), accident.endTick(), "Freigabe genau mit dem Ende der letzten Aufgabe");
            Check.equal(accident.endTick(), mission.releaseTick(), "Einsatzchronik: Freigabe");
            Check.isTrue(watch.gap, "Rettungsgasse sichtbar: linke Spur nach links, rechte Spur nach rechts versetzt");
            Check.isTrue(watch.passedAlongside, "Einsatzfahrzeug fährt seitlich an ausweichenden Fahrzeugen vorbei");
            Check.isTrue(watch.edge, "einspurige Hauptstraße: Ausweichen an den rechten Rand");
            Check.isFalse(watch.parallelYield, "parallele Straße (nicht auf dem Fahrweg) reagiert nicht");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Check.isTrue(logContains(sim, "erkannt über Martinshorn"), "Grund des Platzmachens sichtbar");
            sim.run(900);
            for (Vehicle e : List.of(police, ambulance, fire, tow)) {
                Check.equal(EmergencyStatus.FREE, e.emergencyStatus(), e.label() + " wieder frei");
                Check.equal(VehicleState.PARKED, e.state(), e.label() + " an der Wache");
                Check.equal(e.homePlaceId(), e.currentPlaceId(), e.label() + " am eigenen Standort");
            }
            Vehicle crashed = sim.vehicle(accident.vehicleIds().get(0));
            Check.equal(VehicleState.PARKED, crashed.state(), "Unfallfahrzeug überführt");
            Check.equal("betriebshof-a", crashed.currentPlaceId(), "Überführung endet mit dem Abschlepper am Betriebshof");
            Check.isTrue(logContains(sim, "Überführung " + crashed.label()), "Ende des Räumauftrags protokolliert");
            for (Vehicle v : sim.vehicles()) {
                Check.equal(0.0, v.lateralOffsetM(), v.label() + " wieder in der Spurmitte");
            }
            Check.equal(16L, sim.tripStatistics().completedTrips(), "alle übrigen Fahrten enden");
            SimulationSnapshot.Stats stats = sim.snapshot().stats();
            Check.equal(4L, stats.emergencyArrivals(), "Kennzahl Ankünfte");
            Check.isTrue(stats.averageResponseS() > 0, "mittlere Anfahrtszeit");
        });
        r.add("S11-Abnahme: fehlender Rettungswagen – genau die abhängige Arbeit bleibt offen und sichtbar", () -> {
            Simulation sim = new Simulation(gasse(RoadClass.MAIN), quiet());
            cars(sim, 3, "ziel", 0, 4);
            add(sim, VehicleType.POLICE, "polizei-a");
            add(sim, VehicleType.TOW_TRUCK, "betriebshof-a");
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "B-C", 300, Severity.MEDIUM));
            sim.run(400);
            TrafficEvent accident = firstOf(sim, EventType.ACCIDENT);
            TaskPlan tasks = accident.tasks();
            Check.isTrue(accident.isActive(), "Stelle bleibt gesperrt");
            Check.isTrue(tasks.endOf(TaskKind.SECURE) != null, "Absichern erledigt");
            Check.isTrue(tasks.startOf(TaskKind.TREAT) == null, "Versorgen offen");
            Check.isTrue(tasks.startOf(TaskKind.CLEAR) == null, "Räumen wartet auf Versorgen, obwohl der Abschlepper da ist");
            Check.contains(tasks.describe(), "Rettungswagen noch nicht vor Ort", "Aufgabenstand");
            Mission mission = sim.emergency().mission(accident.id());
            Check.equal("kein Rettungswagen im Bestand", mission.openReasons().get(ServiceRole.AMBULANCE), "sichtbarer Grund");
            SimulationSnapshot.EventView view = sim.snapshot().event(accident.id());
            Check.isTrue(view.missionLines().stream().anyMatch(l -> l.contains("offen – kein Rettungswagen im Bestand")),
                    "Ereignisdaten zeigen die Nichtverfügbarkeit");
            Check.isTrue(de.verkehrssimulation.ui.view.EventListPanel.lines(sim.snapshot(), null).get(0)
                    .contains("Rettungswagen: offen – kein Rettungswagen im Bestand"), "Ereignisliste der Oberfläche");
            Check.equal(1, sim.snapshot().stats().openRequests(), "Kennzahl offene Einsatzarten");
            Vehicle tow = sim.vehicles().stream().filter(v -> v.type() == VehicleType.TOW_TRUCK).findFirst().orElseThrow();
            Check.equal(EmergencyStatus.ON_SCENE, tow.emergencyStatus(), "Abschlepper bleibt gebunden");
            sim.submit(new SandboxCommands.AddVehicle(VehicleType.AMBULANCE, "rettung-a"));
            sim.run(600);
            Check.isFalse(accident.isActive(), "nach Eintreffen des Rettungswagens freigegeben");
            long rtw = mission.assignment(ServiceRole.AMBULANCE).arrivalTick();
            Check.equal(rtw, tasks.startOf(TaskKind.TREAT), "Versorgen beginnt mit der Ankunft");
            Check.equal(tasks.endOf(TaskKind.CLEAR).longValue(), accident.endTick(), "Freigabe nach der letzten Aufgabe");
            Check.isTrue(mission.timeline().stream().anyMatch(e -> e.text().contains("Rettungswagen offen: kein Rettungswagen im Bestand")),
                    "Chronik enthält die offene Einsatzart");
        });
        r.add("S11-Abnahme: wartende Einsätze nach Schwere und Eingang – der spätere schwere Unfall erhält die Polizei zuerst", () -> {
            Simulation sim = new Simulation(hub(), quiet());
            Vehicle c1 = add(sim, VehicleType.CAR, "start");
            sim.planTrip(c1.id(), "z1", 0, 0, "Test", List.of());
            Vehicle c2 = add(sim, VehicleType.CAR, "start");
            sim.planTrip(c2.id(), "z2", 6, 0, "Test", List.of());
            Vehicle c3 = add(sim, VehicleType.CAR, "start");
            sim.planTrip(c3.id(), "z3", 16, 0, "Test", List.of());
            add(sim, VehicleType.POLICE, "polizei-a");
            add(sim, VehicleType.AMBULANCE, "rettung-a");
            add(sim, VehicleType.AMBULANCE, "rettung-a");
            add(sim, VehicleType.FIRE_ENGINE, "feuerwehr-a");
            for (int i = 0; i < 3; i++) {
                add(sim, VehicleType.TOW_TRUCK, "betriebshof-a");
            }
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "H-N1", 100, Severity.LIGHT));
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "H-N2", 100, Severity.MEDIUM));
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "H-N3", 100, Severity.SEVERE));
            sim.run(1500);
            List<TrafficEvent> all = sim.events().all();
            Check.equal(3, all.size(), "drei Unfälle");
            Mission light = sim.emergency().mission(all.get(0).id());
            Mission medium = sim.emergency().mission(all.get(1).id());
            Mission severe = sim.emergency().mission(all.get(2).id());
            Check.equal(Severity.MEDIUM, medium.event().severity(), "zweiter Unfall mittel");
            Check.equal(Severity.SEVERE, severe.event().severity(), "dritter Unfall schwer");
            Check.isTrue(medium.alarmTick() < severe.alarmTick(), "mittlerer Unfall früher alarmiert");
            Check.isTrue(light.assignment(ServiceRole.POLICE).assignedTick() < medium.alarmTick(), "Polizei beim ersten Unfall gebunden");
            Check.isTrue(medium.timeline().stream().anyMatch(e -> e.text().contains("kein freier Polizeiwagen")), "Wartegrund mittel");
            Check.isTrue(severe.timeline().stream().anyMatch(e -> e.text().contains("kein freier Polizeiwagen")), "Wartegrund schwer");
            Check.isTrue(severe.assignment(ServiceRole.POLICE).assignedTick() < medium.assignment(ServiceRole.POLICE).assignedTick(),
                    "Schwere vor Eingang");
            for (TrafficEvent e : all) {
                Check.isFalse(e.isActive(), e.id() + " freigegeben");
            }
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("Einspurige Wohnstraße ohne Platz: Fahrzeug fährt zur nächsten Ausweichstelle, Einsatzfahrzeug überholt nicht", () -> {
            Simulation sim = new Simulation(gasse(RoadClass.RESIDENTIAL), quiet());
            cars(sim, 8, "ziel", 0, 4);
            add(sim, VehicleType.POLICE, "polizei-a");
            add(sim, VehicleType.AMBULANCE, "rettung-a");
            add(sim, VehicleType.FIRE_ENGINE, "feuerwehr-a");
            add(sim, VehicleType.TOW_TRUCK, "betriebshof-a");
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "B-C", 200, Severity.SEVERE));
            Watch watch = new Watch();
            for (int t = 0; t < 900; t++) {
                sim.step();
                watch.observe(sim);
            }
            Check.isTrue(watch.noRoomNote, "Hinweis „kein Platz zum Ausweichen“ sichtbar");
            Check.isFalse(watch.edge, "kein Ausweichen an den Rand der Wohnstraße");
            Check.isFalse(watch.emergencyAheadOfBlocker, "kein Überholen durch ein nicht ausweichendes Fahrzeug");
            Check.isFalse(firstOf(sim, EventType.ACCIDENT).isActive(), "Einsatz dennoch abgeschlossen");
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
        });
        r.add("Martinshorn aus: nur Sicht wirkt (Sandbox-Schalter); Einsatzfahrzeug bleibt ohne Sondersignal nach Rückkehr frei", () -> {
            Simulation sim = new Simulation(gasse(RoadClass.MAIN), quiet().withHearingRangeM(300));
            cars(sim, 6, "ziel", 0, 3);
            Vehicle police = add(sim, VehicleType.POLICE, "polizei-a");
            add(sim, VehicleType.TOW_TRUCK, "betriebshof-a");
            sim.submit(new SandboxCommands.SetHorn(police.id(), false));
            sim.submit(new SandboxCommands.SetHorn(police.id() + 1, false));
            sim.scheduleEvent(new PlannedEvent.AccidentOnRoad(0, "B-C", 380, Severity.LIGHT));
            sim.run(600);
            Check.isFalse(police.hornActive(), "Horn aus");
            Check.isTrue(logContains(sim, "Blaulicht (Horn aus)") || logContains(sim, "rückt zu"), "Ausrücken protokolliert");
            Check.isFalse(logContains(sim, "erkannt über Martinshorn"), "niemand reagiert auf ein ausgeschaltetes Horn");
            Check.isFalse(firstOf(sim, EventType.ACCIDENT).isActive(), "Einsatz abgeschlossen");
        });
    }

    private static EventManager.Spec spec(EventType type, Severity severity) {
        return new EventManager.Spec(type, EventCause.MANUAL, severity, "Test", "A-B", null, null, -1,
                EndCondition.TASKS_COMPLETE, "Test", List.of());
    }
}
