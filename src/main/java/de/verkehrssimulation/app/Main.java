package de.verkehrssimulation.app;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.ui.controller.SimulationController;
import de.verkehrssimulation.ui.view.MainWindow;
import de.verkehrssimulation.ui.view.Selection;
import de.verkehrssimulation.ui.view.SimulationView;
import de.verkehrssimulation.ui.view.ViewMode;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Einstiegspunkt und Verdrahtung. Ohne Argumente öffnet sich die Einstiegskarte pausiert.
 *
 * <pre>
 *   java -cp build/main de.verkehrssimulation.app.Main
 *   java -cp build/main de.verkehrssimulation.app.Main --headless 300            # Lauf ohne Fenster
 *   java -Djava.awt.headless=true -cp build/main de.verkehrssimulation.app.Main \
 *        --render bild.png --seconds 20 [--analysis] [--select 3]                 # Bild der Ansicht
 *        [--scenario ID] [--focus K --scale 2.5]                                 # Ausschnitt um Knoten K
 *   java -cp build/main de.verkehrssimulation.app.Main --headless 600 \
 *        [--save-state stand.json] [--save-result ergebnis.json] [--save-map karte.json] # Dateien schreiben (S14)
 *   java -cp build/main de.verkehrssimulation.app.Main --check-state stand.json [--headless 120] # laden, prüfen, fortsetzen
 *   java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42-46 --save-result v.json # Vergleich (S15)
 * </pre>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        String scenarioId = option(args, "--scenario", ScenarioLibrary.STARTER_ID);
        Scenario scenario = ScenarioLibrary.byId(scenarioId);
        if (has(args, "--compare")) {
            compare(args);
            return;
        }
        if (has(args, "--check-state")) {
            Simulation loaded = checkState(java.nio.file.Path.of(option(args, "--check-state", "stand.json")));
            if (has(args, "--headless")) {
                runHeadless(loaded, Long.parseLong(option(args, "--headless", "120")), args);
            }
            return;
        }
        if (has(args, "--headless")) {
            runHeadless(scenario.createSimulation(), Long.parseLong(option(args, "--headless", "300")), args);
            return;
        }
        if (has(args, "--render")) {
            render(scenario, option(args, "--render", "ansicht.png"), Long.parseLong(option(args, "--seconds", "20")),
                    has(args, "--analysis"), option(args, "--select", null), option(args, "--focus", null),
                    Double.parseDouble(option(args, "--scale", "2.5")));
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException ignored) {
                // Standard-Look-and-Feel bleibt aktiv.
            }
            SimulationController controller = new SimulationController(scenario);
            MainWindow window = new MainWindow(controller, title());
            window.setVisible(true);
        });
    }

    static String title() {
        Properties p = new Properties();
        try (InputStream in = Main.class.getResourceAsStream("version.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (IOException ignored) {
            // Titel ohne Version
        }
        return p.getProperty("name", "Verkehrssimulation") + " " + p.getProperty("version", "");
    }

    /**
     * Automatischer Vergleich fest gegen adaptiv ohne Fenster (S15): {@code --compare hauptachse [--seeds 42-46]
     * [--save-result vergleich.json]}.
     */
    private static void compare(String[] args) throws de.verkehrssimulation.storage.StorageException {
        de.verkehrssimulation.experiment.Experiment e = de.verkehrssimulation.experiment.Experiment.byKey(option(args, "--compare", "hauptachse"));
        String seedText = option(args, "--seeds", "42");
        java.util.List<Long> seeds = new java.util.ArrayList<>();
        if (seedText.contains("-")) {
            String[] range = seedText.split("-");
            for (long s = Long.parseLong(range[0]); s <= Long.parseLong(range[1]); s++) {
                seeds.add(s);
            }
        } else {
            for (String s : seedText.split(",")) {
                seeds.add(Long.parseLong(s.trim()));
            }
        }
        long t0 = System.nanoTime();
        de.verkehrssimulation.statistics.Comparison c = de.verkehrssimulation.experiment.ComparisonRunner.compare(e, seeds,
                de.verkehrssimulation.storage.ProgramInfo.text(), de.verkehrssimulation.storage.ProgramInfo.now(),
                de.verkehrssimulation.experiment.ComparisonRunner.printer(System.out::println));
        System.out.printf("Vergleich „%s“, %d Paar(e) in %.1f s Rechenzeit; Differenz = adaptiv − fest%n", e.label(), c.pairs().size(),
                (System.nanoTime() - t0) / 1e9);
        for (String id : java.util.List.of("averageWaitingTime", "averageTravelTime", "mainWait", "sideWait", "mainMaxWait", "sideMaxWait",
                "throughput", "completedTrips", "waitingAtEnd", "averageSpeed", "emptyGreen", "restSeconds", "reroutes", "closureReroutes",
                "accidents", "expectedRandomAccidents", "emergencyResponse", "hinderedArrivals", "emergencyYields")) {
            de.verkehrssimulation.statistics.Comparison.Summary s = c.summary(id);
            if (s == null) {
                continue;
            }
            StringBuilder line = new StringBuilder(Units.format("  %-52s", s.label()));
            for (de.verkehrssimulation.statistics.Comparison.Pair p : c.pairs()) {
                de.verkehrssimulation.statistics.Comparison.Difference d = p.difference(id);
                line.append(" | ").append(p.seed()).append(": ").append(num(d.fixed(), "%.2f")).append(" → ").append(num(d.adaptive(), "%.2f"))
                        .append(" (").append(num(d.difference(), "%+.2f")).append(")");
            }
            line.append(s.pairs() == 0 ? " | keine Stichprobe" : " | Mittel " + num(s.meanDifference(), "%+.2f") + " " + s.unit() + ", Spanne "
                    + num(s.minDifference(), "%+.2f") + " … " + num(s.maxDifference(), "%+.2f"));
            System.out.println(line);
        }
        if (has(args, "--save-result")) {
            var out = new de.verkehrssimulation.storage.ProjectFiles().saveComparison(java.nio.file.Path.of(option(args, "--save-result",
                    "vergleich.json")), c);
            System.out.println("Vergleich gespeichert: " + out.target() + " (" + out.bytes() / 1024 + " KiB)");
        }
    }

    /** Lädt einen Stand, rechnet ihn nach, vergleicht ihn mit dem gespeicherten Abbild und meldet das Ergebnis (S14). */
    private static Simulation checkState(java.nio.file.Path file) throws de.verkehrssimulation.storage.StorageException {
        de.verkehrssimulation.storage.ProjectFiles files = new de.verkehrssimulation.storage.ProjectFiles();
        de.verkehrssimulation.storage.StateCodec.Document doc = files.readState(file);
        long t0 = System.nanoTime();
        Simulation sim = files.loadState(file, null);
        System.out.printf("Stand geprüft: %s – nachgerechnet bis Tick %d in %.2f s, Abbild identisch (%d Journaleinträge, "
                        + "%d ausstehende Befehle)%n", doc.summary().describe(), sim.clock().tick(), (System.nanoTime() - t0) / 1e9,
                doc.journal().size(), doc.pending().size());
        return sim;
    }

    private static void runHeadless(Simulation sim, long seconds, String[] args) throws de.verkehrssimulation.storage.StorageException {
        long t0 = System.nanoTime();
        long startTick = sim.clock().tick();
        sim.run(seconds);
        SimulationSnapshot s = sim.snapshot();
        SimulationSnapshot.Stats st = s.stats();
        System.out.printf("Szenario %s, %d s simuliert in %.2f s Rechenzeit, Uhrzeit %s%n",
                sim.origin() == null ? "?" : sim.origin().id(), seconds, (System.nanoTime() - t0) / 1e9, s.timeOfDayText());
        de.verkehrssimulation.storage.ProjectFiles files = new de.verkehrssimulation.storage.ProjectFiles();
        if (has(args, "--save-state")) {
            var out = files.saveState(java.nio.file.Path.of(option(args, "--save-state", "stand.json")),
                    de.verkehrssimulation.storage.StateCodec.capture(sim, de.verkehrssimulation.storage.ProgramInfo.now()), true);
            System.out.println("Stand gespeichert und durch Nachrechnen geprüft: " + out.target() + " (" + out.bytes() / 1024 + " KiB)");
        }
        if (has(args, "--save-result")) {
            var out = files.saveResult(java.nio.file.Path.of(option(args, "--save-result", "ergebnis.json")),
                    de.verkehrssimulation.simulation.RunMeasurement.measure(sim, startTick, sim.clock().tick(),
                            de.verkehrssimulation.storage.ProgramInfo.text(), de.verkehrssimulation.storage.ProgramInfo.now()));
            System.out.println("Ergebnis gespeichert: " + out.target());
        }
        if (has(args, "--save-map")) {
            var out = files.saveMap(java.nio.file.Path.of(option(args, "--save-map", "karte.json")), sim.network());
            System.out.println("Karte gespeichert: " + out.target());
        }
        System.out.printf("Flotte %d, unterwegs %d, geparkt %d, Fahrten: %d abgeschlossen, %d nicht angetreten, %d abgebrochen, %d warten auf Parkplatz%n",
                st.fleetSize(), st.driving(), st.parked(), st.completedTrips(), st.rejectedTrips(), st.cancelledTrips(),
                st.awaitingParking());
        for (de.verkehrssimulation.simulation.ParkingManager.Occupancy o : s.parking()) {
            System.out.printf("  Parken %-22s belegt %2d, reserviert %2d, frei %2d von %2d%n", o.name(), o.occupied(),
                    o.reserved(), o.free(), o.capacity());
        }
        System.out.println("Ø Fahrzeit: " + (Double.isNaN(st.averageTravelSeconds()) ? "noch keine abgeschlossenen Fahrten"
                : Units.formatDuration(st.averageTravelSeconds())) + ", Ø Wartezeit: "
                + (Double.isNaN(st.averageWaitingSeconds()) ? "–" : Units.format("%.1f s", st.averageWaitingSeconds())));
        System.out.println("Wetter: " + s.environment().describe() + "; Kontakte (Kollisionen): " + sim.overlapCount());
        System.out.printf("Unfälle: Kollision %d, Zufall %d (%d Versuche), vorgegeben %d; Pannen %d; unterbrochene Fahrten %d; "
                        + "Umleitungen wegen Sperrung %d%n", st.collisionAccidents(), st.randomAccidents(), st.randomAttempts(),
                st.specifiedAccidents(), st.breakdowns(), st.abortedTrips(), st.closureReroutes());
        for (SimulationSnapshot.EventView e : s.events()) {
            System.out.println("  " + e.title() + " · " + e.location() + " · " + (e.active() ? "aktiv" : "beendet") + " · " + e.effects());
        }
    }

    private static void render(Scenario scenario, String file, long seconds, boolean analysis, String select,
                               String focus, double scale) throws IOException {
        Simulation sim = scenario.createSimulation();
        sim.run(seconds);
        SimulationView view = new SimulationView();
        view.setMode(analysis ? ViewMode.ANALYSIS : ViewMode.DETAIL);
        if (select != null) {
            view.select(Selection.vehicle(Integer.parseInt(select)));
        }
        view.update(sim.snapshot(), 1.0);
        int w = 1200;
        int h = 860;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        view.paintScene(g, w, h);
        if (focus != null) {
            // Ausschnitt: Kamera auf den Knoten setzen und neu zeichnen (erste Zeichnung passt die Karte ein).
            view.camera().set(sim.network().intersection(focus).position(), scale);
            view.paintScene(g, w, h);
        }
        g.dispose();
        ImageIO.write(image, "png", new File(file));
        System.out.println("Bild geschrieben: " + new File(file).getAbsolutePath() + " (Modellzeit " + sim.snapshot().timeOfDayText() + ")");
    }

    private static boolean has(String[] args, String name) {
        for (String a : args) {
            if (a.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static String option(String[] args, String name, String fallback) {
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals(name)) {
                return args[i + 1];
            }
        }
        return fallback;
    }

    /** Zahl in deutscher Schreibweise; „–“ bei fehlender Stichprobe. */
    private static String num(double v, String format) {
        return Double.isNaN(v) ? "–" : Units.format(format, v);
    }

}
