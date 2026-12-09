package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.map.EdgeKind;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.Road;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flottenmischung und Startstandorte (Abschnitt 5.2.1, Interviewpunkt 76).
 *
 * <p><b>Mischung:</b> Zuerst werden die eingestellten Einsatzfahrzeuge abgezogen. Die übrigen R Plätze
 * werden in der Reihenfolge Pkw, Lkw, Motorrad, Bus, Straßenbahn, Fahrrad mit den ganzzahligen
 * Gewichten 58, 12, 8, 6, 4, 12 % verteilt: Grundanteil {@code R·w / 100} (abgerundet), Rest
 * {@code R·w mod 100}; die verbleibenden Plätze erhalten die Typen mit dem größten Rest, bei gleichem
 * Rest in Typreihenfolge. Für 30 Fahrzeuge ergibt das 15/3/2/2/1/3 + 4 Einsatzfahrzeuge.</p>
 *
 * <p><b>Standorte:</b> Pkw, Motorräder und Fahrräder stehen an Wohnorten und erhalten einen
 * Arbeitsort; Lkw, Busse und Abschleppfahrzeuge am Betriebshof (Straßenanschluss), Straßenbahnen
 * am Depot mit Gleisanschluss, Polizei/Feuerwehr/Rettungswagen an ihrer Wache. Wohn- und
 * Arbeitsplätze werden nur bis zur Kapazität vergeben. Fehlt ein geeigneter Ort, wird die
 * Kombination vor dem Start mit Typ und Karte abgewiesen.</p>
 */
public final class FleetComposer {

    /** Reihenfolge der regulären Typen bei der Verteilung und für Gleichstände. */
    public static final List<VehicleType> REGULAR_ORDER = List.of(VehicleType.CAR, VehicleType.TRUCK,
            VehicleType.MOTORCYCLE, VehicleType.BUS, VehicleType.TRAM, VehicleType.BICYCLE);
    /** Ganzzahlige Prozentgewichte in derselben Reihenfolge. */
    public static final List<Integer> WEIGHTS_PERCENT = List.of(58, 12, 8, 6, 4, 12);
    /** Reihenfolge der Einsatzarten bei der ID-Vergabe. */
    public static final List<VehicleType> EMERGENCY_ORDER = List.of(VehicleType.POLICE, VehicleType.FIRE_ENGINE,
            VehicleType.AMBULANCE, VehicleType.TOW_TRUCK);

    /** Ein Fahrzeug der Startaufstellung. {@code workPlaceId} nur für Pendler. */
    public record Member(VehicleType type, String startPlaceId, String homePlaceId, String workPlaceId) {
    }

    private FleetComposer() {
    }

    /** Zufällige Flottengröße {@code 15 + floor(36·u)} aus dem Flottenstrom. */
    public static int drawFleetSize(RandomStream fleetStream) {
        return FleetConfig.MIN_NORMAL_FLEET + (int) Math.floor(
                (FleetConfig.MAX_NORMAL_FLEET - FleetConfig.MIN_NORMAL_FLEET + 1) * fleetStream.nextUnit());
    }

    /** Anzahl je Typ für {@code total} Fahrzeuge; Summe ist immer exakt {@code total}. */
    public static Map<VehicleType, Integer> composition(int total, Map<VehicleType, Integer> emergencyCounts) {
        int emergency = 0;
        for (int c : emergencyCounts.values()) {
            emergency += c;
        }
        if (total < 0) {
            throw new IllegalArgumentException("Flottengröße darf nicht negativ sein.");
        }
        if (emergency > total) {
            throw new IllegalArgumentException("Es sind " + emergency + " Einsatzfahrzeuge verlangt, aber nur "
                    + total + " Flottenplätze vorhanden.");
        }
        int remaining = total - emergency;
        int[] base = new int[REGULAR_ORDER.size()];
        int[] rest = new int[REGULAR_ORDER.size()];
        int assigned = 0;
        for (int i = 0; i < base.length; i++) {
            int product = remaining * WEIGHTS_PERCENT.get(i);
            base[i] = product / 100;
            rest[i] = product % 100;
            assigned += base[i];
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < base.length; i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingInt((Integer i) -> -rest[i]).thenComparingInt(i -> i));
        for (int k = 0; k < remaining - assigned; k++) {
            base[order.get(k)]++;
        }
        Map<VehicleType, Integer> result = new EnumMap<>(VehicleType.class);
        for (int i = 0; i < base.length; i++) {
            result.put(REGULAR_ORDER.get(i), base[i]);
        }
        for (VehicleType t : EMERGENCY_ORDER) {
            result.put(t, emergencyCounts.getOrDefault(t, 0));
        }
        return result;
    }

