package de.verkehrssimulation.simulation;

import de.verkehrssimulation.editor.CurveGeometry;
import de.verkehrssimulation.editor.EditSession;
import de.verkehrssimulation.editor.MapDraft;
import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.Mission;
import de.verkehrssimulation.events.ServiceRole;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Lane;
import de.verkehrssimulation.map.MapValidationException;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.ReferenceCityMap;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * S13: Karteneditor – Kurven, Prüfpfad, Löschvorschau mit Abbruch, Übernahme an der Schrittgrenze,
 * Einsatzbindung, ausstehende Befehle, Spurentfernung und „nur in Pause“.
 */
public final class MapEditTest {

    private MapEditTest() {
    }

    /** Fingerabdruck des veränderlichen Zustands: Fahrzeuge, Reservierungen, Revision. */
    static String fingerprint(Simulation sim) {
        StringBuilder sb = new StringBuilder("rev " + sim.network().revision() + "\n");
        for (Vehicle v : sim.vehicles()) {
            sb.append(v.label()).append(' ').append(v.state()).append(' ').append(v.segmentId()).append(' ')
                    .append(v.frontPositionM()).append(' ').append(v.route() == null ? "-" : v.route().roadIds())
                    .append(' ').append(sim.parking().placesOf(v.id())).append('\n');
        }
        sb.append(sim.snapshot().reservations()).append('\n');
        sb.append(sim.network().roads().keySet());
        return sb.toString();
    }

    /** Alle Verweise des Zustands lösen sich in der aktuellen Karte auf. */
    static void checkResolvable(Simulation sim) {
        RoadNetwork n = sim.network();
        for (Vehicle v : sim.vehicles()) {
            if (v.segmentId() != null) {
                Check.isTrue(n.segment(v.segmentId()) != null, v.label() + " auf unbekanntem Stück");
            }
            if (v.route() != null && v.state() == VehicleState.DRIVING) {
                for (String r : v.route().roadIds().subList(v.routeIndex(), v.route().size())) {
                    Check.isTrue(n.hasRoad(r), v.label() + ": Route enthält entfernte Straße " + r);
                }
            }
            for (String place : sim.parking().placesOf(v.id())) {
                Check.isTrue(n.places().containsKey(place), "Reservierung an entferntem Ort " + place);
            }
            if (v.currentPlaceId() != null) {
                Check.isTrue(n.places().containsKey(v.currentPlaceId()), v.label() + " an entferntem Ort");
            }
        }
        for (String movement : sim.snapshot().reservations().keySet()) {
            Check.isTrue(n.movements().containsKey(movement), "Reservierung auf entfernter Fahrbeziehung " + movement);
        }
        for (SimulationSnapshot.LineView l : sim.snapshot().transit().lines()) {
            Check.isTrue(n.lines().containsKey(l.id()), "Linie " + l.id() + " nicht in der Karte");
        }
    }

