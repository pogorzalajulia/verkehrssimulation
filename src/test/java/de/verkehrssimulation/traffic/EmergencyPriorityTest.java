package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.Movement;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.sensor.MeasurementSet;
import de.verkehrssimulation.traffic.sensor.PhaseDemand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** S11: Ampelpriorität über den getrennten Anforderungsweg; Vorrang an Knoten ersetzt keine freie Konfliktfläche. */
public final class EmergencyPriorityTest {

    private EmergencyPriorityTest() {
    }

    private static final List<SignalPhase> THREE = List.of(
            SignalPhase.of("P1", "Nord-Süd", Set.of("haupt"), 40),
            SignalPhase.of("P2", "Ost-West", Set.of("neben"), 20),
            SignalPhase.of("P3", "Linksabbieger", Set.of("links"), 10));

    private static MeasurementSet demand3(long t, int q1, int q2, int q3) {
        Map<String, PhaseDemand> m = new LinkedHashMap<>();
        m.put("P1", new PhaseDemand("P1", "Nord-Süd", q1, 0, true, false, false, List.of(), ""));
        m.put("P2", new PhaseDemand("P2", "Ost-West", q2, 0, true, false, false, List.of(), ""));
        m.put("P3", new PhaseDemand("P3", "Linksabbieger", q3, 0, true, false, false, List.of(), ""));
        return new MeasurementSet("X", t, List.of(), m, List.of());
    }

    private static List<SignalPlant.PriorityInput> request(String movement, int severity) {
        return List.of(new SignalPlant.PriorityInput(27, movement, severity, "V27 (Rettungswagen, E1)"));
    }

