package de.verkehrssimulation.walking;

import java.util.List;

/**
 * Fußverkehr eines Szenarios (S12): Grundmenge, die dauerhaft unterwegs ist, und zusätzliche Starts in
 * Zeitfenstern. Die Liste ist fest und damit für Vergleichsläufe identisch.
 *
 * @param baseCount Grundmenge (Referenzstadt 12)
 * @param extra     zusätzliche Fußwegstarts (Sekunde seit Laufbeginn, Startknoten oder {@code null} für reihum)
 */
public record WalkingSetup(int baseCount, List<ExtraStart> extra) {

    /** Zusätzlicher Start: geht einen Weg und verlässt danach den Bereich. */
    public record ExtraStart(long atSecond, String nodeId) {
        public ExtraStart {
            if (atSecond < 0) {
                throw new IllegalArgumentException("Startzeit darf nicht negativ sein.");
            }
        }
    }

    public static final int MAX_BASE = 100;

    public WalkingSetup {
        if (baseCount < 0 || baseCount > MAX_BASE) {
            throw new IllegalArgumentException("Fußgängergrundmenge muss zwischen 0 und " + MAX_BASE + " liegen.");
        }
        extra = extra == null ? List.of() : List.copyOf(extra);
    }

    public static WalkingSetup none() {
        return new WalkingSetup(0, List.of());
    }

    /** {@code count} Starts gleichmäßig im Fenster [{@code fromS}, {@code toS}). */
    public static List<ExtraStart> window(long fromS, long toS, int count) {
        List<ExtraStart> list = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new ExtraStart(fromS + (toS - fromS) * i / Math.max(1, count), null));
        }
        return list;
    }
}
