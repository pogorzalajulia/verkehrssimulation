package de.verkehrssimulation.traffic;

/**
 * Betriebsart einer Ampelanlage (Abschnitt 6.3, Interviewpunkt 18): stadtweit voreingestellt, je
 * Kreuzung überschreibbar. Ein Wechsel wird erst an einer sicheren Phasengrenze wirksam.
 */
public enum SignalMode {
    FIXED("fest"),
    ADAPTIVE("adaptiv");

    private final String label;

    SignalMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