    /** Ob ein Ort als Startstandort für den Typ taugt (auch für Sandbox-Hinzufügen). */
    public static boolean suitable(RoadNetwork network, VehicleType type, Place place) {
        return switch (type) {
            case CAR, MOTORCYCLE, BICYCLE -> place.kind() == PlaceKind.HOME || place.kind() == PlaceKind.PARKING
                    || place.kind() == PlaceKind.DESTINATION;
            case TRUCK, TOW_TRUCK -> place.kind() == PlaceKind.DEPOT && hasExit(network, place, EdgeKind.ROAD);
            case BUS -> (place.kind() == PlaceKind.DEPOT || place.kind() == PlaceKind.TERMINUS) && hasExit(network, place, EdgeKind.ROAD);
            case TRAM -> (place.kind() == PlaceKind.DEPOT || place.kind() == PlaceKind.TERMINUS) && hasExit(network, place, EdgeKind.TRACK);
            case POLICE -> place.kind() == PlaceKind.POLICE_STATION;
            case FIRE_ENGINE -> place.kind() == PlaceKind.FIRE_STATION;
            case AMBULANCE -> place.kind() == PlaceKind.RESCUE_STATION;
        };
    }

    private static boolean hasExit(RoadNetwork network, Place place, EdgeKind kind) {
        for (Road r : network.outgoingRoads(place.accessIntersectionId())) {
            if (r.kind() == kind) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ordnet jedem Fahrzeug der Mischung einen Startort zu. Reihenfolge der Mitglieder = spätere
     * ID-Reihenfolge: reguläre Typen in Verteilungsreihenfolge, danach Einsatzarten.
     */
    public static List<Member> place(RoadNetwork network, Map<VehicleType, Integer> counts, RandomStream fleetStream) {
        List<Place> homes = placesOfKind(network, PlaceKind.HOME);
        List<Place> works = placesOfKind(network, PlaceKind.WORK);
        Map<String, Integer> used = new HashMap<>();
        Map<String, Integer> workUsed = new HashMap<>();
        List<Member> members = new ArrayList<>();
        List<VehicleType> order = new ArrayList<>(REGULAR_ORDER);
        order.addAll(EMERGENCY_ORDER);
        for (VehicleType type : order) {
            int n = counts.getOrDefault(type, 0);
            for (int i = 0; i < n; i++) {
                if (type == VehicleType.CAR || type == VehicleType.MOTORCYCLE || type == VehicleType.BICYCLE) {
                    Place home = pickWithCapacity(homes, used, fleetStream, type, network, "Wohnort");
                    used.merge(home.id(), 1, Integer::sum);
                    String work = null;
                    if (!works.isEmpty()) {
                        Place w = pickWithCapacity(works, workUsed, fleetStream, type, network, "Arbeitsort");
                        workUsed.merge(w.id(), 1, Integer::sum);
                        work = w.id();
                    }
                    members.add(new Member(type, home.id(), home.id(), work));
                } else {
                    Place base = lineTerminus(network, type);
                    for (Place p : network.places().values()) {
                        if (base == null && suitable(network, type, p)) {
                            base = p;
                        }
                    }
                    if (base == null) {
                        throw new IllegalArgumentException("Ungeeignete Kombination: " + type.label() + " benötigt "
                                + requirement(type) + ", Karte '" + network.id() + "' hat keinen solchen Ort.");
                    }
                    members.add(new Member(type, base.id(), base.id(), null));
                }
            }
        }
        return members;
    }

    /**
     * Busse und Straßenbahnen stehen am Endpunkt der ersten Linie ihres Verkehrsmittels (S12), sonst am
     * Betriebshof bzw. Depot; ohne Linie bleibt es bei der bisherigen Wahl.
     */
    private static Place lineTerminus(RoadNetwork network, VehicleType type) {
        if (type != VehicleType.BUS && type != VehicleType.TRAM) {
            return null;
        }
        de.verkehrssimulation.map.AccessClass mode = type == VehicleType.BUS ? de.verkehrssimulation.map.AccessClass.BUS
                : de.verkehrssimulation.map.AccessClass.TRAM;
        for (de.verkehrssimulation.map.TransitLine line : network.lines().values()) {
            Place p = network.place(line.terminusPlaceId());
            if (line.mode() == mode && suitable(network, type, p)) {
                return p;
            }
        }
        return null;
    }

    private static String requirement(VehicleType type) {
        return switch (type) {
            case TRAM -> "ein Depot mit Gleisanschluss (befahrbare Linie)";
            case TRUCK, BUS, TOW_TRUCK -> "einen Betriebshof mit Straßenanschluss";
            case POLICE -> "eine Polizeiwache";
            case FIRE_ENGINE -> "eine Feuerwache";
            case AMBULANCE -> "eine Rettungswache";
            default -> "einen Wohnort";
        };
    }

    private static List<Place> placesOfKind(RoadNetwork network, PlaceKind kind) {
        List<Place> list = new ArrayList<>();
        for (Place p : network.places().values()) {
            if (p.kind() == kind) {
                list.add(p);
            }
        }
        return list;
    }

    private static Place pickWithCapacity(List<Place> candidates, Map<String, Integer> used, RandomStream stream,
                                          VehicleType type, RoadNetwork network, String what) {
        List<Place> free = new ArrayList<>();
        for (Place p : candidates) {
            if (p.isUnlimited() || used.getOrDefault(p.id(), 0) < p.capacity()) {
                free.add(p);
            }
        }
        if (free.isEmpty()) {
            throw new IllegalArgumentException("Ungeeignete Kombination: kein freier " + what + " für " + type.label()
                    + " in Karte '" + network.id() + "'.");
        }
        return stream.pick(free);
    }
}
