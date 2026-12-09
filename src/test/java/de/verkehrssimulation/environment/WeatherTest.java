package de.verkehrssimulation.environment;

import de.verkehrssimulation.common.RandomStream;
import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.VehicleType;

import java.util.List;

/** S10: Wettertabelle, Wettermodi und Tageslicht (Abschnitt 6.6/6.6.1). */
public final class WeatherTest {

    private WeatherTest() {
    }

    public static void register(TestRegistry r) {
        r.add("Wettertabelle: Regen 50 km/h → 42,5 km/h und 3,0 → 2,25 m/s²; Schnee und Glätte bremsen verschieden", () -> {
            Check.near(42.5, 50.0 * Weather.RAIN.speedFactor(), 1e-9, "freies Zieltempo bei Regen");
            Check.near(2.25, VehicleType.CAR.serviceBrakeMps2() * Weather.RAIN.brakeFactor(), 1e-9, "Betriebsbremsung Pkw");
            Check.isTrue(Weather.SNOW.brakeFactor() != Weather.ICE.brakeFactor(), "Schnee ≠ Glätte");
            Check.near(1.0, Weather.FOG.brakeFactor(), 0.0, "Nebel: trockene Fahrbahn");
            Check.near(35.0, Weather.FOG.visibilityM(), 0.0, "Nebelsicht");
            Check.isTrue(Weather.FOG.fog() && !Weather.RAIN.fog(), "nur Nebel wirkt auf Sensoren");
            double v = Units.kmhToMps(50);
            double snow = v * v / (2 * VehicleType.CAR.serviceBrakeMps2() * Weather.SNOW.brakeFactor());
            double ice = v * v / (2 * VehicleType.CAR.serviceBrakeMps2() * Weather.ICE.brakeFactor());
            Check.near(58.45, snow, 0.01, "Bremsweg Schnee aus 50 km/h");
            Check.near(107.17, ice, 0.01, "Bremsweg Glätte aus 50 km/h");
        });
        r.add("Wetterplan: Wechsel genau zu den Planzeiten, aufsteigend und höchstens einer je Zeitpunkt", () -> {
            WeatherController c = new WeatherController(WeatherSetup.plan(Weather.CLEAR, 10L, Weather.RAIN, 20L, Weather.SNOW),
                    RandomStream.create(42, RandomStream.Stream.WEATHER));
            Check.isTrue(c.update(9) == null, "vor dem ersten Eintrag");
            Check.equal(Weather.RAIN, c.update(10).to(), "t = 10");
            Check.isTrue(c.update(11) == null, "kein erneuter Wechsel");
            Check.equal(Weather.SNOW, c.update(20).to(), "t = 20");
            Check.equal(0L, c.draws(), "Planmodus zieht keine Zufallswerte");
            Check.throwsException(IllegalArgumentException.class,
                    () -> WeatherSetup.plan(Weather.CLEAR, 20L, Weather.RAIN, 20L, Weather.SNOW), "zwei Einträge je Zeitpunkt");
            Check.throwsException(IllegalArgumentException.class,
                    () -> WeatherSetup.plan(Weather.CLEAR, 30L, Weather.RAIN, 20L, Weather.SNOW), "absteigend");
        });
        r.add("Zufallswechsel: Prüfung alle 900 s mit zwei Ziehungen; dieselbe Folge bei gleichem Startwert", () -> {
            WeatherController a = new WeatherController(WeatherSetup.random(Weather.CLEAR), RandomStream.create(7, RandomStream.Stream.WEATHER));
            WeatherController b = new WeatherController(WeatherSetup.random(Weather.CLEAR), RandomStream.create(7, RandomStream.Stream.WEATHER));
            for (long t = 0; t <= 9000; t++) {
                WeatherController.Change ca = a.update(t);
                WeatherController.Change cb = b.update(t);
                Check.equal(ca == null ? null : ca.to(), cb == null ? null : cb.to(), "gleiche Folge bei t = " + t);
                if (ca != null) {
                    Check.equal(0L, t % 900, "nur an Prüfzeitpunkten");
                    Check.isTrue(ca.from() != ca.to(), "eine der vier anderen Wetterarten");
                }
            }
            Check.equal(20L, a.draws(), "zehn Prüfungen × zwei Werte");
        });
        r.add("Manueller Eingriff stellt den Modus auf „manuell“; spätere Planeinträge wirken nicht mehr", () -> {
            WeatherController c = new WeatherController(WeatherSetup.plan(Weather.CLEAR, 10L, Weather.RAIN, 20L, Weather.SNOW),
                    RandomStream.create(42, RandomStream.Stream.WEATHER));
            Check.equal(Weather.FOG, c.setManual(10, Weather.FOG).to(), "Befehl zu Tickbeginn");
            Check.equal(WeatherMode.MANUAL, c.mode(), "Modus manuell");
            Check.isTrue(c.update(10) == null && c.update(20) == null, "Plan ab der Befehlsgrenze abgeschaltet");
            Check.equal(Weather.FOG, c.current(), "bis zur nächsten Bedienaktion");
            Check.equal(List.of("manuell"), c.history().stream().map(WeatherController.Change::cause).toList(), "Protokoll");
        });
        r.add("Tageslicht: 06:00–08:00 und 18:00–20:00 stufenlos, getrennt vom Wetter", () -> {
            Check.near(0.0, Daylight.brightness(5 * 3600 + 3599), 0.0, "05:59:59 dunkel");
            Check.near(0.0, Daylight.brightness(6 * 3600), 0.0, "06:00 Beginn");
            Check.near(0.5, Daylight.brightness(7 * 3600), 1e-12, "07:00 halb");
            Check.near(1.0, Daylight.brightness(8 * 3600), 0.0, "08:00 hell");
            Check.near(1.0, Daylight.brightness(12 * 3600), 0.0, "Mittag");
            Check.near(0.5, Daylight.brightness(19 * 3600), 1e-12, "19:00 halb");
            Check.near(0.0, Daylight.brightness(20 * 3600), 0.0, "20:00 dunkel");
        });
    }
}
