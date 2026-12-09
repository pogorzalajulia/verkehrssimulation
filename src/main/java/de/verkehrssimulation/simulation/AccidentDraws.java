package de.verkehrssimulation.simulation;

/**
 * Herkunft der Zufallswerte eines Zufallsunfallversuchs (Abschnitte 6.6.1 und 9.3).
 */
public enum AccidentDraws {
    /** Je gültigem Versuch drei Werte aus dem Ereignisstrom (Strom 5); die Zahl der Ziehungen hängt vom Verkehr ab. */
    STREAM("Ereignisstrom je gültigem Versuch"),
    /**
     * Vorbereitete Werte je Straße und Versuchszeitpunkt: Für jeden Prüftick und jede Straße stehen die drei Werte vor dem
     * Lauf fest (abgeleitet aus Startwert, Tick und Straßen-ID). Eine Straße erhält damit in beiden Läufen eines
     * Vergleichspaares denselben Versuchswert – auch wenn sich in einem Lauf gerade kein Fahrzeug dort befindet; ob der
     * Versuch auslöst, hängt weiter vom Verkehr ab.
     */
    PREPARED("vorbereitet je Straße und Versuchszeitpunkt");

    private final String label;

    AccidentDraws(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Die drei vorbereiteten Werte (Auslösung, Fahrzeugwahl, Schwere) für Straße und Tick. */
    public static double[] prepared(long seed, long tick, String roadId) {
        long mix = de.verkehrssimulation.common.RandomStream.streamSeed(seed, de.verkehrssimulation.common.RandomStream.Stream.EVENTS)
                ^ (tick * 0x9E3779B97F4A7C15L) ^ ((long) roadId.hashCode() * 0xC2B2AE3D27D4EB4FL);
        java.util.Random r = new java.util.Random(mix);
        return new double[] {r.nextDouble(), r.nextDouble(), r.nextDouble()};
    }
}
