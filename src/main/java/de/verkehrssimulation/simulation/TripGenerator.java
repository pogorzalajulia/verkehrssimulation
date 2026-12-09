package de.verkehrssimulation.simulation;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.PlaceKind;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.List;

/**
 * Erzeugt automatische Tagesabläufe aus dem Fahrtenstrom (Stromnummer 2) – Abschnitt 5.3.1.
 *
 * <ul>
 *   <li><b>Pendler</b> (Pkw, Motorrad, Fahrrad): Wohnung → Arbeit (Abfahrt im Morgenfenster),
 *       Arbeit → Wohnung (Rückfahrtfenster); mit Wahrscheinlichkeit p zuvor ein Einkauf mit
 *       Aufenthaltsdauer.</li>
 *   <li><b>Lkw</b>: Betriebshof → Lieferorte (Einkauf/Arbeit) mit Aufenthalt → Betriebshof,
 *       Abfahrten ab Planbeginn im festen Abstand (Lkw-Index × Intervall).</li>
 *   <li>Busse, Straßenbahnen und Einsatzfahrzeuge haben eigene Abläufe (S11/S12) und bleiben hier unberührt.</li>
 * </ul>
 * Je Fahrzeug wird eine feste Zahl von Werten entnommen (Pendler 5, Lkw 2 je Lieferung), damit eine
 * einzelne Entscheidung die Pläne der übrigen Fahrzeuge nicht verschiebt. Fahrten werden nur
 * geplant, wenn alle Teilstrecken für den Typ erreichbar sind.
 */
public final class TripGenerator {

    /** Stammdaten eines Fahrzeugs für die Planung. */
    public record Anchor(int vehicleId, VehicleType type, String homePlaceId, String workPlaceId, int truckIndex) {
    }

    /** Eine geplante Teilfahrt. {@code earliestTick = -1}: Abfahrt nach Ende des vorherigen Aufenthalts. */
    public record Leg(int vehicleId, String destinationPlaceId, String purpose, long earliestTick, long stayS) {
    }

    /** Ergebnis einer Tagesplanung mit Hinweisen auf nicht planbare Fahrten. */
    public record DayPlan(int day, List<Leg> legs, List<String> notes) {
    }

    /** Erreichbarkeit zwischen zwei Orten für einen Typ (Routenprüfung des Kerns). */
    @FunctionalInterface
    public interface Reachability {
        boolean reachable(VehicleType type, String fromPlaceId, String toPlaceId);
    }

    private final RoadNetwork network;
    private final DayProfile profile;
    private final RandomStream trips;
    private final Reachability reachability;

    public TripGenerator(RoadNetwork network, DayProfile profile, RandomStream trips, Reachability reachability) {
        this.network = network;
        this.profile = profile;
        this.trips = trips;
        this.reachability = reachability;
    }

    public DayProfile profile() {
        return profile;
    }

    /**
     * Plant einen Tag. {@code currentTick} begrenzt Abfahrten nach unten: Eine bereits verstrichene
     * Planzeit führt zur sofortigen Abfahrt, nie zu einem zweiten Auftreten des Fahrzeugs.
     */
    public DayPlan planDay(int day, long currentTick, int startSecondOfDay, List<Anchor> anchors) {
        List<Leg> legs = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<Place> shops = places(PlaceKind.SHOP);
        List<Place> deliveryTargets = new ArrayList<>(shops);
        deliveryTargets.addAll(places(PlaceKind.WORK));
        deliveryTargets.sort((a, b) -> a.id().compareTo(b.id()));
        for (Anchor a : anchors) {
            switch (a.type()) {
                case CAR, MOTORCYCLE, BICYCLE -> commuter(day, currentTick, startSecondOfDay, a, shops, legs, notes);
                case TRUCK -> truck(day, currentTick, startSecondOfDay, a, deliveryTargets, legs, notes);
                default -> { /* eigener Ablauf ab S11/S12 */ }
            }
        }
        return new DayPlan(day, List.copyOf(legs), List.copyOf(notes));
    }

