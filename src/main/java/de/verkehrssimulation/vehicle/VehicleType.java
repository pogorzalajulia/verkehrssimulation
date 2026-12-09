package de.verkehrssimulation.vehicle;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.map.AccessClass;

/**
 * Zentraler Fahrzeugkatalog (Abschnitt 5.2.1). Die Werte sind feste Startwerte des Stadtmodells
 * (Modellannahmen, keine Herstellerdaten) und im normalen Bedienfenster nicht veränderbar.
 *
 * <p>Die Höchstgeschwindigkeit steht im Katalog in km/h und wird hier einmal in m/s umgerechnet.
 * Beschleunigung und Bremsverzögerungen sind positive Beträge in m/s² für trockene Fahrbahn; bei der
 * Integration erhält die Verzögerung das negative Vorzeichen.</p>
 */
public enum VehicleType {
    //            Name                 L      B     km/h  a    Betrieb Not   Zugang             Kap.  Kürzel
    CAR("Pkw", 4.50, 1.80, 130, 2.4, 3.0, 7.0, AccessClass.CAR, 0, "PKW"),
    TRUCK("Lkw", 12.00, 2.55, 80, 1.0, 2.4, 5.0, AccessClass.TRUCK, 0, "LKW"),
    MOTORCYCLE("Motorrad", 2.20, 0.80, 120, 3.0, 3.2, 7.0, AccessClass.CAR, 0, "MOT"),
    BUS("Linienbus", 12.00, 2.55, 80, 1.1, 2.4, 5.0, AccessClass.BUS, 60, "BUS"),
    TRAM("Straßenbahn", 30.00, 2.40, 70, 1.0, 1.2, 2.7, AccessClass.TRAM, 120, "TRAM"),
    BICYCLE("Fahrrad", 1.80, 0.65, 25, 0.9, 1.5, 3.0, AccessClass.BICYCLE, 0, "RAD"),
    POLICE("Polizeiwagen", 4.80, 1.90, 150, 2.7, 3.2, 7.0, AccessClass.CAR, 0, "POL"),
    FIRE_ENGINE("Feuerwehrfahrzeug", 8.50, 2.50, 90, 1.3, 2.5, 5.5, AccessClass.TRUCK, 0, "FW"),
    AMBULANCE("Rettungswagen", 6.30, 2.20, 110, 1.8, 2.8, 6.0, AccessClass.CAR, 0, "RTW"),
    TOW_TRUCK("Abschleppfahrzeug", 7.50, 2.40, 90, 1.4, 2.5, 5.5, AccessClass.TRUCK, 0, "ASD");

    private final String label;
    private final double lengthM;
    private final double widthM;
    private final double maxSpeedKmh;
    private final double maxSpeedMps;
    private final double accelerationMps2;
    private final double serviceBrakeMps2;
    private final double emergencyBrakeMps2;
    private final AccessClass accessClass;
    private final int passengerCapacity;
    private final String shortCode;

    VehicleType(String label, double lengthM, double widthM, double maxSpeedKmh, double accelerationMps2,
                double serviceBrakeMps2, double emergencyBrakeMps2, AccessClass accessClass,
                int passengerCapacity, String shortCode) {
        this.label = label;
        this.lengthM = lengthM;
        this.widthM = widthM;
        this.maxSpeedKmh = maxSpeedKmh;
        this.maxSpeedMps = Units.kmhToMps(maxSpeedKmh);
        this.accelerationMps2 = accelerationMps2;
        this.serviceBrakeMps2 = serviceBrakeMps2;
        this.emergencyBrakeMps2 = emergencyBrakeMps2;
        this.accessClass = accessClass;
        this.passengerCapacity = passengerCapacity;
        this.shortCode = shortCode;
    }

    public String label() {
        return label;
    }

    public double lengthM() {
        return lengthM;
    }

    public double widthM() {
        return widthM;
    }

    public double maxSpeedKmh() {
        return maxSpeedKmh;
    }

    public double maxSpeedMps() {
        return maxSpeedMps;
    }

    public double accelerationMps2() {
        return accelerationMps2;
    }

    public double serviceBrakeMps2() {
        return serviceBrakeMps2;
    }

    public double emergencyBrakeMps2() {
        return emergencyBrakeMps2;
    }

    public AccessClass accessClass() {
        return accessClass;
    }

    public int passengerCapacity() {
        return passengerCapacity;
    }

    /** Kürzel für die Analyseansicht, z. B. „POL“, „FW“, „RTW“, „ASD“. */
    public String shortCode() {
        return shortCode;
    }

    /** Bauart mit Einsatzrolle (Polizei, Feuerwehr, Rettungswagen, Abschleppdienst). */
    public boolean isEmergencyType() {
        return this == POLICE || this == FIRE_ENGINE || this == AMBULANCE || this == TOW_TRUCK;
    }

    /** Linienfahrzeug des ÖPNV. */
    public boolean isTransit() {
        return this == BUS || this == TRAM;
    }
}
