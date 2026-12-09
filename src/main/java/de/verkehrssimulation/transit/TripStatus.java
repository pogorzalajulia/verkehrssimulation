package de.verkehrssimulation.transit;

/** Zustand einer Fahrt laut Fahrplan. */
public enum TripStatus {
    PLANNED("geplant"),
    BOARDING("Einstieg am Endpunkt"),
    RUNNING("unterwegs"),
    COMPLETED("beendet"),
    UNSERVED("unbedient");

    private final String label;

    TripStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