    public static void register(TestRegistry r) {
        r.add("Kurve: Länge entlang des Bogens, Gegenrichtung gespiegelt, Spuren beidseitig versetzt, Verbindungen erzeugt", () -> {
            MapDraft d = MapDraft.of(SampleMaps.starterCrossing());
            String x = d.addNode(MapDraft.snap(new Vec2(321, -42), true), IntersectionControl.NONE);
            Check.equal("K1", x, "erste freie Knoten-ID");
            Check.near(-40.0, d.preview().intersection(x).position().y(), 1e-9, "auf 5 m eingerastet");
            List<String> ids = d.addStreet(new MapDraft.Street("O", x, RoadClass.RESIDENTIAL, 1, 1, new Vec2(420, 120), null));
            Check.equal(List.of("O-K1", "K1-O"), ids, "beide Richtungen");
            RoadNetwork n = d.preview();
            Road there = n.road("O-K1");
            Road back = n.road("K1-O");
            Check.isTrue(there.centerline().points().size() > 10, "abgetastete Kurve");
            double chord = n.intersection("O").position().distanceTo(n.intersection(x).position());
            Check.isTrue(there.lengthM() > chord + 10, "Bogenlänge größer als Sehne");
            Check.near(CurveGeometry.length(there.centerline().points()), there.lengthM(), 1e-9, "Länge aus der Geometrie");
            Check.equal(CurveGeometry.reversed(there.centerline().points()), back.centerline().points(), "Gegenrichtung gespiegelt");
            Check.equal("K1-O", there.oppositeRoadId().orElse(""), "als Gegenrichtung erkannt");
            Lane a = there.lane(0);
            Lane b = back.lane(0);
            double s = a.lengthM() / 2;
            Vec2 pa = a.geometry().pointAt(s);
            double[] onCenter = there.centerline().project(pa);
            Check.near(a.widthM() / 2, onCenter[0], 0.05, "Spur 0 halb Spurbreite neben der Mittellinie");
            Vec2 pb = b.geometry().pointAt(b.lengthM() - s);
            Check.isTrue(pa.distanceTo(pb) > a.widthM() * 0.9, "Gegenrichtung auf der anderen Seite");
            Check.isTrue(!n.movementsBetween("K-O", "O-K1").isEmpty() && !n.movementsBetween("K1-O", "O-K").isEmpty(),
                    "Fahrbeziehungen am bisherigen Endknoten O");
            Check.equal(2, n.revision(), "Entwurf trägt Revision Basis + 1");
            Check.contains(d.changes().get(1), "Kurve O → K1", "Änderung in Klartext");
        });

        r.add("S13-Abnahme: in Pause eine Kurve bauen und übernehmen – ein Fahrzeug fährt sie zum neuen Ziel", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            sim.run(60);
            EditSession session = new EditSession(sim.network());
            session.setTool(EditSession.Tool.CURVE);
            session.setRoadClass(RoadClass.COLLECTOR);
            Check.isFalse(session.click(new Vec2(320, 120), "O", null).error(), "Start O");
            Check.isFalse(session.click(new Vec2(420, 118), null, null).error(), "Kontrollpunkt");
            EditSession.Feedback f = session.click(new Vec2(322, -38), null, null);
            Check.isFalse(f.error(), f.text());
            Check.contains(f.text(), "Kurve O → K1", "Rückmeldung");
            Check.isTrue(session.pendingPreview(new Vec2(0, 0)) == null, "Verbindung abgeschlossen");
            session.setTool(EditSession.Tool.PLACE);
            session.setPlace(PlaceKind.DESTINATION, "Neues Ziel", 0);
            Check.isFalse(session.click(new Vec2(330, -50), "K1", null).error(), "Ziel gesetzt");
            String before = fingerprint(sim);
            MapChange.Impact impact = sim.previewMapChange(session.draft().build());
            Check.isFalse(impact.blocked(), "keine Hindernisse: " + impact.blocking());
            Check.equal(before, fingerprint(sim), "Vorschau verändert nichts");
            sim.applyMapChange(session.draft().build());
            Check.equal(2, sim.network().revision(), "neue Revision");
            Check.equal(2, sim.snapshot().network().revision(), "Schnappschuss mit neuer Revision");
            checkResolvable(sim);
            Vehicle parked = sim.vehicles().stream().filter(v -> v.state() == VehicleState.PARKED).findFirst().orElseThrow();
            sim.assignManualDestination(parked.id(), "ort-1");
            boolean onCurve = false;
            for (int t = 0; t < 400 && !"ort-1".equals(sim.vehicle(parked.id()).currentPlaceId()); t++) {
                sim.step();
                onCurve |= "O-K1-0".equals(sim.vehicle(parked.id()).segmentId());
            }
            Check.isTrue(onCurve, "Fahrzeug fährt über die neue Kurve");
            Check.equal("ort-1", sim.vehicle(parked.id()).currentPlaceId(), parked.label() + " am neuen Ziel angekommen");
        });