    private void commuter(int day, long now, int startSecondOfDay, Anchor a, List<Place> shops, List<Leg> legs, List<String> notes) {
        double u1 = trips.nextUnit();
        double u2 = trips.nextUnit();
        double u3 = trips.nextUnit();
        double u4 = trips.nextUnit();
        double u5 = trips.nextUnit();
        if (a.homePlaceId() == null || a.workPlaceId() == null) {
            notes.add("V" + a.vehicleId() + ": kein Wohn- oder Arbeitsort – kein Tagesablauf");
            return;
        }
        long departure = window(day, now, startSecondOfDay, profile.homeDepartureFromS(), profile.homeDepartureToS(), u1);
        long returnTick;
        long workStay;
        if (profile.clockBased()) {
            returnTick = window(day, now, startSecondOfDay, profile.returnFromS(), profile.returnToS(), u2);
            workStay = 0;
        } else {
            returnTick = -1;
            workStay = profile.returnFromS() + (long) Math.floor(u2 * (profile.returnToS() - profile.returnFromS()));
        }
        boolean shopping = !shops.isEmpty() && u3 < profile.shopProbability();
        Place shop = shops.isEmpty() ? null : shops.get(Math.min(shops.size() - 1, (int) Math.floor(u4 * shops.size())));
        long shopStay = profile.shopStayMinS() + (long) Math.floor(u5 * (profile.shopStayMaxS() - profile.shopStayMinS() + 1));
        List<Leg> chain = new ArrayList<>();
        chain.add(new Leg(a.vehicleId(), a.workPlaceId(), "zur Arbeit", departure, workStay));
        if (shopping) {
            chain.add(new Leg(a.vehicleId(), shop.id(), "Einkauf", returnTick, shopStay));
            chain.add(new Leg(a.vehicleId(), a.homePlaceId(), "nach Hause", -1, 0));
        } else {
            chain.add(new Leg(a.vehicleId(), a.homePlaceId(), "nach Hause", returnTick, 0));
        }
        addIfReachable(a, a.homePlaceId(), chain, legs, notes);
    }

    private void truck(int day, long now, int startSecondOfDay, Anchor a, List<Place> targets, List<Leg> legs, List<String> notes) {
        List<Leg> chain = new ArrayList<>();
        long dispatch;
        long offset = (long) profile.truckFirstDepartureS() + (long) a.truckIndex() * profile.truckDispatchIntervalS();
        if (profile.clockBased()) {
            dispatch = Math.max(now, (day - 1) * 86_400L + offset - startSecondOfDay);
        } else {
            dispatch = now + offset;
        }
        for (int k = 0; k < profile.deliveriesPerTruck(); k++) {
            double pick = trips.nextUnit();
            double stayU = trips.nextUnit();
            if (targets.isEmpty()) {
                continue;
            }
            Place target = targets.get(Math.min(targets.size() - 1, (int) Math.floor(pick * targets.size())));
            long stay = profile.deliveryStayMinS() + (long) Math.floor(stayU * (profile.deliveryStayMaxS() - profile.deliveryStayMinS() + 1));
            chain.add(new Leg(a.vehicleId(), target.id(), "Lieferung", k == 0 ? dispatch : -1, stay));
        }
        if (chain.isEmpty()) {
            notes.add("V" + a.vehicleId() + ": keine Lieferorte in der Karte");
            return;
        }
        chain.add(new Leg(a.vehicleId(), a.homePlaceId(), "zurück zum Betriebshof", -1, 0));
        addIfReachable(a, a.homePlaceId(), chain, legs, notes);
    }

    private void addIfReachable(Anchor a, String start, List<Leg> chain, List<Leg> legs, List<String> notes) {
        String from = start;
        for (Leg leg : chain) {
            if (!from.equals(leg.destinationPlaceId()) && !reachability.reachable(a.type(), from, leg.destinationPlaceId())) {
                notes.add("V" + a.vehicleId() + ": " + leg.destinationPlaceId() + " ist von " + from + " für "
                        + a.type().label() + " nicht erreichbar – Tagesablauf nicht geplant");
                return;
            }
            from = leg.destinationPlaceId();
        }
        legs.addAll(chain);
    }

    private long window(int day, long now, int startSecondOfDay, int from, int to, double u) {
        long offset = from + (long) Math.floor(u * (to - from));
        long tick = profile.clockBased() ? (day - 1) * 86_400L + offset - startSecondOfDay : now + offset;
        return Math.max(now, tick);
    }

    private List<Place> places(PlaceKind kind) {
        List<Place> list = new ArrayList<>();
        for (Place p : network.places().values()) {
            if (p.kind() == kind) {
                list.add(p);
            }
        }
        return list;
    }
}
