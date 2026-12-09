package de.verkehrssimulation.vehicle;

import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

public final class MotionModelTest {

    private MotionModelTest() {
    }

    /** Integriert {@code subSteps} Schritte und liefert {Position, Geschwindigkeit}. */
    private static double[] integrate(double position, double speed, double acceleration, double seconds, int subSteps) {
        double dt = 1.0 / subSteps;
        int steps = (int) Math.round(seconds * subSteps);
        for (int i = 0; i < steps; i++) {
            MotionModel.Step s = MotionModel.advance(speed, acceleration, dt);
            position += s.distanceM();
            speed = s.newSpeedMps();
        }
        return new double[] {position, speed};
    }

    public static void register(TestRegistry r) {
        r.add("8 m/s ab 25 m: nach 1 s 33 m, nach 2 s 41 m (je 10 Subschritte)", () -> {
            double[] one = integrate(25, 8, 0, 1, 10);
            Check.near(33.0, one[0], 1e-9, "nach 1 s");
            double[] two = integrate(one[0], one[1], 0, 1, 10);
            Check.near(41.0, two[0], 1e-9, "nach 2 s");
        });
        r.add("Stehendes Fahrzeug ohne Beschleunigung bleibt stehen", () -> {
            double[] s = integrate(17.5, 0, 0, 5, 10);
            Check.near(17.5, s[0], 0.0, "Position");
            Check.near(0.0, s[1], 0.0, "Geschwindigkeit");
        });
        r.add("12 m/s mit −6 m/s²: 12 m im 3-s-Fenster, Stillstand nach 2 s", () -> {
            double[] two = integrate(0, 12, -6, 2, 10);
            Check.near(12.0, two[0], 1e-9, "Strecke nach 2 s");
            Check.near(0.0, two[1], 1e-12, "steht nach 2 s");
            double[] three = integrate(two[0], two[1], -6, 1, 10);
            Check.near(12.0, three[0], 1e-9, "bleibt in der dritten Sekunde stehen");
        });
        r.add("Stillstand innerhalb eines Schritts: kein Rückwärtsfahren", () -> {
            MotionModel.Step s = MotionModel.advance(1.0, -7.0, 1.0);
            Check.near(0.0, s.newSpeedMps(), 0.0, "Endgeschwindigkeit");
            Check.near(1.0 / 14.0, s.distanceM(), 1e-12, "v²/(2b)");
        });
        r.add("Ungültige Werte werden abgewiesen", () -> {
            Check.throwsException(IllegalArgumentException.class, () -> MotionModel.advance(-1, 0, 0.1), "negative Geschwindigkeit");
            Check.throwsException(IllegalArgumentException.class, () -> MotionModel.advance(1, Double.NaN, 0.1), "NaN");
            Check.throwsException(IllegalArgumentException.class, () -> MotionModel.advance(1, 0, 0), "dt = 0");
        });
        r.add("Anhalteweg und Umkehrung passen zusammen", () -> {
            double d = MotionModel.stoppingDistance(13.9, 1.0, 3.0);
            Check.near(13.9 + 13.9 * 13.9 / 6.0, d, 1e-9, "v·t + v²/2b");
            Check.near(13.9, MotionModel.maxSpeedToStopWithin(d, 1.0, 3.0), 1e-9, "Umkehrung");
        });
        r.add("IDM: Gleichgewichtsabstand s0 + v·T (10 m/s → 22 m)", () -> {
            IntelligentDriverModel idm = new IntelligentDriverModel();
            double a = idm.acceleration(new CarFollowingModel.Situation(10, 1e6, 22, 10, 2.4, 3.0, 2.0, 2.0));
            Check.near(0.0, a, 1e-6, "keine Beschleunigung bei Wunschabstand und sehr hohem Wunschtempo");
            double closer = idm.acceleration(new CarFollowingModel.Situation(10, 1e6, 15, 10, 2.4, 3.0, 2.0, 2.0));
            Check.isTrue(closer < 0, "zu nah → bremsen");
            double free = idm.acceleration(new CarFollowingModel.Situation(0, 13.9, Double.POSITIVE_INFINITY, 0, 2.4, 3.0, 2.0, 2.0));
            Check.near(2.4, free, 1e-12, "Anfahren mit Typbeschleunigung");
        });
        r.add("Katalog: zehn Typen mit den Werten aus 5.2.1", () -> {
            Check.equal(10, VehicleType.values().length, "Anzahl");
            Check.near(130 / 3.6, VehicleType.CAR.maxSpeedMps(), 1e-12, "Pkw 130 km/h");
            Check.near(30.0, VehicleType.TRAM.lengthM(), 0, "Straßenbahn 30 m");
            Check.equal(60, VehicleType.BUS.passengerCapacity(), "Bus 60 Plätze");
            Check.equal("ASD", VehicleType.TOW_TRUCK.shortCode(), "Kürzel");
            Check.isTrue(VehicleType.POLICE.isEmergencyType() && !VehicleType.BUS.isEmergencyType(), "Einsatzrolle");
            for (VehicleType t : VehicleType.values()) {
                Check.isTrue(t.emergencyBrakeMps2() > t.serviceBrakeMps2(), t + ": Notbremse stärker");
            }
        });
    }
}
