package de.verkehrssimulation.map;

/** Art eines markierten Übergangs für Fußgänger (S12, Abschnitt 6.9). */
public enum CrossingType {
    /** Vorrang für querende und erkennbar querungswillige Personen. */
    ZEBRA("Zebrastreifen"),
    /** Eigene Fußgängerampel; es gelten Freigabe und Räumung. */
    SIGNAL("Fußgängerampel");

    private final String label;

    CrossingType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
