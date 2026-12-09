package de.verkehrssimulation.walking;

/**
 * Fußgängerampel an einem markierten Übergang (S12, Abschnitt 6.9.1). Fahrzeuge haben Grün, bis eine
 * wartende Person anfordert und mindestens {@value #MIN_VEHICLE_GREEN_S} s Fahrzeuggrün vergangen sind; dann
 * Gelb 3 s, Alles-Rot 2 s, Fußgängergrün {@value #PEDESTRIAN_GREEN_S} s. Danach dürfen keine Personen mehr
 * eintreten; bereits querende beenden ihren Weg, und Fahrzeuge bleiben gesperrt, bis die letzte Person
 * geräumt hat (mindestens {@value #CLEARANCE_MIN_S} s).
 */
public final class CrossingSignal {

    public static final int MIN_VEHICLE_GREEN_S = 20;
    public static final int YELLOW_S = 3;
    public static final int ALL_RED_S = 2;
    public static final int PEDESTRIAN_GREEN_S = 8;
    public static final int CLEARANCE_MIN_S = 2;

    /** Phase der Anlage. */
    public enum Phase {
        VEHICLE_GREEN("Fahrzeuge grün"),
        VEHICLE_YELLOW("Fahrzeuge gelb"),
        ALL_RED("Alles-Rot"),
        PEDESTRIAN_GREEN("Fußgänger grün"),
        CLEARANCE("Räumen – Fahrzeuge rot");

        private final String label;

        Phase(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private Phase phase = Phase.VEHICLE_GREEN;
    private long since;
    private long switches;

    /** Zu Tickbeginn mit Anforderung und Zahl der Personen auf der Querung. */
    public void update(long t, boolean requested, int onCrossing) {
        long in = t - since;
        switch (phase) {
            case VEHICLE_GREEN -> {
                if (requested && in >= MIN_VEHICLE_GREEN_S) {
                    set(Phase.VEHICLE_YELLOW, t);
                }
            }
            case VEHICLE_YELLOW -> {
                if (in >= YELLOW_S) {
                    set(Phase.ALL_RED, t);
                }
            }
            case ALL_RED -> {
                if (in >= ALL_RED_S) {
                    set(Phase.PEDESTRIAN_GREEN, t);
                }
            }
            case PEDESTRIAN_GREEN -> {
                if (in >= PEDESTRIAN_GREEN_S) {
                    set(Phase.CLEARANCE, t);
                }
            }
            case CLEARANCE -> {
                if (onCrossing == 0 && in >= CLEARANCE_MIN_S) {
                    set(Phase.VEHICLE_GREEN, t);
                    switches++;
                }
            }
        }
    }

    private void set(Phase next, long t) {
        phase = next;
        since = t;
    }

    public Phase phase() {
        return phase;
    }

    public long since() {
        return since;
    }

    public boolean vehiclesGreen() {
        return phase == Phase.VEHICLE_GREEN;
    }

    public boolean vehiclesYellow() {
        return phase == Phase.VEHICLE_YELLOW;
    }

    public boolean pedestriansMayEnter() {
        return phase == Phase.PEDESTRIAN_GREEN;
    }

    /** Abgeschlossene Fußgängerumläufe. */
    public long cycles() {
        return switches;
    }
}
