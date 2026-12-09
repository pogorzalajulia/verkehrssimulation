package de.verkehrssimulation.simulation;

import de.verkehrssimulation.map.AccessClass;
import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Stellplätze im begrenzten Parkprofil (Abschnitt 5.3.1). Jeder Platz ist frei, reserviert oder
 * belegt; jede Reservierung gehört zu genau einer Fahrzeug-ID und einer Fahrt. Erst die bestätigte
 * Einfahrt macht aus der Reservierung einen belegten Platz.
 *
 * <p>Begrenzt sind nur Orte mit Kapazität &gt; 0 und nur im Profil {@link ParkingProfile#LIMITED}.
 * Depots, Wachen, Kartenränder und Orte mit Kapazität 0 sind unbegrenzt. Fahrräder und
 * Straßenbahnen nutzen keine Pkw-Stellplätze (Modellannahme).</p>
 */
public final class ParkingManager {

    /** Nutzung eines Platzes durch ein Fahrzeug. */
    public enum SpaceUse { RESERVED, OCCUPIED }

    /** Bilanz eines begrenzten Parkplatzes. Es gilt immer {@code frei + reserviert + belegt = Kapazität}. */
    public record Occupancy(String placeId, String name, int capacity, int reserved, int occupied) {
        public int free() {
            return capacity - reserved - occupied;
        }
    }

    private static final class Lot {
        final Place place;
        final TreeMap<Integer, SpaceUse> users = new TreeMap<>();
        final TreeMap<Integer, String> tripOf = new TreeMap<>();

        Lot(Place place) {
            this.place = place;
        }

        int count(SpaceUse use) {
            int n = 0;
            for (SpaceUse u : users.values()) {
                if (u == use) {
                    n++;
                }
            }
            return n;
        }

        int free() {
            return place.capacity() - users.size();
        }
    }

    private final Map<String, Lot> lots = new TreeMap<>();
    private final ParkingProfile profile;
    private boolean releasedSinceCheck;

    public ParkingManager(RoadNetwork network, ParkingProfile profile) {
        this.profile = profile;
        if (profile == ParkingProfile.LIMITED) {
            for (Place p : network.places().values()) {
                if (!p.isUnlimited()) {
                    lots.put(p.id(), new Lot(p));
                }
            }
        }
    }

    /**
     * Nach einer Kartenänderung (S13): Plätze entfallener Orte werden entfernt (die Kartenänderung stellt sicher,
     * dass dort niemand steht oder reserviert hat), neue begrenzte Orte kommen hinzu; bestehende Belegungen bleiben.
     */
    public void rebind(RoadNetwork network) {
        lots.keySet().removeIf(id -> !network.places().containsKey(id));
        if (profile == ParkingProfile.LIMITED) {
            for (Place p : network.places().values()) {
                if (!p.isUnlimited() && !lots.containsKey(p.id())) {
                    lots.put(p.id(), new Lot(p));
                }
            }
        }
    }

    /** Orte, an denen ein Fahrzeug einen Platz belegt oder reserviert hat. */
    public List<String> placesOf(int vehicleId) {
        List<String> out = new ArrayList<>();
        lots.forEach((id, lot) -> {
            if (lot.users.containsKey(vehicleId)) {
                out.add(id);
            }
        });
        return out;
    }

    /** Fahrzeuge mit Platz oder Reservierung an einem Ort. */
    public java.util.Set<Integer> usersOf(String placeId) {
        Lot lot = lots.get(placeId);
        return lot == null ? java.util.Set.of() : java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(lot.users.keySet()));
    }

    public ParkingProfile profile() {
        return profile;
    }

    /** Ob der Typ Pkw-Stellplätze belegt (Pkw, Motorrad, Lkw, Bus, Einsatzfahrzeuge). */
    public static boolean appliesTo(VehicleType type) {
        return type.accessClass() != AccessClass.BICYCLE && type.accessClass() != AccessClass.TRAM;
    }

    public boolean isLimited(String placeId) {
        return placeId != null && lots.containsKey(placeId);
    }

    public int free(String placeId) {
        Lot lot = lots.get(placeId);
        return lot == null ? Integer.MAX_VALUE : lot.free();
    }

    public Optional<SpaceUse> use(String placeId, int vehicleId) {
        Lot lot = lots.get(placeId);
        return lot == null ? Optional.empty() : Optional.ofNullable(lot.users.get(vehicleId));
    }

    /** Reserviert einen Platz; liefert {@code true} bei Erfolg, bei unbegrenzten Orten immer. */
    public boolean tryReserve(String placeId, int vehicleId, String tripId) {
        Lot lot = lots.get(placeId);
        if (lot == null || lot.users.containsKey(vehicleId)) {
            return true;
        }
        if (lot.free() <= 0) {
            return false;
        }
        lot.users.put(vehicleId, SpaceUse.RESERVED);
        lot.tripOf.put(vehicleId, tripId);
        return true;
    }

    /** Macht aus der Reservierung einen belegten Platz bzw. belegt direkt (Startaufstellung). */
    public void occupy(String placeId, int vehicleId) {
        Lot lot = lots.get(placeId);
        if (lot == null) {
            return;
        }
        if (!lot.users.containsKey(vehicleId) && lot.free() <= 0) {
            throw new IllegalStateException("Kein freier Stellplatz an " + lot.place.name() + " für V" + vehicleId + ".");
        }
        lot.users.put(vehicleId, SpaceUse.OCCUPIED);
    }

    /** Gibt Platz bzw. Reservierung des Fahrzeugs frei. */
    public void release(String placeId, int vehicleId) {
        Lot lot = lots.get(placeId);
        if (lot != null && lot.users.remove(vehicleId) != null) {
            lot.tripOf.remove(vehicleId);
            releasedSinceCheck = true;
        }
    }

    /** Gibt alle Plätze und Reservierungen eines Fahrzeugs frei (Entfernen aus der Flotte). */
    public void releaseAll(int vehicleId) {
        for (Lot lot : lots.values()) {
            if (lot.users.remove(vehicleId) != null) {
                lot.tripOf.remove(vehicleId);
                releasedSinceCheck = true;
            }
        }
    }

    /** Liefert und löscht die Markierung „seit der letzten Prüfung wurde ein Platz frei“. */
    public boolean consumeReleaseFlag() {
        boolean flag = releasedSinceCheck;
        releasedSinceCheck = false;
        return flag;
    }

    public List<Occupancy> occupancy() {
        List<Occupancy> list = new ArrayList<>();
        for (Lot lot : lots.values()) {
            list.add(new Occupancy(lot.place.id(), lot.place.name(), lot.place.capacity(),
                    lot.count(SpaceUse.RESERVED), lot.count(SpaceUse.OCCUPIED)));
        }
        return list;
    }

    /** Prüft die Platzbilanz aller Parkplätze. */
    public boolean balanced() {
        for (Lot lot : lots.values()) {
            if (lot.users.size() > lot.place.capacity() || lot.free() < 0) {
                return false;
            }
        }
        return true;
    }
}
