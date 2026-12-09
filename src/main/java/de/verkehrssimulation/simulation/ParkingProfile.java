package de.verkehrssimulation.simulation;

/** Parkprofil eines Laufs (Interviewpunkt 59), vor dem Start wählbar. */
public enum ParkingProfile {
    /** Ankunft ohne Kapazitätsgrenze – Fahrt endet am Zielzugang (Einstiegsbeispiel). */
    UNLIMITED("vereinfacht, ohne Kapazitätsgrenze"),
    /** Stellplätze frei/reserviert/belegt; voller Zielparkplatz → Ersatzparkplatz oder Warten. */
    LIMITED("begrenzte Stellplätze");

    private final String label;

    ParkingProfile(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