        r.add("Ungültige Bearbeitungen werden mit Stelle gemeldet; der letzte gültige Entwurf bleibt erhalten", () -> {
            MapDraft d = MapDraft.of(SampleMaps.starterCrossing());
            String k1 = d.addNode(new Vec2(400, 120), IntersectionControl.NONE);
            int changes = d.changes().size();
            RoadNetwork valid = d.preview();
            MapValidationException same = Check.throwsException(MapValidationException.class,
                    () -> d.addStreet(new MapDraft.Street("K", "K", RoadClass.RESIDENTIAL, 1, 1, null, null)), "gleicher Knoten");
            Check.contains(same.getMessage(), "Start- und Endknoten sind identisch", "Meldung");
            Check.equal("K-K", MapDraft.objectAt(d.attemptedSource(), same.problems().get(0).path()), "betroffenes Objekt");
            String twin = d.addNode(new Vec2(400, 120), IntersectionControl.NONE);
            MapValidationException zero = Check.throwsException(MapValidationException.class,
                    () -> d.addStreet(new MapDraft.Street(k1, twin, RoadClass.RESIDENTIAL, 1, 1, null, null)), "Länge null");
            Check.contains(zero.getMessage(), "Länge null", "Meldung Länge null");
            MapValidationException missing = Check.throwsException(MapValidationException.class,
                    () -> d.addStreet(new MapDraft.Street("K", "QQ", RoadClass.RESIDENTIAL, 1, 1, null, null)), "fehlender Knoten");
            Check.contains(missing.getMessage(), "fehlende Referenz", "Meldung fehlender Knoten");
            MapValidationException orphan = Check.throwsException(MapValidationException.class,
                    () -> d.addPlace("X", PlaceKind.HOME, "QQ", new Vec2(0, 0), 0), "verwaistes Ziel");
            Check.contains(orphan.getMessage(), "verwaistes Ziel", "Meldung verwaistes Ziel");
            MapValidationException lanes = Check.throwsException(MapValidationException.class,
                    () -> d.addStreet(new MapDraft.Street("K", k1, RoadClass.RESIDENTIAL, 0, 1, null, null)), "keine Spur vorwärts");
            Check.contains(lanes.getMessage(), "Spuren je Richtung", "Meldung Richtung");
            Check.equal(changes + 1, d.changes().size(), "nur der zweite Knoten kam hinzu");
            Check.equal(valid.roads().keySet(), d.preview().roads().keySet(), "Straßen des letzten gültigen Stands unverändert");
            RoadNetwork city = ReferenceCityMap.build();
            MapDraft c = MapDraft.of(city);
            MapDraft.Removal tram = c.removeRoads(List.of("GO-GK"));
            Check.equal(List.of("T"), tram.lines(), "Gleisunterbrechung: Linie T ausdrücklich mit entfernt");
            Check.isFalse(c.preview().lines().containsKey("T"), "Linie nicht mehr im Entwurf");
            EditSession s = new EditSession(SampleMaps.starterCrossing());
            EditSession.Feedback f = s.click(new Vec2(160, 120), "K", null);
            Check.isFalse(f.error(), "Start");
            f = s.click(new Vec2(160, 120), "K", null);
            Check.isTrue(f.error(), "Fehler gemeldet");
            Check.equal("K-K", f.objectId(), "Meldung am betroffenen Objekt");
            Check.equal(1, s.draft().preview().revision(), "Entwurf unverändert");
        });

