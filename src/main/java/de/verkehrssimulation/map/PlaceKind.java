package de.verkehrssimulation.map;

/** Arten von Orten; sie bestimmen typische Fahrtzwecke, Aufenthalte und Standorte der Flotte. */
public enum PlaceKind {
    DESTINATION("Ziel"),
    HOME("Wohnen"),
    WORK("Arbeit"),
    SHOP("Einkauf"),
    FUEL("Tankstelle"),
    PARKING("Parkplatz"),
    /** Betriebshof für Lkw, Busse und Abschleppdienst bzw. Straßenbahndepot (mit Gleisanschluss). */
    DEPOT("Depot"),
    POLICE_STATION("Polizeiwache"),
    FIRE_STATION("Feuerwache"),
    RESCUE_STATION("Rettungswache"),
    EVENT("Veranstaltung"),
    /** Endhaltestelle einer Buslinie mit eigener Abstellfläche (S12). */
    TERMINUS("Endhaltestelle");

    private final String label;

    PlaceKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
