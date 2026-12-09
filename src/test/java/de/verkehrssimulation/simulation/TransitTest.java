package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.transit.PassengerExchange;
import de.verkehrssimulation.transit.StopEvent;
import de.verkehrssimulation.transit.TransitTrip;
import de.verkehrssimulation.transit.TripStatus;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.List;

/**
 * S12: Linienbetrieb von Bus und Straßenbahn – Fahrgastwechsel, Haltezeiten, Umlauf, Verspätung,
 * unbediente Fahrten und Linienunterbrechung.
 */
public final class TransitTest {

    private TransitTest() {
    }

    /** Linienring mit {@code buses} Bussen am Endpunkt, ohne weiteren Verkehr. */
    static Simulation ring(long headwayS, int buses, List<PlannedEvent> events) {
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (int i = 0; i < buses; i++) {
            spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.BUS, "endstelle"));
        }
        return new Scenario("linienring-test", "Linienring", "Test", SampleMaps.busLoop(headwayS),
                SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withRandomAccidents(false),
                DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(), events, List.of(), WalkingSetup.none()).createSimulation();
    }

    /** Alle bekannten Fahrten einer Linie (abgeschlossene, unbediente und laufende). */
    static List<TransitTrip> trips(Simulation sim, String lineId) {
        List<TransitTrip> list = new ArrayList<>(sim.transit().line(lineId).recent);
        for (TransitService.Run run : List.copyOf(runs(sim))) {
            if (run.state.line.id().equals(lineId) && run.current != null && !list.contains(run.current)) {
                list.add(run.current);
            }
        }
        return list;
    }

    private static List<TransitService.Run> runs(Simulation sim) {
        List<TransitService.Run> list = new ArrayList<>();
        for (Vehicle v : sim.vehicles()) {
            TransitService.Run run = sim.transit().run(v.id());
            if (run != null) {
                list.add(run);
            }
        }
        return list;
    }

    private static boolean logContains(Simulation sim, String text) {
        return sim.logEntries().stream().anyMatch(e -> e.message().contains(text));
    }

    public static void register(TestRegistry r) {
        r.add("Fahrgastwechsel: 56/60 an Bord, 8 aus, 20 warten → 12 ein, 8 bleiben, 60 an Bord, 40 s", () -> {
            PassengerExchange.Result ex = PassengerExchange.exchange(AccessClass.BUS, 56, 8, 20, 60);
            Check.equal(8, ex.alighting(), "zuerst aussteigen");
            Check.equal(12, ex.boarding(), "nur bis zur freien Kapazität einsteigen");
            Check.equal(8, ex.stillWaiting(), "übrige warten weiter");
            Check.equal(8, ex.leftBehind(), "zurückgelassen");
            Check.equal(60, ex.onBoardAfter(), "60 Fahrgäste fahren zum nächsten Halt");
            Check.equal(40L, ex.dwellS(), "Bus: 8 + 8 + 2 × 12 = 40 s");
            Check.equal(18L, PassengerExchange.exchange(AccessClass.TRAM, 30, 5, 6, 120).dwellS(), "Straßenbahn: 12 + ⌈11/2⌉ = 18 s");
            Check.equal(16L, PassengerExchange.dwellSeconds(AccessClass.TRAM, 4, 4), "Straßenbahn: 12 + ⌈8/2⌉ = 16 s");
            Check.equal(8L, PassengerExchange.dwellSeconds(AccessClass.BUS, 0, 0), "leerer Halt: Grundzeit");
            Check.equal(37, PassengerExchange.alighting(37, 0.25, true), "am Linienende steigen alle aus");
            Check.equal(9, PassengerExchange.alighting(37, 0.25, false), "Anteil abgerundet");
            Check.equal(56, PassengerExchange.exchange(AccessClass.BUS, 56, 57, 0, 60).alighting(),
                    "aussteigen kann nur, wer tatsächlich an Bord ist");
            Check.throwsException(IllegalArgumentException.class, () -> PassengerExchange.exchange(AccessClass.BUS, 61, 0, 0, 60),
                    "mehr Fahrgäste als Plätze");
        });

        r.add("Ring: Bus bedient alle Halte in Reihenfolge, am Endpunkt steigen alle aus, Summen bleiben erhalten", () -> {
            Simulation sim = ring(600, 1, List.of());
            sim.run(420);
            TransitService.LineState st = sim.transit().line("R");
            Check.equal(1L, st.completed, "erste Fahrt abgeschlossen");
            TransitTrip trip = st.recent.get(0);
            Check.equal(TripStatus.COMPLETED, trip.status(), "Status");
            Check.equal(List.of("s-nord", "s-ost", "s-sued"), trip.events().stream().map(StopEvent::stopId).toList(),
                    "Halte in Fahrtreihenfolge");
            Check.equal(0, sim.transit().run(1).onBoard, "am Linienende alle ausgestiegen");
            Check.equal(0, st.waiting.get("s-sued"), "Halt Süd ohne Zulauf: niemand wartet");
            SimulationSnapshot.LineView view = sim.snapshot().transit().line("R");
            Check.isTrue(view.balanced(), "Zulauf = Wartende + Eingestiegene; Eingestiegene = Ausgestiegene + an Bord: " + view);
            Check.isTrue(view.generatedPassengers() > 0 && view.alighted() == view.boarded(), "alle Fahrgäste ausgestiegen");
            Check.contains(sim.snapshot().vehicles().get(0).serviceText(), "Buslinie R", "Detailtext des Busses");
        });

        r.add("Frühe Ankunft: Abfahrt frühestens zur Sollzeit und nach dem Fahrgastwechsel", () -> {
            Simulation sim = ring(600, 1, List.of());
            sim.run(420);
            TransitTrip trip = sim.transit().line("R").recent.get(0);
            boolean early = false;
            for (StopEvent e : trip.events()) {
                Check.isTrue(e.actualDeparture() >= e.plannedDeparture(), "nicht vor der Sollabfahrt: " + e);
                Check.isTrue(e.actualDeparture() >= e.actualArrival() + e.exchange().dwellS(), "nicht vor Ende des Wechsels: " + e);
                early |= e.arrivalDeviationS() < 0;
            }
            Check.isTrue(early, "mindestens ein Halt wird ohne Verkehr früher erreicht");
            Check.isTrue(trip.events().stream().anyMatch(e -> e.arrivalDeviationS() < 0 && e.departureDeviationS() == 0),
                    "zu früh angekommen und pünktlich abgefahren");
        });

        r.add("Voller Bus lässt Fahrgäste an der Haltestelle zurück", () -> {
            Simulation sim = ring(600, 1, List.of());
            sim.run(35); // Bus ist abgefahren (Sollabfahrt 30 s)
            Check.equal(TripStatus.RUNNING, sim.transit().run(1).current.status(), "Fahrt läuft");
            sim.transit().setWaiting("R", "s-nord", 70);
            sim.run(250); // 60 Einsteiger: Haltezeit 8 + 2 × 60 = 128 s
            StopEvent nord = sim.transit().run(1).current.events().get(0);
            Check.equal("s-nord", nord.stopId(), "erster Halt");
            Check.equal(60, nord.exchange().onBoardAfter(), "Bus voll");
            Check.isTrue(nord.exchange().leftBehind() >= 10, "mindestens zehn bleiben zurück: " + nord.exchange());
            Check.isTrue(sim.transit().line("R").leftBehind >= 10, "Zähler Zurückgelassene");
            Check.isTrue(logContains(sim, "voll (60/60)"), "Protokoll nennt den vollen Bus");
            Check.isTrue(sim.transit().line("R").waiting.get("s-nord") >= 10, "Personen warten weiter an Nord");
            Check.isTrue(sim.snapshot().transit().line("R").balanced(), "Summen erhalten");
        });

        r.add("Zu knapper Takt: Fahrplanprüfung warnt, verspäteter Bus wird nicht verdoppelt", () -> {
            Simulation sim = ring(120, 1, List.of());
            Check.contains(sim.transit().line("R") == null ? "" : sim.transit().line("R").check, "", "vor dem Start noch nicht geprüft");
            sim.run(1200);
            TransitService.LineState st = sim.transit().line("R");
            Check.contains(st.check, "vorhanden 1", "Bestandsprüfung nennt fehlende Fahrzeuge");
            Check.isTrue(st.required > 1, "mehr als ein Bus nötig");
            Check.equal(1L, sim.vehicles().stream().filter(v -> v.type() == VehicleType.BUS).count(), "kein zweiter Bus erzeugt");
            List<TransitTrip> trips = trips(sim, "R");
            Check.isTrue(trips.stream().anyMatch(t -> t.reason().contains("noch auf Fahrt")), "Verspätung mit Grund: " + trips);
            Check.isTrue(trips.stream().anyMatch(t -> t.status() != TripStatus.PLANNED && t.departureDeviationS() > 60),
                    "spätere Fahrten beginnen deutlich nach der Sollzeit");
            Check.equal(0L, st.unserved, "verspätet, aber nicht unbedient");
            Check.isTrue(logContains(sim, "kein zusätzliches Fahrzeug"), "Protokoll");
        });

        r.add("Fahrten ohne Bus oder mit ausgefallenem Bus bleiben mit Grund unbedient", () -> {
            Simulation none = ring(600, 0, List.of());
            none.run(10);
            TransitService.LineState st = none.transit().line("R");
            Check.contains(st.check, "kein Bus am Endpunkt", "Fahrplanprüfung");
            Check.isTrue(st.unserved >= 1, "Fahrten unbedient");
            Check.equal("kein Bus im Bestand", st.recent.get(0).reason(), "Grund");
            Simulation broken = ring(600, 1, List.of(new PlannedEvent.Breakdown(60, 1)));
            broken.run(700);
            List<TransitTrip> trips = trips(broken, "R");
            Check.isTrue(trips.stream().anyMatch(t -> t.status() == TripStatus.UNSERVED && t.reason().contains("Fahrt abgebrochen")),
                    "laufende Fahrt abgebrochen: " + trips);
            Check.isTrue(trips.stream().anyMatch(t -> t.status() == TripStatus.UNSERVED && t.reason().contains("außer Betrieb")),
                    "nächste Fahrt mangels Fahrzeug unbedient: " + trips);
            Check.isTrue(broken.snapshot().stats().transitTripsUnserved() >= 2, "Kennzahl");
        });

        r.add("Sperrung auf der Linie: Bus wartet auf seiner festen Linie und meldet eine Linienunterbrechung", () -> {
            Simulation sim = ring(600, 1, List.of(new PlannedEvent.Closure(40, "N2-N3", 200)));
            sim.run(200);
            Vehicle bus = sim.vehicle(1);
            Check.equal(List.of("N1-N2", "N2-N3", "N3-N4", "N4-N1"), bus.route().roadIds(), "keine Umleitung");
            Check.isTrue(logContains(sim, "Linienunterbrechung"), "Meldung im Protokoll");
            Check.isTrue(sim.transit().run(1).current.notes().stream().anyMatch(n -> n.startsWith("Linienunterbrechung")),
                    "Vermerk an der Fahrt");
            sim.run(400);
            TransitTrip trip = sim.transit().line("R").recent.get(0);
            Check.equal(TripStatus.COMPLETED, trip.status(), "nach Ende der Sperrung abgeschlossen");
            Check.isTrue(trip.endDeviationS() > 60, "deutlich verspätet am Endpunkt: " + trip.endDeviationS());
        });

        r.add("S12-Abnahme: Bus und Straßenbahn bedienen ihre Linien in der Referenzstadt", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
            sim.run(2000);
            SimulationSnapshot.TransitView view = sim.snapshot().transit();
            SimulationSnapshot.LineView bus = view.line("1");
            SimulationSnapshot.LineView tram = view.line("T");
            Check.equal(2, bus.vehicleIds().size(), "Standardflotte: zwei Busse am Busbahnhof");
            Check.equal(1, tram.vehicleIds().size(), "eine Straßenbahn am Depot");
            Check.isTrue(bus.completedTrips() >= 3, "Buslinie fährt: " + bus.completedTrips());
            Check.isTrue(tram.completedTrips() >= 2, "Straßenbahn fährt: " + tram.completedTrips());
            Check.isTrue(bus.balanced() && tram.balanced(), "Summen erhalten");
            for (TransitTrip t : sim.transit().line("T").recent) {
                if (t.status() == TripStatus.COMPLETED) {
                    Check.equal(List.of("t-parkstrasse-ost", "t-wendeschleife", "t-parkstrasse-west"),
                            t.events().stream().map(StopEvent::stopId).toList(), "Straßenbahn über die Wendeschleife");
                }
            }
            Check.isTrue(sim.transit().line("1").recent.stream().filter(t -> t.status() == TripStatus.COMPLETED)
                    .allMatch(t -> t.events().size() == 3), "jede Busfahrt bedient drei Halte");
            Check.isTrue(logContains(sim, "Linienunterbrechung"), "Sperrung A4–C2 unterbricht die Buslinie");
            Check.equal(0L, sim.snapshot().stats().transitTripsUnserved(), "keine unbediente Fahrt");
            Check.isTrue(view.stops().stream().anyMatch(s -> s.id().equals("h-zentrum") && s.signPosition() != null),
                    "Haltestellen in der Ansicht");
        });
    }
}
