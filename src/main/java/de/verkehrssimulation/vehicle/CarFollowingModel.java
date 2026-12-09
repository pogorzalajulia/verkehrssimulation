package de.verkehrssimulation.vehicle;

/**
 * Austauschbare Strategie für die Längsregelung: Aus der Situation vor dem Fahrzeug ergibt sich
 * die gewünschte Beschleunigung. Die Begrenzung auf Typwerte, Notbremsung und Streckenprüfung
 * übernimmt der Simulationskern – eine Strategie liefert nur die Absicht.
 */
public interface CarFollowingModel {

    /**
     * Beschreibt die Lage aus Sicht des Fahrzeugs (alle Werte in m, m/s, m/s², s).
     *
     * @param speedMps         eigene Geschwindigkeit
     * @param desiredSpeedMps  freies Zieltempo (Typ, Limit, Profil, Wetter)
     * @param gapM             Abstand Front bis Hindernis (Heck des Vordermanns bzw. virtuelles
     *                         Hindernis an der Haltelinie); {@code +∞} ohne Hindernis
     * @param obstacleSpeedMps Geschwindigkeit des Hindernisses (0 für Haltelinien)
     * @param maxAccelerationMps2 Typbeschleunigung
     * @param comfortableDecelerationMps2 Betriebsbremsung (bereits mit Wetterfaktor)
     * @param standstillGapM   Standabstand s₀
     * @param timeGapS         gewünschter Zeitabstand T
     */
    record Situation(double speedMps, double desiredSpeedMps, double gapM, double obstacleSpeedMps,
                     double maxAccelerationMps2, double comfortableDecelerationMps2,
                     double standstillGapM, double timeGapS) {
    }

    double acceleration(Situation situation);

    String name();
}
