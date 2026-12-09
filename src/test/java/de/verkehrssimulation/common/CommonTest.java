package de.verkehrssimulation.common;

import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.List;

public final class CommonTest {

    private CommonTest() {
    }

    public static void register(TestRegistry r) {
        r.add("5 km/h entsprechen 5/3,6 m/s", () -> {
            Check.near(5.0 / 3.6, Units.kmhToMps(5.0), 1e-12, "Umrechnung");
            Check.near(50.0, Units.mpsToKmh(Units.kmhToMps(50.0)), 1e-12, "Rundlauf");
        });
        r.add("Tageszeit wird aus ganzen Sekunden formatiert", () -> {
            Check.equal("06:00:00", Units.formatTimeOfDay(21_600), "Start");
            Check.equal("00:00:05", Units.formatTimeOfDay(86_405), "Tageswechsel");
        });
        r.add("Zufallsstrom: gleicher Startwert, gleiche Folge; Fortsetzung über Zähler", () -> {
            RandomStream a = RandomStream.create(42, RandomStream.Stream.TRIPS);
            RandomStream b = RandomStream.create(42, RandomStream.Stream.TRIPS);
            for (int i = 0; i < 5; i++) {
                Check.equal(a.nextUnit(), b.nextUnit(), "Wert " + i);
            }
            RandomStream restored = RandomStream.restore(42, RandomStream.Stream.TRIPS, a.drawCount());
            Check.equal(a.nextUnit(), restored.nextUnit(), "Fortsetzung");
            Check.equal(6L, restored.drawCount(), "Zähler");
        });
        r.add("Zufallsströme sind getrennt (Strom 1 ≠ Strom 2)", () -> {
            double fleet = RandomStream.create(42, RandomStream.Stream.FLEET).nextUnit();
            double trips = RandomStream.create(42, RandomStream.Stream.TRIPS).nextUnit();
            Check.isTrue(fleet != trips, "verschiedene Startwerte je Strom");
            Check.equal(42 + 1_000_003L * 2, RandomStream.streamSeed(42, RandomStream.Stream.TRIPS), "Stromstartwert");
        });
        r.add("Zufällige Flottengröße 15 + floor(36u) liegt in [15, 50]", () -> {
            RandomStream s = RandomStream.create(7, RandomStream.Stream.FLEET);
            for (int i = 0; i < 2000; i++) {
                int n = s.nextIntInclusive(15, 50);
                Check.isTrue(n >= 15 && n <= 50, "Bereich: " + n);
            }
        });
        r.add("Auswahl aus leerer Liste ist ein benannter Fall", () -> {
            RandomStream s = RandomStream.create(1, RandomStream.Stream.PEDESTRIANS);
            Check.throwsException(IllegalStateException.class, () -> s.pick(List.of()), "leere Liste");
        });
        r.add("Konfiguration prüft Subschritte und Abstände", () -> {
            SimulationConfig d = SimulationConfig.defaults();
            Check.equal(10, d.subStepsPerSecond(), "Standard 10");
            Check.equal(42L, d.seed(), "Startwert 42");
            Check.equal(21_600, d.startSecondOfDay(), "06:00");
            Check.throwsException(IllegalArgumentException.class, () -> d.withSubStepsPerSecond(0), "0 Subschritte");
            Check.throwsException(IllegalArgumentException.class, () -> d.withSubStepsPerSecond(101), "101 Subschritte");
            Check.throwsException(IllegalArgumentException.class, () -> d.withGaps(0.1, 2), "Standabstand zu klein");
            Check.near(0.05, d.withSubStepsPerSecond(20).subStepSeconds(), 1e-12, "20 Subschritte");
        });
        r.add("IDs werden geprüft", () -> {
            Check.isTrue(Require.isValidId("AB-0"), "AB-0");
            Check.isTrue(Require.isValidId("m:W-K-0:K-O-0"), "Bewegungs-ID");
            Check.isFalse(Require.isValidId("mit Leerzeichen"), "Leerzeichen");
            Check.isFalse(Require.isValidId(""), "leer");
        });
    }
}