        r.add("S13-Abnahme: Löschvorschau (Lkw auf der Straße, Buslinie, reservierter Parkplatz) – Abbrechen lässt alles gleich", () -> {
            List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
            spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.BUS, ReferenceCityMap.BUS_TERMINUS));
            spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.BUS, ReferenceCityMap.BUS_TERMINUS));
            spawns.add(new Scenario.VehicleSpawn(VehicleType.TRUCK, DrivingProfile.REGULAR, "betriebshof", "markt-zentrum", 0,
                    List.of("S1-RS", "RS-RO", "RO-RN", "RN-RW", "RW-A4", "A4-C2", "C2-Z"), "Lieferung"));
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "wohnhof-lindenstrasse", "markt-zentrum", 0,
                    List.of(), "Einkauf"));
            Simulation sim = new Scenario("loeschtest", "Löschtest", "Test", ReferenceCityMap.build(),
                    SimulationConfig.defaults().withRandomAccidents(false), DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(),
                    List.of(), List.of(), WalkingSetup.none()).createSimulation();
            Vehicle truck = sim.vehicle(3);
            Vehicle car = sim.vehicle(4);
            for (int t = 0; t < 300 && !"C2-Z-0".equals(truck.segmentId()); t++) {
                sim.step();
            }
            Check.equal("C2-Z-0", truck.segmentId(), "Lkw fährt auf C2-Z");
            Check.equal(List.of("markt-zentrum"), sim.parking().placesOf(car.id()), "Pkw hat am Markt reserviert");
            long cancelledBefore = sim.snapshot().stats().cancelledTrips();
            String before = fingerprint(sim);
            MapDraft d = MapDraft.of(sim.network());
            MapDraft.Removal removal = d.removeRoads(List.of("C2-Z"));
            Check.equal(List.of("1"), removal.lines(), "Buslinie 1 wird ausdrücklich mit entfernt");
            Check.isTrue(removal.stops().contains("h-markt"), "Haltestelle Markt mit entfernt");
            MapChange.Impact impact = sim.previewMapChange(d.build());
            Check.isFalse(impact.blocked(), "Übernahme möglich: " + impact.blocking());
            Check.isTrue(impact.removedVehicleIds().contains(truck.id()), "Lkw wird entfernt");
            Check.contains(String.join("\n", impact.describe()), "V3 (Lkw) auf C2-Z-0", "Dialog nennt den Lkw");
            Check.contains(String.join("\n", impact.describe()), "Buslinie 1 entfällt", "Dialog nennt die Linie");
            // Abbruch: Vorschau hat nichts verändert
            Check.equal(before, fingerprint(sim), "nach Abbruch: Karte, Fahrzeuge und Reservierungen unverändert");
            Check.equal(1, sim.network().revision(), "Revision unverändert");
            // Bestätigung
            sim.submit(new SandboxCommands.CloseRoad("C2-Z"));
            MapChange.Impact applied = sim.applyMapChange(d.build());
            Check.contains(String.join("\n", applied.other()), "ausstehende(r) Befehl(e)", "ausstehender Befehl wird genannt");
            Check.equal(2, sim.snapshot().network().revision(), "neue Revision im Schnappschuss");
            Check.isTrue(sim.vehicleOrNull(truck.id()) == null, "Lkw entfernt");
            Check.equal(cancelledBefore + 1, sim.snapshot().stats().cancelledTrips(), "Fahrt abgebrochen, keine Ankunft");
            Check.isTrue(sim.snapshot().transit().line("1") == null, "Linie entfernt");
            if (sim.vehicleOrNull(car.id()) != null) {
                Check.equal(List.of("markt-zentrum"), sim.parking().placesOf(car.id()), "Reservierung des Pkw bleibt bestehen");
            }
            checkResolvable(sim);
            sim.step();
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("abgewiesen") && e.message().contains("C2-Z")),
                    "Befehl für die alte Revision neu geprüft und abgewiesen");
            sim.run(400);
            checkResolvable(sim);
            Check.equal(0L, sim.snapshot().stats().collisionAccidents(), "keine Kollision nach der Änderung");
        });

        r.add("Gebundenes Einsatzfahrzeug mit der Straße entfernt: Einsatz bleibt, Aufgabe wartet, neue Zuteilung wird versucht", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.CITY_EMERGENCY_ID).createSimulation();
            Vehicle police = null;
            for (int t = 0; t < 400 && police == null; t++) {
                sim.step();
                for (Vehicle v : sim.vehicles()) {
                    if (v.type() == VehicleType.POLICE && "B3-B2-0".equals(v.segmentId())) {
                        police = v;
                    }
                }
            }
            Check.isTrue(police != null, "Polizei auf B3-B2");
            MapDraft d = MapDraft.of(sim.network());
            d.removeRoads(List.of("B3-B2"));
            MapChange.Impact impact = sim.applyMapChange(d.build());
            Check.isFalse(impact.blocked(), "übernommen: " + impact.blocking());
            Check.contains(String.join("\n", impact.missions()), "Polizei " + police.label() + " entfällt", "Vorschau nennt den Einsatz");
            Check.isTrue(sim.vehicleOrNull(police.id()) == null, "Polizei entfernt");
            Mission m = sim.emergency().activeMissions().stream().filter(x -> !x.released()).findFirst().orElseThrow();
            Check.isTrue(m.unassignedRoles().contains(ServiceRole.POLICE), "Polizei wieder offen");
            Check.isTrue(m.timeline().stream().anyMatch(e -> e.text().contains("Bindung Polizei")), "Chronik nennt die gelöste Bindung");
            sim.run(2);
            Check.contains(String.valueOf(m.openReasons().get(ServiceRole.POLICE)), "kein Polizeiwagen im Bestand", "neue Zuteilung versucht");
            for (Vehicle v : sim.vehicles()) {
                if (v.route() != null && v.state() == VehicleState.DRIVING) {
                    Check.isFalse(v.route().roadIds().subList(v.routeIndex(), v.route().size()).contains("B3-B2"), v.label() + " umgeplant");
                }
            }
            sim.run(300);
            checkResolvable(sim);
        });

        r.add("Spur entfernen: nur Fahrzeuge auf der entfallenden Spur werden entfernt, Nachbarspur bleibt", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            Map<String, Vehicle> onLanes = new TreeMap<>();
            for (int t = 0; t < 900 && !(onLanes.containsKey("A3-A4-1")); t++) {
                sim.step();
                onLanes.clear();
                for (Vehicle v : sim.vehicles()) {
                    if (v.segmentId() != null && v.segmentId().startsWith("A3-A4-")) {
                        onLanes.put(v.segmentId(), v);
                    }
                }
            }
            Check.isTrue(onLanes.containsKey("A3-A4-1"), "Fahrzeug auf der linken Spur");
            MapDraft d = MapDraft.of(sim.network());
            d.setLaneCount("A3-A4", 1);
            MapChange.Impact impact = sim.applyMapChange(d.build());
            Check.isFalse(impact.blocked(), "übernommen: " + impact.blocking());
            Check.isTrue(sim.vehicleOrNull(onLanes.get("A3-A4-1").id()) == null, "Fahrzeug der linken Spur entfernt");
            if (onLanes.containsKey("A3-A4-0")) {
                Check.isTrue(sim.vehicleOrNull(onLanes.get("A3-A4-0").id()) != null, "Fahrzeug der rechten Spur bleibt");
            }
            Check.equal(1, sim.network().road("A3-A4").lanes().size(), "eine Spur");
            sim.run(200);
            checkResolvable(sim);
            Check.equal(0L, sim.snapshot().stats().collisionAccidents(), "keine Kollision");
        });

        r.add("Kartenänderung nur in Pause; ein veralteter Entwurf wird abgewiesen", () -> {
            de.verkehrssimulation.ui.controller.SimulationController c =
                    new de.verkehrssimulation.ui.controller.SimulationController(ScenarioLibrary.starter());
            try {
                MapDraft d = MapDraft.of(c.snapshot().network());
                d.addNode(new Vec2(400, 0), IntersectionControl.NONE);
                RoadNetwork candidate = d.build();
                c.start();
                IllegalStateException ex = Check.throwsException(IllegalStateException.class, () -> c.applyMapChange(candidate),
                        "während des Laufs");
                Check.contains(ex.getMessage(), "nur in Pause", "Meldung");
                c.pause();
                MapChange.Impact ok = c.applyMapChange(candidate);
                Check.isFalse(ok.blocked(), "in Pause übernommen");
                MapChange.Impact stale = c.applyMapChange(candidate);
                Check.isTrue(stale.blocked(), "derselbe Entwurf ein zweites Mal");
                Check.contains(String.join(" ", stale.blocking()), "Revision", "Grund nennt die Revision");
                Check.equal(2, c.snapshot().network().revision(), "nur einmal übernommen");
            } finally {
                c.shutdown();
            }
        });
    }
}
