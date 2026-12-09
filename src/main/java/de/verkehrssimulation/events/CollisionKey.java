package de.verkehrssimulation.events;

/**
 * Stabiler Schlüssel eines erkannten Kontakts aus den beteiligten IDs und dem Kontaktbeginn
 * (Abschnitt 6.5.1). Solange derselbe Kontakt besteht, führt jede weitere Erkennung zu diesem
 * Schlüssel und damit zur selben Unfall-ID; es entstehen keine identischen Folgeunfälle.
 */
public record CollisionKey(int lowerVehicleId, int higherVehicleId, long contactStartTick) {

    public CollisionKey {
        if (lowerVehicleId <= 0 || higherVehicleId <= lowerVehicleId) {
            throw new IllegalArgumentException("Kontakt braucht zwei verschiedene Fahrzeuge, kleinere ID zuerst: "
                    + lowerVehicleId + "/" + higherVehicleId);
        }
    }

    public static CollisionKey of(int a, int b, long contactStartTick) {
        return new CollisionKey(Math.min(a, b), Math.max(a, b), contactStartTick);
    }

    /** Paarschlüssel ohne Zeit, z. B. „3/7“ – dient zum Wiederfinden eines fortbestehenden Kontakts. */
    public String pair() {
        return lowerVehicleId + "/" + higherVehicleId;
    }

    @Override
    public String toString() {
        return "V" + lowerVehicleId + "/V" + higherVehicleId + " ab t = " + contactStartTick + " s";
    }
}
