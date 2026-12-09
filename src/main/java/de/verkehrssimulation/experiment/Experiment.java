package de.verkehrssimulation.experiment;

/**
 * Versuchsszenarien für den Vergleich „fest gegen adaptiv“ (S15, Abschnitt 9.3). Alle Varianten nutzen die
 * Referenzstadt mit der Vergleichskreuzung {@value ExperimentPlan#FOCUS_INTERSECTION}, Start 06:00, Aufwärmzeit 600 s
 * und Messfenster 3.600 s (06:10–07:10).
 */
public enum Experiment {
    /** 15 Fahrzeuge, trocken, keine Sperre, zeitlich gestaffelte Einzelanforderungen beider Richtungen. */
    LOW_TRAFFIC("schwach", "Schwacher Verkehr", 15, 60, 150, 2, false,
            "Anzahl leer angeforderter bzw. übersprungener Phasen, Wartezeiten einzelner Fahrten, Durchsatz bei kleiner Stichprobe"),
    /** 30 Fahrzeuge in Referenzmischung; je vier Durchfahrtsanforderungen drei über die Haupt-, eine über die Nebenrichtung. */
    MAIN_AND_SIDE("hauptachse", "Hauptachse und Nebenstraße", 30, 10, 30, 4, false,
            "Durchschnitt und längste Wartezeit je Richtung, Rückstaulänge und abgeschlossene Fahrten"),
    /** Wie Hauptachse, zusätzlich Sperrung A2→A3 von 06:25 bis 06:40 Uhr mit legaler Umleitung über B1–B2. */
    CONSTRUCTION("baustelle", "Baustelle und Umleitung", 30, 10, 30, 4, false,
            "Beginn und Ende des Staus, Ausweichroute, Zusatzaufwand und Nachwirkungen nach der Freigabe"),
    /** Wie Hauptachse, Nebel ab 06:20 Uhr und ein vorgeplanter Unfall ab 06:30 Uhr auf A4→A3; Zufallsunfälle aktiv (vorbereitet). */
    WEATHER_EMERGENCY("wetter-einsatz", "Wetter und Einsatz", 30, 10, 30, 4, true,
            "Anfahrtszeiten, Ursache des Platzmachens, offene Aufgaben und Einfluss belegter Kreuzungsflächen"),
    /** Wie Hauptachse, aber dichte- und wetterabhängige Zufallsunfälle ausdrücklich aktiviert (vorbereitete Versuchswerte). */
    RANDOM_ACCIDENTS("zufallsunfaelle", "Hauptachse mit Zufallsunfällen", 30, 10, 30, 4, true,
            "Wirkung endogener Störungen; Zahl der Unfälle kann sich zwischen den Läufen unterscheiden");

    private final String key;
    private final String label;
    private final int fleetSize;
    private final int minGapS;
    private final int maxGapS;
    private final int patternLength;
    private final boolean randomAccidents;
    private final String shows;

    Experiment(String key, String label, int fleetSize, int minGapS, int maxGapS, int patternLength, boolean randomAccidents,
               String shows) {
        this.key = key;
        this.label = label;
        this.fleetSize = fleetSize;
        this.minGapS = minGapS;
        this.maxGapS = maxGapS;
        this.patternLength = patternLength;
        this.randomAccidents = randomAccidents;
        this.shows = shows;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public int fleetSize() {
        return fleetSize;
    }

    /** Kleinster und größter Abstand zweier Durchfahrtsanforderungen in s (aus dem Versuchsstartwert gezogen). */
    public int minGapS() {
        return minGapS;
    }

    public int maxGapS() {
        return maxGapS;
    }

    /**
     * Länge des Richtungsmusters: Anforderung k geht in die Nebenrichtung, wenn {@code k mod n = n − 1}, sonst in die
     * Hauptrichtung (n = 4 → drei Haupt, eine Neben; n = 2 → abwechselnd).
     */
    public int patternLength() {
        return patternLength;
    }

    public boolean randomAccidents() {
        return randomAccidents;
    }

    /** Was die Auswertung zeigen soll (Abschnitt 9.3). */
    public String shows() {
        return shows;
    }

    public static Experiment byKey(String key) {
        for (Experiment e : values()) {
            if (e.key.equals(key)) {
                return e;
            }
        }
        StringBuilder known = new StringBuilder();
        for (Experiment e : values()) {
            known.append(known.isEmpty() ? "" : ", ").append(e.key);
        }
        throw new IllegalArgumentException("Unbekannter Versuch '" + key + "' (bekannt: " + known + ")");
    }
}
