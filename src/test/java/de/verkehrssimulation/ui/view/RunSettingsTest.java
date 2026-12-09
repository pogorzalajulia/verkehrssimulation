package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.simulation.DayProfile;
import de.verkehrssimulation.simulation.ParkingProfile;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.List;
import java.util.Map;

/** Interviewpunkt 78: Einhaltung des Straßenlimits über die Laufeinstellungen zuschaltbar, Fahrzeuglimit bleibt wirksam. */
public final class RunSettingsTest {

    private RunSettingsTest() {
    }

    private static double maxSpeedOn(Scenario s, String roadId) {
        Simulation sim = s.createSimulation();
        double max = 0;
        for (int t = 0; t < 60; t++) {
            sim.run(1);
            for (var v : sim.snapshot().vehicles()) {
                if (roadId.equals(v.roadId())) {
                    max = Math.max(max, v.speedMps());
                }
            }
        }
        return max;
    }

    public static void register(TestRegistry r) {
        r.add("Laufeinstellungen: Straßenlimit abschaltbar – dann gilt nur das Fahrzeuglimit, eingeschaltet das Straßenlimit", () -> {
            Scenario base = new Scenario("limit", "Limitprobe", null, SampleMaps.starterCrossing(), SimulationConfig.defaults()
                    .withRandomAccidents(false), DayProfile.REFERENCE, null, List.of(new Scenario.VehicleSpawn(VehicleType.CAR,
                    DrivingProfile.REGULAR, "ziel-W", "ziel-O", 1, List.of(), "Probe")), WeatherSetup.clear(), List.of(), List.of(),
                    WalkingSetup.none());
            double limit = base.network().road("K-O").speedLimitMps();
            Scenario on = RunSettingsDialog.apply(base, "08:00", 10, "42", 30, false, Map.of(), 0, 300, ParkingProfile.LIMITED, true);
            Scenario off = RunSettingsDialog.apply(base, "08:00", 10, "42", 30, false, Map.of(), 0, 300, ParkingProfile.LIMITED, false);
            Check.isTrue(on.config().respectRoadLimits(), "eingeschaltet übernommen");
            Check.isFalse(off.config().respectRoadLimits(), "ausgeschaltet übernommen");
            double withLimit = maxSpeedOn(on, "K-O");
            double without = maxSpeedOn(off, "K-O");
            Check.isTrue(withLimit <= limit + 1e-6, "mit Straßenlimit höchstens " + limit + " m/s (war " + withLimit + ")");
            Check.isTrue(without > limit + 1.0, "ohne Straßenlimit schneller (" + without + " m/s)");
            Check.isTrue(without <= VehicleType.CAR.maxSpeedMps() + 1e-6, "Fahrzeuglimit bleibt wirksam");
        });

        r.add("Laufeinstellungen (S16): Stand- und Zeitabstand einstellbar, Wetter manuell oder mit automatischem Zufallswechsel", () -> {
            Scenario base = de.verkehrssimulation.simulation.ScenarioLibrary.byId(de.verkehrssimulation.simulation.ScenarioLibrary.TEACHING_ID);
            List<String> choices = RunSettingsDialog.weatherChoices(base);
            Check.equal(7, choices.size(), "Szenario, fünf feste Wetter, Zufallswechsel");
            Check.contains(choices.get(0), "wie im Szenario", "Vorgabe");
            Scenario s = RunSettingsDialog.apply(base, "06:00", 10, "42", 30, false, Map.of(), 12, 300, ParkingProfile.LIMITED, true,
                    3.0, 1.5, 2);
            Check.near(3.0, s.config().standstillGapM(), 0.0, "Standabstand 3 m");
            Check.near(1.5, s.config().timeGapS(), 0.0, "Zeitabstand 1,5 s");
            Check.equal(de.verkehrssimulation.environment.Weather.RAIN, s.weather().initial(), "manuell Regen");
            Check.equal(de.verkehrssimulation.environment.WeatherMode.MANUAL, s.weather().mode(), "manuell");
            Scenario random = RunSettingsDialog.apply(base, "06:00", 10, "42", 30, false, Map.of(), 12, 300, ParkingProfile.LIMITED, true,
                    2.0, 2.0, 6);
            Check.equal(de.verkehrssimulation.environment.WeatherMode.RANDOM, random.weather().mode(), "automatischer Wechsel");
            Simulation sim = random.createSimulation();
            sim.run(2700);
            Check.isTrue(sim.logEntries().stream().anyMatch(e -> e.message().contains("Wetter")), "Wetterprüfungen im Lauf");
            Check.equal(base.weather(), RunSettingsDialog.apply(base, "06:00", 10, "42", 30, false, Map.of(), 12, 300,
                    ParkingProfile.LIMITED, true, 2.0, 2.0, 0).weather(), "„wie im Szenario“ lässt das Wetter unverändert");
            Check.throwsException(IllegalArgumentException.class, () -> RunSettingsDialog.apply(base, "06:00", 10, "42", 30, false,
                    Map.of(), 12, 300, ParkingProfile.LIMITED, true, 0.2, 2.0, 0), "Standabstand unter 0,5 m abgewiesen");
        });
    }
}
