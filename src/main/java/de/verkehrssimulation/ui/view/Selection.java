package de.verkehrssimulation.ui.view;

/** Ausgewähltes Objekt der Karte über seine fachliche ID. Bleibt beim Ansichtswechsel erhalten. */
public record Selection(Kind kind, String id) {

    /** Art des ausgewählten Objekts. */
    public enum Kind { VEHICLE, INTERSECTION, ROAD }

    public static Selection vehicle(int id) {
        return new Selection(Kind.VEHICLE, Integer.toString(id));
    }

    public int vehicleId() {
        return Integer.parseInt(id);
    }
}
