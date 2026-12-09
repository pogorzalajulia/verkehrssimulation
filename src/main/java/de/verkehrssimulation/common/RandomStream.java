package de.verkehrssimulation.common;

import java.util.List;
import java.util.Random;

/**
 * Reproduzierbarer, fortsetzbarer Zufallsstrom nach Abschnitt 9.3 des Auftrags.
 *
 * <p>Jede fachliche Entnahme geht durch {@link #nextUnit()}, das genau einen {@code nextDouble()}-Aufruf
 * ausführt und den Zähler erhöht. Zum Fortsetzen genügen daher Startwert, Stromnummer und Zähler:
 * {@link #restore(long, Stream, long)} erzeugt den Strom neu und verwirft genau so viele Werte.</p>
 *
 * <p>Die Darstellung verwendet niemals einen dieser Ströme.</p>
 */
public final class RandomStream {

    /** Version des Ableitungsverfahrens – gehört in jede Speicherdatei. */
    public static final int ALGORITHM_VERSION = 1;

    /** Abstand der Stromstartwerte: {@code Basiswert + 1_000_003L × Stromnummer}. */
    public static final long STREAM_SEED_STEP = 1_000_003L;

    /** Feste, dokumentierte Stromnummern 1–6. */
    public enum Stream {
        FLEET(1), TRIPS(2), PEDESTRIANS(3), WEATHER(4), EVENTS(5), MAP_GENERATION(6);

        private final int number;

        Stream(int number) {
            this.number = number;
        }

        public int number() {
            return number;
        }
    }

    private final long baseSeed;
    private final Stream stream;
    private final Random random;
    private long drawCount;

    private RandomStream(long baseSeed, Stream stream) {
        this.baseSeed = baseSeed;
        this.stream = stream;
        this.random = new Random(streamSeed(baseSeed, stream));
    }

    public static RandomStream create(long baseSeed, Stream stream) {
        return new RandomStream(baseSeed, Require.notNull(stream, "Zufallsstrom"));
    }

    /** Stellt einen gespeicherten Strom wieder her, indem genau {@code drawCount} Werte verworfen werden. */
    public static RandomStream restore(long baseSeed, Stream stream, long drawCount) {
        if (drawCount < 0) {
            throw new IllegalArgumentException("Entnahmezähler darf nicht negativ sein: " + drawCount);
        }
        RandomStream restored = create(baseSeed, stream);
        for (long i = 0; i < drawCount; i++) {
            restored.nextUnit();
        }
        return restored;
    }

    public static long streamSeed(long baseSeed, Stream stream) {
        return baseSeed + STREAM_SEED_STEP * stream.number();
    }

    /** Liefert einen Wert aus [0, 1) und zählt die Entnahme. */
    public double nextUnit() {
        drawCount++;
        return random.nextDouble();
    }

    /** Ganzzahl aus [min, max] (beide eingeschlossen) über {@code min + floor(u × (max − min + 1))}. */
    public int nextIntInclusive(int min, int max) {
        if (max < min) {
            throw new IllegalArgumentException("Leerer Zahlenbereich: " + min + ".." + max);
        }
        long span = (long) max - min + 1;
        return (int) (min + (long) Math.floor(nextUnit() * span));
    }

    /** Auswahl aus einer stabil sortierten Liste: Index {@code floor(u × n)}. */
    public <T> T pick(List<T> sortedCandidates) {
        if (sortedCandidates.isEmpty()) {
            throw new IllegalStateException("Keine Kandidaten für die Zufallsauswahl im Strom " + stream + ".");
        }
        int index = (int) Math.floor(nextUnit() * sortedCandidates.size());
        return sortedCandidates.get(Math.min(index, sortedCandidates.size() - 1));
    }

    public boolean chance(double probability) {
        return nextUnit() < probability;
    }

    public long baseSeed() {
        return baseSeed;
    }

    public Stream stream() {
        return stream;
    }

    public long drawCount() {
        return drawCount;
    }
}
