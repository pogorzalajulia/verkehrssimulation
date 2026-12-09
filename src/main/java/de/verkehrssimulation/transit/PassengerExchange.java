package de.verkehrssimulation.transit;

import de.verkehrssimulation.map.AccessClass;

/**
 * Fahrgastwechsel als Anzahlen (S12, Abschnitt 6.8.1): erst aussteigen, dann höchstens so viele einsteigen,
 * wie Plätze frei sind; übrige Personen warten auf die nächste Verbindung.
 *
 * <p>Haltezeit Bus: {@code 8 + Aussteiger + 2 × Einsteiger} s; Straßenbahn:
 * {@code 12 + aufrunden((Aussteiger + Einsteiger) / 2)} s. Beispiel: Bus mit 56 von 60 Plätzen, 8 Aussteiger,
 * 20 Wartende → 12 steigen ein, 8 warten weiter, 60 an Bord, 8 + 8 + 24 = 40 s.</p>
 */
public final class PassengerExchange {

    /** Grundhalt Bus bzw. Straßenbahn (s). */
    public static final int BUS_BASE_S = 8;
    public static final int TRAM_BASE_S = 12;

    /** Ergebnis eines Halts. */
    public record Result(int onBoardBefore, int alighting, int boarding, int waitingBefore, int stillWaiting,
                         int onBoardAfter, int capacity, long dwellS) {

        /** Durch die Kapazität zurückgelassene Personen (nicht: Halt ohne Wartende). */
        public int leftBehind() {
            return stillWaiting;
        }
    }

    private PassengerExchange() {
    }

    /**
     * @param alightingWanted gewünschte Aussteiger; begrenzt auf die tatsächlich an Bord Befindlichen
     */
    public static Result exchange(AccessClass mode, int onBoard, int alightingWanted, int waiting, int capacity) {
        if (onBoard < 0 || alightingWanted < 0 || waiting < 0 || capacity <= 0 || onBoard > capacity) {
            throw new IllegalArgumentException("ungültige Fahrgastzahlen: an Bord " + onBoard + ", aussteigen "
                    + alightingWanted + ", wartend " + waiting + ", Kapazität " + capacity);
        }
        int alighting = Math.min(onBoard, alightingWanted);
        int afterAlighting = onBoard - alighting;
        int boarding = Math.min(waiting, capacity - afterAlighting);
        return new Result(onBoard, alighting, boarding, waiting, waiting - boarding, afterAlighting + boarding, capacity,
                dwellSeconds(mode, alighting, boarding));
    }

    public static long dwellSeconds(AccessClass mode, int alighting, int boarding) {
        if (mode == AccessClass.TRAM) {
            return TRAM_BASE_S + (alighting + boarding + 1) / 2;
        }
        return BUS_BASE_S + alighting + 2L * boarding;
    }

    /** Aussteiger aus dem Anteil (abgerundet) der tatsächlich an Bord Befindlichen; am Linienende alle. */
    public static int alighting(int onBoard, double share, boolean lineEnd) {
        return lineEnd ? onBoard : (int) Math.floor(onBoard * share + 1e-9);
    }
}
