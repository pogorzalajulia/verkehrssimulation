package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.Vehicle;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** S05: Flottenmischung, Standorte, Fahrtenplan, manuelle Ziele, Tagesabläufe. */
public final class FleetAndTripsTest {

    private FleetAndTripsTest() {
    }

    private static Map<VehicleType, Integer> oneEach() {
        return FleetConfig.reference().emergencyCounts();
    }

    private static List<String> planSignature(Simulation sim) {
        List<String> list = new ArrayList<>();
        for (TripSchedule.Entry e : sim.tripSchedule().all()) {
            list.add(e.vehicleId() + ">" + e.destinationPlaceId() + "@" + e.earliestDepartureTick() + "+" + e.stayAfterArrivalS() + ":" + e.purpose());
        }
        return list;
    }

    private static Map<VehicleType, Integer> countTypes(Simulation sim) {
        Map<VehicleType, Integer> counts = new EnumMap<>(VehicleType.class);
        for (Vehicle v : sim.vehicles()) {
            counts.merge(v.type(), 1, Integer::sum);
        }
        return counts;
    }

    public static void register(TestRegistry r) {
        r.add("Mischung für 30: 15 Pkw, 3 Lkw, 2 Motorräder, 2 Busse, 1 Straßenbahn, 3 Fahrräder + 4 Einsatz", () -> {
            Map<VehicleType, Integer> c = FleetComposer.composition(30, oneEach());
            Check.equal(15, c.get(VehicleType.CAR), "Pkw");
            Check.equal(3, c.get(VehicleType.TRUCK), "Lkw");
            Check.equal(2, c.get(VehicleType.MOTORCYCLE), "Motorrad");
            Check.equal(2, c.get(VehicleType.BUS), "Bus");
            Check.equal(1, c.get(VehicleType.TRAM), "Straßenbahn");
            Check.equal(3, c.get(VehicleType.BICYCLE), "Fahrrad");
            for (VehicleType t : FleetComposer.EMERGENCY_ORDER) {
                Check.equal(1, c.get(t), t.label());
            }
        });
        r.add("Mischung für 15 und 50: Summe exakt, Reste nach Größe und Typreihenfolge", () -> {
            Map<VehicleType, Integer> c15 = FleetComposer.composition(15, oneEach());
            Check.equal(15, c15.values().stream().mapToInt(Integer::intValue).sum(), "Summe 15");
            Check.equal(List.of(6, 1, 1, 1, 1, 1), FleetComposer.REGULAR_ORDER.stream().map(c15::get).toList(), "Verteilung 15");
            Map<VehicleType, Integer> c50 = FleetComposer.composition(50, oneEach());
            Check.equal(50, c50.values().stream().mapToInt(Integer::intValue).sum(), "Summe 50");
            Check.equal(List.of(27, 5, 4, 3, 2, 5), FleetComposer.REGULAR_ORDER.stream().map(c50::get).toList(), "Verteilung 50");
        });
        r.add("Einsatzkontingent = alle Plätze; mehr Einsatzfahrzeuge als Plätze wird abgewiesen", () -> {
            Map<VehicleType, Integer> c = FleetComposer.composition(4, oneEach());
            for (VehicleType t : FleetComposer.REGULAR_ORDER) {
                Check.equal(0, c.get(t), "keine regulären " + t.label());
            }
            IllegalArgumentException ex = Check.throwsException(IllegalArgumentException.class,
                    () -> FleetComposer.composition(3, oneEach()), "zu viele");
            Check.contains(ex.getMessage(), "4 Einsatzfahrzeuge verlangt, aber nur 3", "Meldung");
            Check.throwsException(IllegalArgumentException.class, () -> FleetConfig.reference().validateNormal(14), "unter 15");
            Check.throwsException(IllegalArgumentException.class, () -> FleetConfig.reference().validateNormal(51), "über 50");
        });
        r.add("Zufällige Flottengröße: reproduzierbar mit Startwert, Bereich 15–50", () -> {
            int a = FleetComposer.drawFleetSize(RandomStream.create(42, RandomStream.Stream.FLEET));
            int b = FleetComposer.drawFleetSize(RandomStream.create(42, RandomStream.Stream.FLEET));
            Check.equal(a, b, "gleicher Startwert");
            Check.isTrue(a >= 15 && a <= 50, "Bereich " + a);
            Scenario s = ScenarioLibrary.referenceCity(DayProfile.TEACHING);
            Scenario random = new Scenario(s.id(), s.name(), s.description(), s.network(), s.config(), s.dayProfile(),
                    s.fleet().withRandomSize(), List.of());
            Check.equal(a, random.createSimulation().vehicles().size(), "Flotte im Lauf");
        });
        r.add("Referenzstadt: Standardflotte an passenden Standorten, Straßenbahn am Gleisdepot", () -> {
            Simulation sim = ScenarioLibrary.referenceCity(DayProfile.REFERENCE).createSimulation();
            Check.equal(30, sim.vehicles().size(), "30 Fahrzeuge");
            Check.equal(FleetComposer.composition(30, oneEach()), countTypes(sim), "Mischung");
            for (Vehicle v : sim.vehicles()) {
                Place p = sim.network().place(v.currentPlaceId());
                Check.isTrue(FleetComposer.suitable(sim.network(), v.type(), p), v.label() + " " + v.type().label() + " an " + p.name());
                Check.equal(VehicleState.PARKED, v.state(), v.label() + " steht");
            }
            Check.equal("strassenbahn-depot", sim.vehicles().stream().filter(v -> v.type() == VehicleType.TRAM)
                    .findFirst().orElseThrow().currentPlaceId(), "Straßenbahn");
            Check.isTrue(sim.parking().balanced(), "Platzbilanz");
        });
        r.add("Ungeeignete Kombination: Straßenbahn ohne Gleis wird mit Typ und Karte abgewiesen", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("ohne-gleis", null);
            b.intersection("H", null, 0, 0, IntersectionControl.NONE);
            b.intersection("X", null, 100, 0, IntersectionControl.NONE);
            b.intersection("W", null, 200, 0, IntersectionControl.NONE);
            b.twoWayRoad("H", "X", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("X", "W", RoadClass.RESIDENTIAL, 1);
            b.place(new Place("home", "Wohnen", PlaceKind.HOME, "H", new Vec2(0, 0), 0));
            b.place(new Place("work", "Arbeit", PlaceKind.WORK, "W", new Vec2(200, 0), 0));
            b.place(new Place("hof", "Hof", PlaceKind.DEPOT, "X", new Vec2(100, 0), 0));
            b.place(new Place("pol", "Polizei", PlaceKind.POLICE_STATION, "X", new Vec2(100, 0), 0));
            b.place(new Place("fw", "Feuerwache", PlaceKind.FIRE_STATION, "X", new Vec2(100, 0), 0));
            b.place(new Place("rw", "Rettungswache", PlaceKind.RESCUE_STATION, "X", new Vec2(100, 0), 0));
            RoadNetwork n = b.build();
            Scenario s = new Scenario("x", "x", "", n, SimulationConfig.defaults(), DayProfile.TEACHING, FleetConfig.reference(), List.of());
            IllegalArgumentException ex = Check.throwsException(IllegalArgumentException.class, s::createSimulation, "abgewiesen");
            Check.contains(ex.getMessage(), "Straßenbahn", "Typ genannt");
            Check.contains(ex.getMessage(), "ohne-gleis", "Karte genannt");
            Check.contains(ex.getMessage(), "Gleisanschluss", "Grund genannt");
        });
        r.add("Gleicher Startwert ⇒ gleiche geplante Abfahrten samt Zielen; anderer Startwert ⇒ anderer Plan", () -> {
            Simulation a = ScenarioLibrary.referenceCity(DayProfile.REFERENCE).createSimulation();
            Simulation b = ScenarioLibrary.referenceCity(DayProfile.REFERENCE).createSimulation();
            Check.isTrue(!planSignature(a).isEmpty(), "Plan vorhanden");
            Check.equal(planSignature(a), planSignature(b), "identisch");
            Scenario s = ScenarioLibrary.referenceCity(DayProfile.REFERENCE);
            Simulation c = s.createSimulation(s.config().withSeed(43));
            Check.isTrue(!planSignature(a).equals(planSignature(c)), "Startwert 43 weicht ab");
        });
        r.add("Referenztag: Abfahrten zur Arbeit 06:00–08:00, Rückfahrten 15:00–18:00, Lkw ab 06:00", () -> {
            Simulation sim = ScenarioLibrary.referenceCity(DayProfile.REFERENCE).createSimulation();
            boolean truckAtSix = false;
            for (TripSchedule.Entry e : sim.tripSchedule().all()) {
                long t = e.earliestDepartureTick();
                switch (e.purpose()) {
                    case "zur Arbeit" -> Check.isTrue(t >= 0 && t < 7200, e + " im Morgenfenster");
                    case "nach Hause", "Einkauf" -> Check.isTrue(t == -1 || (t >= 9 * 3600 && t < 12 * 3600), e + " im Rückfahrtfenster");
                    case "Lieferung" -> truckAtSix |= t == 0;
                    default -> { }
                }
            }
            Check.isTrue(truckAtSix, "eine geplante Abfahrt genau um 06:00");
        });
        r.add("Gleiche Fahrzeuge fahren nach Aufenthalt weitere Ziele an (Lehrlauf, 30 min)", () -> {
            Simulation sim = ScenarioLibrary.referenceCity(DayProfile.TEACHING).createSimulation();
            Set<Integer> idsBefore = new HashSet<>();
            sim.vehicles().forEach(v -> idsBefore.add(v.id()));
            for (int t = 0; t < 1800; t++) {
                sim.step();
                Check.isTrue(sim.parking().balanced(), "Platzbilanz t=" + t);
            }
            Set<Integer> idsAfter = new HashSet<>();
            sim.vehicles().forEach(v -> idsAfter.add(v.id()));
            Check.equal(idsBefore, idsAfter, "IDs unverändert");
            for (Vehicle v : sim.vehicles()) {
                if (v.type() == VehicleType.CAR || v.type() == VehicleType.MOTORCYCLE || v.type() == VehicleType.BICYCLE) {
                    Check.isTrue(v.completedTrips() >= 2, v.label() + " mehrere Fahrten (" + v.completedTrips() + ")");
                    Check.equal(v.homePlaceId(), v.currentPlaceId(), v.label() + " wieder zu Hause");
                }
            }
            Check.equal(0L, sim.overlapCount(), "keine Überlappung");
            Check.equal(0L, sim.tripStatistics().rejectedTrips(), "alle Fahrten angetreten");
        });
        r.add("Nächste Fahrt frühestens nach tatsächlicher Ankunft und Mindestaufenthalt", () -> {
            Simulation sim = ScenarioLibrary.referenceCity(DayProfile.TEACHING).createSimulation();
            sim.run(1800);
            Map<Integer, TripSchedule.Entry> previous = new java.util.HashMap<>();
            for (TripSchedule.Entry e : sim.tripSchedule().all()) {
                TripSchedule.Entry before = previous.get(e.vehicleId());
                if (before != null && e.status() == TripSchedule.Status.COMPLETED) {
                    Check.isTrue(e.departureTick() >= before.arrivalTick() + before.stayAfterArrivalS(),
                            e + " startet nach Ankunft " + before.arrivalTick() + " + " + before.stayAfterArrivalS() + " s");
                }
                previous.put(e.vehicleId(), e);
            }
        });
        r.add("Manuelle Zielzuweisung steht getrennt im Plan und wird vor der automatischen ausgeführt", () -> {
            Simulation sim = ScenarioLibrary.referenceCity(DayProfile.TEACHING).createSimulation();
            Vehicle car = sim.vehicles().stream().filter(v -> v.type() == VehicleType.CAR).findFirst().orElseThrow();
            int automaticBefore = sim.tripSchedule().automaticEntries().size();
            sim.submit(new SandboxCommands.AssignDestination(car.id(), "tankstelle"));
            sim.step();
            Check.equal(1, sim.tripSchedule().manualEntries().size(), "ein manueller Eintrag");
            Check.equal(automaticBefore, sim.tripSchedule().automaticEntries().size(), "automatischer Plan unverändert");
            TripSchedule.Entry manual = sim.tripSchedule().manualEntries().get(0);
            Check.isTrue(manual.manual() && manual.id().startsWith("M"), "als manuell gekennzeichnet");
            Check.equal(manual, sim.tripSchedule().next(car.id()), "kommt vor der automatischen Fahrt");
            sim.run(600);
            Check.equal(TripSchedule.Status.COMPLETED, manual.status(), "manuelle Fahrt abgeschlossen");
            Check.isTrue(car.completedTrips() >= 2, "danach automatischer Plan fortgesetzt");
        });
        r.add("Spätere Startzeit: verstrichene Planzeiten führen zu sofortiger Abfahrt, nie zu negativen Zeiten", () -> {
            Scenario s = ScenarioLibrary.referenceCity(DayProfile.REFERENCE);
            Simulation sim = s.createSimulation(s.config().withStartSecondOfDay(7 * 3600));
            for (TripSchedule.Entry e : sim.tripSchedule().all()) {
                Check.isTrue(e.earliestDepartureTick() >= -1, e + " nicht negativ");
            }
            sim.run(60);
            Check.isTrue(sim.snapshot().stats().driving() > 0, "Fahrzeuge fahren sofort los");
        });
    }
}
