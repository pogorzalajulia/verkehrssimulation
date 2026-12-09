package de.verkehrssimulation.map;

/**
 * Zulassungsklasse einer Spur bzw. eines Weges. Die Karte kennt bewusst nur diese Klassen und keine
 * Fahrzeugtypen, damit das Paket {@code map} nicht vom Paket {@code vehicle} abhängt.
 *
 * <p>Zuordnung der Typen (siehe {@code VehicleType}): Pkw, Motorrad, Polizei und Rettungswagen
 * nutzen {@link #CAR}; Lkw, Feuerwehr und Abschleppfahrzeug {@link #TRUCK}; Linienbus {@link #BUS};
 * Straßenbahn {@link #TRAM}; Fahrrad {@link #BICYCLE}; gehende Personen {@link #PEDESTRIAN}.</p>
 */
public enum AccessClass {
    CAR, TRUCK, BUS, TRAM, BICYCLE, PEDESTRIAN;

    /** Die Standardzulassung einer gewöhnlichen Fahrbahnspur. */
    public static java.util.Set<AccessClass> roadDefault() {
        return java.util.EnumSet.of(CAR, TRUCK, BUS, BICYCLE);
    }
}
