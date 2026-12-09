package de.verkehrssimulation.tests;

import java.util.ArrayList;
import java.util.List;

/**
 * Teststarter ohne Fremdbibliotheken. Startet alle registrierten Fälle, meldet gescheiterte Fälle
 * mit Ursache und beendet sich bei Fehlern mit Status 1.
 *
 * <pre>java -ea -Djava.awt.headless=true -cp "build/main:build/test" de.verkehrssimulation.tests.AllTests [Filter]</pre>
 */
public final class AllTests {

    private AllTests() {
    }

    public static void main(String[] args) {
        String filter = args.length > 0 ? args[0] : "";
        TestRegistry registry = new TestRegistry();
        de.verkehrssimulation.common.CommonTest.register(registry.group("common"));
        de.verkehrssimulation.map.RoadNetworkTest.register(registry.group("map"));
        de.verkehrssimulation.vehicle.MotionModelTest.register(registry.group("vehicle"));
        de.verkehrssimulation.routing.RoutingTest.register(registry.group("routing"));
        de.verkehrssimulation.routing.RerouteTest.register(registry.group("umleitung"));
        de.verkehrssimulation.traffic.TrafficRulesTest.register(registry.group("traffic"));
        de.verkehrssimulation.traffic.SignalAndPriorityTest.register(registry.group("vorfahrt"));
        de.verkehrssimulation.traffic.CongestionTest.register(registry.group("stauerkennung"));
        de.verkehrssimulation.traffic.SensorTest.register(registry.group("sensoren"));
        de.verkehrssimulation.traffic.AdaptiveSignalTest.register(registry.group("adaptiv"));
        de.verkehrssimulation.traffic.EmergencyPriorityTest.register(registry.group("einsatzprioritaet"));
        de.verkehrssimulation.events.EventSystemTest.register(registry.group("ereignisse"));
        de.verkehrssimulation.environment.WeatherTest.register(registry.group("wetter"));
        de.verkehrssimulation.simulation.SimulationTest.register(registry.group("simulation"));
        de.verkehrssimulation.simulation.FleetAndTripsTest.register(registry.group("fahrten"));
        de.verkehrssimulation.simulation.ParkingTest.register(registry.group("parken"));
        de.verkehrssimulation.simulation.IntersectionSimulationTest.register(registry.group("knoten"));
        de.verkehrssimulation.simulation.TrafficFlowTest.register(registry.group("verkehrsfluss"));
        de.verkehrssimulation.simulation.AdaptiveSimulationTest.register(registry.group("ampelbetrieb"));
        de.verkehrssimulation.simulation.IncidentSimulationTest.register(registry.group("ereignisbetrieb"));
        de.verkehrssimulation.simulation.EmergencySimulationTest.register(registry.group("einsatzbetrieb"));
        de.verkehrssimulation.simulation.TransitTest.register(registry.group("linienbetrieb"));
        de.verkehrssimulation.simulation.ActiveModesTest.register(registry.group("rad-und-fussverkehr"));
        de.verkehrssimulation.simulation.MapEditTest.register(registry.group("karteneditor"));
        de.verkehrssimulation.editor.GeneratorTest.register(registry.group("kartengenerator"));
        de.verkehrssimulation.storage.JsonTest.register(registry.group("json"));
        de.verkehrssimulation.storage.MapFileTest.register(registry.group("kartendatei"));
        de.verkehrssimulation.storage.StateFileTest.register(registry.group("zustandsdatei"));
        de.verkehrssimulation.storage.SafeWriteTest.register(registry.group("speichersicherheit"));
        de.verkehrssimulation.storage.ResultFileTest.register(registry.group("ergebnisdatei"));
        de.verkehrssimulation.simulation.ViolationTest.register(registry.group("fehlverhalten"));
        de.verkehrssimulation.simulation.SandboxCommandTest.register(registry.group("sandbox"));
        de.verkehrssimulation.simulation.CodeExampleTest.register(registry.group("codebeispiele"));
        de.verkehrssimulation.statistics.DifferenceTest.register(registry.group("vergleich"));
        de.verkehrssimulation.experiment.ComparisonTest.register(registry.group("vergleich"));
        de.verkehrssimulation.ui.view.ComparisonViewTest.register(registry.group("vergleich"));
        de.verkehrssimulation.ui.view.ViewTest.register(registry.group("ui"));
        de.verkehrssimulation.ui.view.StorageViewTest.register(registry.group("ui"));
        de.verkehrssimulation.ui.view.RunSettingsTest.register(registry.group("ui"));
        de.verkehrssimulation.ui.controller.LoadModeTest.register(registry.group("ui"));
        DocumentationTest.register(registry.group("dokumentation"), registry);

        boolean assertionsEnabled = false;
        assert assertionsEnabled = true;
        System.out.println("Java " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor")
                + "), Assertions " + (assertionsEnabled ? "aktiv" : "inaktiv (Prüfungen laufen trotzdem über Check)"));

        int passed = 0;
        List<String> failures = new ArrayList<>();
        long start = System.nanoTime();
        for (TestRegistry.TestCase test : registry.cases()) {
            if (!filter.isEmpty() && !test.name().contains(filter)) {
                continue;
            }
            long t0 = System.nanoTime();
            try {
                test.body().run();
                passed++;
                System.out.printf("  OK    %-80s %6d ms%n", test.name(), (System.nanoTime() - t0) / 1_000_000);
            } catch (Throwable t) {
                failures.add(test.name() + ": " + t);
                System.out.printf("  FEHLER %s%n         %s%n", test.name(), t);
                StackTraceElement[] trace = t.getStackTrace();
                for (int i = 0; i < Math.min(4, trace.length); i++) {
                    System.out.println("           bei " + trace[i]);
                }
            }
        }
        System.out.printf("%n%d bestanden, %d gescheitert (%.1f s)%n", passed, failures.size(), (System.nanoTime() - start) / 1e9);
        if (!failures.isEmpty()) {
            System.out.println("Gescheiterte Fälle:");
            failures.forEach(f -> System.out.println("  - " + f));
            System.exit(1);
        }
    }
}