    public static void register(TestRegistry r) {
        r.add("Festzeit, drei Phasen: reguläres Grün 40 s läuft aus, Gelb 3 s, Alles-Rot 2 s, dann angeforderte Phase statt der regulären",
                () -> {
                    SignalPlant plant = new SignalPlant("X", THREE, SignalTiming.DEFAULT, SignalMode.FIXED);
                    List<SignalPlant.Event> events = new ArrayList<>();
                    List<Long> eventTicks = new ArrayList<>();
                    long linksGreen = -1;
                    long nebenGreen = -1;
                    for (long t = 0; t < 160; t++) {
                        boolean waiting = t >= 10 && linksGreen < 0;
                        plant.setPriorityRequests(waiting ? request("links", 3) : List.of(), t);
                        plant.observe(demand3(t, 3, 3, 0), true);
                        plant.update(t);
                        for (SignalPlant.Event e : plant.drainEvents()) {
                            events.add(e);
                            eventTicks.add(t);
                        }
                        if (t < 40) {
                            Check.equal(SignalColor.GREEN, plant.colorOf("haupt"), "reguläres Grün läuft bei t=" + t);
                        } else if (t < 43) {
                            Check.equal(SignalColor.YELLOW, plant.colorOf("haupt"), "Gelb bei t=" + t);
                        } else if (t < 45) {
                            for (String m : List.of("haupt", "neben", "links")) {
                                Check.equal(SignalColor.RED, plant.colorOf(m), "Alles-Rot bei t=" + t + " für " + m);
                            }
                        }
                        if (linksGreen < 0 && plant.colorOf("links") == SignalColor.GREEN) {
                            linksGreen = t;
                        }
                        if (nebenGreen < 0 && plant.colorOf("neben") == SignalColor.GREEN) {
                            nebenGreen = t;
                        }
                    }
                    Check.equal(45L, linksGreen, "angeforderte Phase P3 an der nächsten Auswahlstelle (regulär erst t = 70)");
                    Check.isTrue(nebenGreen > linksGreen, "P2 folgt erst später");
                    Check.equal(1L, plant.prioritySwitches(), "ein Vorziehen");
                    int request = -1;
                    int decisionIndex = -1;
                    for (int i = 0; i < events.size(); i++) {
                        if (request < 0 && events.get(i).kind() == SignalPlant.EventKind.PRIORITY_REQUEST) {
                            request = i;
                        }
                        if (decisionIndex < 0 && events.get(i).kind() == SignalPlant.EventKind.PRIORITY) {
                            decisionIndex = i;
                        }
                    }
                    Check.equal(10L, eventTicks.get(request), "Anforderung als eigenes Ereignis bei t = 10");
                    Check.equal(45L, eventTicks.get(decisionIndex), "Prioritätsentscheidung bei t = 45");
                    SignalPlant.Event decision = events.get(decisionIndex);
                    Check.contains(decision.text(), "regulär wäre Ost-West gefolgt", "Nachweis der übersprungenen Folge");
                });
        r.add("Festzeit: Anforderung für die gerade grüne Phase verlängert nichts", () -> {
            SignalPlant plant = new SignalPlant("X", THREE, SignalTiming.DEFAULT, SignalMode.FIXED);
            for (long t = 0; t < 60; t++) {
                plant.setPriorityRequests(t < 38 ? request("haupt", 3) : List.of(), t); // fährt bei t = 38 ein
                plant.observe(demand3(t, 3, 3, 0), true);
                plant.update(t);
                if (t >= 40 && t < 43) {
                    Check.equal(SignalColor.YELLOW, plant.colorOf("haupt"), "kein verlängertes Grün bei t=" + t);
                }
            }
            Check.equal(0L, plant.prioritySwitches(), "kein Vorziehen nötig");
        });
        r.add("Adaptiv: Einsatzanforderung zieht die Nebenphase nach 15 s Mindestgrün vor; Gelb und Alles-Rot bleiben", () -> {
            SignalPlant plant = new SignalPlant("X", AdaptiveSignalTest.PHASES, SignalTiming.DEFAULT, SignalMode.ADAPTIVE);
            List<SignalPlant.Event> events = new ArrayList<>();
            long sideGreen = -1;
            long mainGreen = -1;
            for (long t = 0; t < 80 && sideGreen < 0; t++) {
                plant.setPriorityRequests(t >= 2 ? request("neben", 3) : List.of(), t);
                plant.observe(AdaptiveSignalTest.set(t, AdaptiveSignalTest.demand(10, 2, 0, 0), List.of()), true);
                plant.update(t);
                events.addAll(plant.drainEvents());
                if (mainGreen < 0 && plant.colorOf("haupt") == SignalColor.GREEN) {
                    mainGreen = t;
                }
                if (sideGreen < 0 && plant.colorOf("neben") == SignalColor.GREEN) {
                    sideGreen = t;
                }
            }
            Check.equal(0L, mainGreen, "Hauptrichtung grün ab t = 0");
            Check.equal(mainGreen + 15 + 3 + 2, sideGreen, "nach 15 s Mindestgrün, 3 s Gelb und 2 s Alles-Rot");
            Check.isTrue(events.stream().anyMatch(e -> e.kind() == SignalPlant.EventKind.PRIORITY
                    && e.text().contains("vorgezogen")), "Prioritätsentscheidung protokolliert");
            SignalPlant without = new SignalPlant("X", AdaptiveSignalTest.PHASES, SignalTiming.DEFAULT, SignalMode.ADAPTIVE);
            for (long t = 0; t < 40; t++) {
                without.observe(AdaptiveSignalTest.set(t, AdaptiveSignalTest.demand(10, 2, 0, 0), List.of()), true);
                without.update(t);
            }
            Check.equal(SignalColor.GREEN, without.colorOf("haupt"), "ohne Anforderung bleibt die Hauptrichtung grün");
        });
        r.add("Gleichzeitige Anforderungen: zuerst Schwere, dann Anforderungszeit, dann ID", () -> {
            SignalPlant plant = new SignalPlant("X", THREE, SignalTiming.DEFAULT, SignalMode.FIXED);
            plant.setPriorityRequests(List.of(new SignalPlant.PriorityInput(31, "neben", 2, "V31")), 0);
            plant.setPriorityRequests(List.of(new SignalPlant.PriorityInput(31, "neben", 2, "V31"),
                    new SignalPlant.PriorityInput(40, "links", 2, "V40")), 1);
            Check.equal(31, plant.activePriority().vehicleId(), "gleiche Schwere: frühere Anforderung");
            plant.setPriorityRequests(List.of(new SignalPlant.PriorityInput(31, "neben", 2, "V31"),
                    new SignalPlant.PriorityInput(40, "links", 3, "V40")), 2);
            Check.equal(40, plant.activePriority().vehicleId(), "höhere Schwere zuerst");
            plant.setPriorityRequests(List.of(new SignalPlant.PriorityInput(45, "neben", 2, "V45"),
                    new SignalPlant.PriorityInput(44, "links", 2, "V44")), 3);
            Check.equal(44, plant.activePriority().vehicleId(), "Gleichstand: kleinere ID");
        });
        r.add("Vorrang des Einsatzfahrzeugs ersetzt keine freie Konfliktfläche: Bus auf der Kreuzung verzögert die Einfahrt", () -> {
            RoadNetwork n = SampleMaps.stopCross();
            PriorityTrafficRules rules = new PriorityTrafficRules(n, Map.of());
            IntersectionReservations reservations = new IntersectionReservations();
            Movement bus = n.movementsBetween("N-X", "X-S").get(0);
            Movement ambulance = n.movementsBetween("W-X", "X-O").get(0);
            TrafficRules.SpaceProbe free = new TrafficRules.SpaceProbe() {
                @Override
                public double freeSpaceAtStartM(String laneId) {
                    return 200.0;
                }

                @Override
                public double pendingDemandM(String laneId) {
                    return 0.0;
                }

                @Override
                public Optional<TrafficRules.Approacher> firstApproacher(String laneId) {
                    return Optional.empty();
                }
            };
            TrafficRules.EntryRequest emergency = new TrafficRules.EntryRequest(27, ambulance, 6.3, 2.0, 1.0, 0.0, 1.0, true);
            Check.isTrue(rules.evaluate(emergency, reservations, free).granted(), "freie Kreuzung: Einfahrt");
            reservations.reserve(bus.id(), 5);
            TrafficRules.EntryDecision d = rules.evaluate(emergency, reservations, free);
            Check.equal(TrafficRules.EntryDecision.Kind.CONFLICT, d.kind(), "Bus belegt die Konfliktfläche");
            Check.contains(d.detail(), "V5", "Grund nennt den Bus");
            reservations.release(5, bus.id());
            Check.isTrue(rules.evaluate(emergency, reservations, free).granted(), "nach dem Räumen frei");
            TrafficRules.EntryRequest fromStop = new TrafficRules.EntryRequest(27, bus, 6.3, 2.0, 1.0, 0.0, 1.0, true);
            Check.isTrue(rules.evaluate(fromStop, reservations, free).granted(),
                    "aus der Stoppschild-Zufahrt mit Sondersignal: Vorrang ohne Wartepflicht");
        });
    }
}
