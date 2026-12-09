package de.verkehrssimulation.ui.controller;

import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

/** Interviewpunkte 91/92 (S16): Verhalten unter Last, Voreinstellung „Genauigkeit“ ohne ausgelassene Schritte. */
public final class LoadModeTest {

    private LoadModeTest() {
    }

    public static void register(TestRegistry r) {
        r.add("Unter Last: Voreinstellung „Genauigkeit“ rechnet alle fälligen Ticks nach; „Darstellung bevorzugen“ höchstens 5, Rest verworfen", () -> {
            for (int due = 0; due <= 40; due++) {
                Check.equal(due, SimulationController.executableTicks(due, LoadMode.ACCURACY), "Genauigkeit, fällig " + due);
                Check.equal(Math.min(due, 5), SimulationController.executableTicks(due, LoadMode.PREFER_DISPLAY), "Darstellung, fällig " + due);
            }
            Check.equal(5, SimulationController.MAX_CATCH_UP_TICKS, "höchstens fünf nachgeholte Ticks je Aufruf");
            SimulationController controller = new SimulationController(ScenarioLibrary.byId(ScenarioLibrary.STARTER_ID));
            try {
                Check.equal(LoadMode.ACCURACY, controller.loadMode(), "Voreinstellung");
                Check.equal(0L, controller.droppedTicks(), "nichts verworfen");
            } finally {
                controller.shutdown();
            }
        });
    }
}
