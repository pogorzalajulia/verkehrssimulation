package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.editor.MapDraft;
import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.simulation.LogEntry;
import de.verkehrssimulation.simulation.MapChange;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.simulation.VehicleSnapshot;
import de.verkehrssimulation.storage.StateCapture;
import de.verkehrssimulation.storage.json.JsonWriter;
import de.verkehrssimulation.ui.controller.SimulationController;
import de.verkehrssimulation.vehicle.VehicleType;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * Schlussprüfung (S16, Auftrag Abschnitt 12.3): führt die Vorführfolge 1–5 und die S16-Neuerungen am laufenden Programm
 * vor – mit echtem Fenster, Bildschirmfotos und Protokoll {@code vorfuehrung.txt}. Braucht eine Anzeige (unter Linux ohne
 * Bildschirm z. B. Xvfb). Aufruf nach {@code scripts/build.sh}:
 *
 * <pre>java -cp build/main:build/test de.verkehrssimulation.ui.view.Vorfuehrung vorfuehrung-ausgabe [codebeispiele]</pre>
 *
 * Mit dem zweiten Argument {@code codebeispiele} laufen nur die Szenen der beiden Codebeispiele (S17,
 * {@code docs/CODEBEISPIELE.md}).
 *
 * Kein Bestandteil der automatischen Tests; die fachlichen Prüfungen derselben Abläufe stehen in den Testgruppen
 * (z. B. {@code zustandsdatei} „Prüfweg 4“).
 */
public final class Vorfuehrung {
    static MainWindow w;
    static Robot robot;
    static Path out;
    static PrintStream log;
    static SimulationController controller;
    static final Map<VehicleType, BufferedImage> typeCrops = new EnumMap<>(VehicleType.class);
    static final Map<VehicleType, String> typeLabels = new EnumMap<>(VehicleType.class);

    private Vorfuehrung() {
    }

    public static void main(String[] a) throws Exception {
        out = Path.of(a.length > 0 ? a[0] : "vorfuehrung-ausgabe");
        Files.createDirectories(out);
        log = new PrintStream(Files.newOutputStream(out.resolve("vorfuehrung.txt")), true, StandardCharsets.UTF_8);
        p("Java " + System.getProperty("java.version") + " (" + System.getProperty("java.vm.name") + ", " + System.getProperty("java.runtime.version") + ")");
        controller = new SimulationController(ScenarioLibrary.byId(ScenarioLibrary.STARTER_ID));
        SwingUtilities.invokeAndWait(() -> {
            w = new MainWindow(controller, "Verkehrssimulation – Schlussprüfung");
            w.setBounds(0, 0, 1600, 1000);
            w.setVisible(true);
        });
        robot = new Robot();
        Thread.sleep(2000);
        boolean onlyExamples = a.length > 1 && a[1].equals("codebeispiele");
        if (!onlyExamples) {
            demo1();
            demo2();
            demo3();
            demo4();
            demo5(Path.of(System.getProperty("java.home"), "bin", "java").toString(), System.getProperty("java.class.path"));
            composeTypes();
            demoS16();
        }
        demoCodeExamples();
        p("ENDE");
        System.exit(0);
    }

    // ===== Hilfen =====================================================================================

    static void p(String s) {
        System.out.println(s);
        log.println(s);
    }

    static SimulationSnapshot snap() {
        return controller.snapshot();
    }

    static Simulation sim() throws Exception {
        Field f = SimulationController.class.getDeclaredField("simulation");
        f.setAccessible(true);
        return (Simulation) f.get(controller);
    }

    static List<LogEntry> fullLog() throws Exception {
        return controller.atTickBoundary(() -> List.copyOf(sim().logEntries()));
    }

    static void load(String id) throws Exception {
        load(ScenarioLibrary.byId(id));
    }

    static void load(de.verkehrssimulation.simulation.Scenario scenario) throws Exception {
        String id = scenario.id();
        controller.loadScenario(scenario);
        long deadline = System.currentTimeMillis() + 20000;
        while ((snap() == null || snap().tick() != 0 || !controller.scenario().id().equals(id)) && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        Thread.sleep(1500);
        p("Szenario geladen: " + controller.scenario().name() + " (" + id + "), Tick " + snap().tick() + ", " + snap().timeOfDayText());
    }

    static void runTo(long tick) throws Exception {
        if (snap().tick() >= tick) {
            return;
        }
        controller.fastForwardTo(tick);
        long deadline = System.currentTimeMillis() + 120000;
        while ((snap().tick() < tick || controller.isFastForwarding()) && System.currentTimeMillis() < deadline) {
            Thread.sleep(30);
        }
        Thread.sleep(700);
    }

    static void step() throws Exception {
        long t = snap().tick();
        controller.stepOnce();
        long deadline = System.currentTimeMillis() + 10000;
        while (snap().tick() <= t && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }
    }

    static VehicleSnapshot v(int id) {
        return snap().vehicles().stream().filter(x -> x.id() == id).findFirst().orElse(null);
    }

    static Vec2 center(VehicleSnapshot v) {
        if (v == null || v.poses() == null || v.poses().isEmpty()) {
            return null;
        }
        return v.poses().get(v.poses().size() - 1).center();
    }

    static void select(int id) throws Exception {
        SwingUtilities.invokeAndWait(() -> w.view().select(Selection.vehicle(id)));
        Thread.sleep(500);
    }

    static void focus(Vec2 c, double scale) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            w.view().camera().set(c, scale);
            w.view().repaint();
        });
        Thread.sleep(700);
    }

    static void focusBoth(Vec2 a, Vec2 b) throws Exception {
        Vec2 mid = new Vec2((a.x() + b.x()) / 2.0, (a.y() + b.y()) / 2.0);
        double dist = Math.hypot(a.x() - b.x(), a.y() - b.y());
        double scale = Math.min(8.0, w.view().getWidth() * 0.75 / Math.max(dist, 30.0));
        focus(mid, scale);
    }

    static void shot(String name) throws Exception {
        Thread.sleep(400);
        ImageIO.write(robot.createScreenCapture(w.getBounds()), "png", out.resolve(name).toFile());
        p("  Bild " + name);
    }

    static BufferedImage viewCrop(int width, int height) throws Exception {
        Point o = w.view().getLocationOnScreen();
        Dimension d = w.view().getSize();
        return robot.createScreenCapture(new Rectangle(o.x + d.width / 2 - width / 2, o.y + d.height / 2 - height / 2, width, height));
    }

    static String hash() throws Exception {
        String json = controller.atTickBoundary(() -> JsonWriter.compact(StateCapture.capture(sim())));
        byte[] h = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(h, 0, 8);
    }

    static JDialog waitDialog(String titlePart, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            for (Window win : Window.getWindows()) {
                if (win instanceof JDialog d && d.isVisible() && d.getTitle() != null && d.getTitle().contains(titlePart)) {
                    Thread.sleep(600);
                    return d;
                }
            }
            Thread.sleep(50);
        }
        return null;
    }

    static String dialogText(JDialog d) {
        JOptionPane pane = find(d.getContentPane(), JOptionPane.class);
        return pane == null ? "" : String.valueOf(pane.getMessage());
    }

    static void closeDialogs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (Window win : Window.getWindows()) {
                if (win instanceof JDialog d && d.isVisible()) {
                    d.dispose();
                }
            }
        });
        Thread.sleep(500);
    }

    static <T extends Component> T find(Container root, Class<T> type) {
        for (Component c : root.getComponents()) {
            if (type.isInstance(c)) {
                return type.cast(c);
            }
            if (c instanceof Container inner) {
                T t = find(inner, type);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    static void logLines(long fromTick, long toTick, Predicate<String> filter) throws Exception {
        for (LogEntry e : fullLog()) {
            if (e.tick() >= fromTick && e.tick() <= toTick && filter.test(e.message())) {
                p("    [" + e.tick() + " · " + snap().timeOfDayAt(e.tick()) + "] " + e.message());
            }
        }
    }

    static void captureTypes(Set<VehicleType> wanted, long maxTick) throws Exception {
        while (snap().tick() < maxTick) {
            for (VehicleSnapshot x : snap().vehicles()) {
                if (wanted.contains(x.type()) && !typeCrops.containsKey(x.type()) && center(x) != null && x.laneIndex() >= 0 && x.speedMps() > 0.5) {
                    focus(center(x), 9.0);
                    select(x.id());
                    typeCrops.put(x.type(), viewCrop(300, 170));
                    typeLabels.put(x.type(), x.type().label() + " · V" + x.id() + " (Tick " + snap().tick() + ")");
                    p("  Typ " + x.type().label() + ": V" + x.id() + " bei Tick " + snap().tick() + " auf " + x.segmentId());
                }
            }
            if (typeCrops.keySet().containsAll(wanted)) {
                return;
            }
            runTo(snap().tick() + 4);
        }
    }

    // ===== Vorführfolge ===============================================================================

    static void demo1() throws Exception {
        p("\n=== 1 Einstieg ===");
        load(ScenarioLibrary.STARTER_ID);
        select(1);
        shot("s16_1_start.png");
        for (int i = 0; i < 3; i++) {
            long t0 = snap().tick();
            String c0 = snap().timeOfDayText();
            step();
            p("  Einzelschritt (Punkt-Taste/„Schritt“): Tick " + t0 + " → " + snap().tick() + ", Uhr " + c0 + " → " + snap().timeOfDayText()
                    + ", " + snap().subStepsPerSecond() + " Subschritte");
        }
        VehicleSnapshot v1 = v(1), v2 = v(2);
        p("  V1: " + (v1.fixedRoute() ? "fest vorgegebene" : "berechnete") + " Route " + v1.routeRoadIds() + " → Ziel " + v1.destinationName());
        p("  V2: " + (v2.fixedRoute() ? "fest vorgegebene" : "berechnete") + " Route " + v2.routeRoadIds() + " → Ziel " + v2.destinationName());
        shot("s16_1_einzelschritt.png");
        long arrival1 = -1, arrival2 = -1;
        while (snap().tick() < 400 && (arrival1 < 0 || arrival2 < 0)) {
            runTo(snap().tick() + 1);
            if (arrival1 < 0 && v(1).completedTrips() > 0) {
                arrival1 = snap().tick();
                p("  V1 erreicht " + v1.destinationName() + " bei Tick " + arrival1 + " (" + snap().timeOfDayText() + ")");
                select(2);
            }
            if (arrival2 < 0 && v(2).completedTrips() > 0) {
                arrival2 = snap().tick();
                p("  V2 erreicht " + v2.destinationName() + " bei Tick " + arrival2 + " (" + snap().timeOfDayText() + ")");
            }
            if (arrival1 < 0 && snap().tick() == 12) {
                shot("s16_1_unterwegs.png");
            }
        }
        logLines(0, snap().tick(), m -> m.startsWith("V1 ") || m.startsWith("V2 "));
    }

    static void demo2() throws Exception {
        p("\n=== 2 Stadtverkehr ===");
        load(ScenarioLibrary.LINES_ID);
        Map<VehicleType, List<Integer>> types = new EnumMap<>(VehicleType.class);
        for (VehicleSnapshot x : snap().vehicles()) {
            types.computeIfAbsent(x.type(), k -> new ArrayList<>()).add(x.id());
        }
        types.forEach((k, ids) -> p("  " + k.label() + ": " + ids));
        runTo(145);
        VehicleSnapshot bus = v(21);
        focus(center(bus), 6.0);
        select(21);
        p("  V21 (Linienbus) Tick " + snap().tick() + ": " + bus.waitDetail() + " | " + bus.serviceText());
        shot("s16_2_haltestelle.png");
        runTo(229);
        VehicleSnapshot car = v(8), truck = v(17);
        focus(snap().network().intersection("A4").position(), 7.0);
        select(8);
        p("  Tick " + snap().tick() + ": V8 (Pkw) wartet: " + car.waitDetail() + "; V17 (Lkw, " + truck.type().lengthM() + " m) Front auf "
                + truck.segmentId() + String.format(Locale.ROOT, " bei %.1f m", truck.frontPositionM()));
        shot("s16_2_raeumen.png");
        while (snap().tick() < 260) {
            step();
            VehicleSnapshot c = v(8);
            VehicleSnapshot t = v(17);
            String d = c.waitDetail() == null ? "" : c.waitDetail();
            if (!d.contains("V17")) {
                p("  Tick " + snap().tick() + ": V8 nicht mehr durch V17 blockiert (" + (d.isEmpty() ? "fährt" : d) + "); V17 Front auf " + t.segmentId()
                        + String.format(Locale.ROOT, " bei %.1f m", t.frontPositionM()));
                break;
            }
            p("  Tick " + snap().tick() + ": V8 wartet weiter; V17 Front auf " + t.segmentId() + String.format(Locale.ROOT, " bei %.1f m", t.frontPositionM()));
        }
        runTo(280);
        VehicleSnapshot z = v(17);
        focus(center(z), 7.0);
        select(17);
        p("  Tick " + snap().tick() + ": V17 " + z.waitDetail() + "; wartende Personen " + snap().stats().pedestriansWaiting());
        shot("s16_2_zebra_wartet.png");
        runTo(283);
        p("  Tick " + snap().tick() + ": V17 " + v(17).waitDetail());
        shot("s16_2_zebra_quert.png");
        captureTypes(EnumSet.of(VehicleType.CAR, VehicleType.TRUCK, VehicleType.MOTORCYCLE, VehicleType.BUS, VehicleType.TRAM, VehicleType.BICYCLE), 2400);
    }

    static void demo3() throws Exception {
        p("\n=== 3 Störung und Rettung ===");
        load(ScenarioLibrary.CITY_EMERGENCY_ID);
        runTo(136);
        VehicleSnapshot bus = v(21);
        focus(center(bus), 3.0);
        shot("s16_3_alarm.png");
        logLines(0, 136, m -> m.contains("E1"));
        captureTypes(EnumSet.of(VehicleType.POLICE, VehicleType.FIRE_ENGINE, VehicleType.AMBULANCE, VehicleType.TOW_TRUCK), 330);
        runTo(234);
        focusBoth(center(v(5)), center(v(28)));
        select(28);
        shot("s16_3_platzmachen.png");
        runTo(483);
        focus(center(bus) == null ? snap().network().intersection("A3").position() : center(bus), 4.0);
        shot("s16_3_freigabe.png");
        logLines(137, 483, m -> m.contains("E1") || m.contains("macht Platz"));
        load(ScenarioLibrary.EMERGENCY_ID);
        runTo(100);
        VehicleSnapshot police = v(23);
        focusBoth(center(police), center(v(9)));
        select(23);
        shot("s16_3_rettungsgasse.png");
        logLines(80, 100, m -> m.contains("Rettungsgasse"));
    }

    static void demo4() throws Exception {
        p("\n=== 4 Editor und Speicherung ===");
        load(ScenarioLibrary.LINES_ID);
        runTo(700);
        p("  pausiert bei Tick " + snap().tick() + " (" + snap().timeOfDayText() + "), Karte Rev. " + snap().network().revision());
        Map<Integer, List<String>> before = new TreeMap<>();
        for (VehicleSnapshot x : snap().vehicles()) {
            if (x.routeRoadIds() != null && x.state() == de.verkehrssimulation.vehicle.VehicleState.DRIVING
                    && x.routeRoadIds().subList(Math.max(0, x.routeIndex()), x.routeRoadIds().size()).contains("C2-Z")) {
                before.put(x.id(), x.routeRoadIds().subList(Math.max(0, x.routeIndex()), x.routeRoadIds().size()));
            }
        }
        MapDraft draft = MapDraft.of(snap().network());
        MapDraft.Removal removal = draft.removeRoads(List.of("C2-Z"));
        p("  Entwurf „C2-Z löschen“: " + removal.describe());
        MapChange.Impact preview = controller.previewMapChange(draft.build());
        p("  Vorschau (Inhalt des Bestätigungsdialogs):");
        preview.describe().forEach(l -> p("    " + l));
        preview.newRoutes().forEach((id, r) -> p("  neue Route laut Vorschau V" + id + ": " + r));
        MapChange.Impact applied = controller.applyMapChange(draft.build());
        Thread.sleep(800);
        p("  übernommen: Karte Rev. " + snap().network().revision());
        before.forEach((id, r) -> {
            VehicleSnapshot x = v(id);
            p("  betroffene Route V" + id + ": vorher " + r + " → " + (x == null ? "entfernt" : "jetzt " + x.routeRoadIds()));
        });
        shot("s16_4_editor.png");
        for (int i = 0; i < 3; i++) {
            step();
        }
        Path file = out.resolve("stand-vorfuehrung.json");
        Files.deleteIfExists(file);
        long saveTick = snap().tick();
        SwingUtilities.invokeLater(() -> w.fileMenu().saveStateTo(file));
        JDialog saved = waitDialog("Stand gespeichert", 60000);
        p("  Speichern bei Tick " + saveTick + ": " + (saved == null ? "kein Dialog" : dialogText(saved).replace('\n', ' ')));
        shot("s16_4_gespeichert.png");
        closeDialogs();
        List<String> uninterrupted = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            step();
            uninterrupted.add(snap().tick() + ":" + hash());
        }
        p("  ununterbrochen bis Tick " + snap().tick() + ", letzte Prüfsumme " + uninterrupted.get(119));
        SwingUtilities.invokeLater(() -> w.fileMenu().loadState(file));
        long deadline = System.currentTimeMillis() + 60000;
        while (snap().tick() != saveTick && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        Thread.sleep(1500);
        p("  geladen in frischen Zustand: Tick " + snap().tick() + ", Karte Rev. " + snap().network().revision());
        shot("s16_4_geladen.png");
        List<String> resumed = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            step();
            resumed.add(snap().tick() + ":" + hash());
        }
        int same = 0;
        for (int i = 0; i < 120; i++) {
            if (uninterrupted.get(i).equals(resumed.get(i))) {
                same++;
            } else if (same == i) {
                p("  erste Abweichung bei " + uninterrupted.get(i) + " / " + resumed.get(i));
            }
        }
        p("  Vergleich der folgenden 120 s: " + same + " von 120 Tick-Prüfsummen identisch (SHA-256 des vollständigen Abbilds)");
        byte[] bytes = Files.readAllBytes(file);
        Path broken = out.resolve("stand-kaputt.json");
        Files.write(broken, Arrays.copyOf(bytes, bytes.length / 2));
        long tickBefore = snap().tick();
        String hashBefore = hash();
        SwingUtilities.invokeLater(() -> w.fileMenu().loadState(broken));
        JDialog err = waitDialog("fehlgeschlagen", 30000);
        p("  fehlerhafte Kopie (halbe Datei): " + (err == null ? "kein Dialog" : err.getTitle() + " – " + dialogText(err).replace('\n', ' ')));
        shot("s16_4_fehlerhafte_kopie.png");
        closeDialogs();
        p("  aktiver Lauf danach: Tick " + snap().tick() + " (vorher " + tickBefore + "), Prüfsumme " + (hash().equals(hashBefore) ? "unverändert" : "GEÄNDERT"));
        Files.deleteIfExists(file);
        Files.deleteIfExists(broken);
    }

    static void demo5(String java, String classes) throws Exception {
        p("\n=== 5 Vergleich und Übergabe ===");
        Path result = out.resolve("paar-hauptachse-42.json");
        Files.deleteIfExists(result);
        Process proc = new ProcessBuilder(java, "-Dstdout.encoding=UTF-8", "-cp", classes, "de.verkehrssimulation.app.Main", "--compare", "hauptachse",
                "--seeds", "42", "--save-result", result.toString()).redirectErrorStream(true).start();
        List<String> lines = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.startsWith("Picked up")).toList();
        p("  Befehl: java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42 --save-result paar-hauptachse-42.json → Status " + proc.waitFor());
        for (String l : lines) {
            if (l.contains("Wartezeit je Fahrt") || l.contains("laufende Fahrten") || l.contains("Durchschnittliche Fahrzeit") || l.startsWith("Vergleich gespeichert")) {
                p("    " + l.replace(result.getParent().toString() + "/", ""));
            }
        }
        SwingUtilities.invokeLater(() -> w.fileMenu().loadResult(result));
        Thread.sleep(8000);
        shot("s16_5_vergleich.png");
        closeDialogs();
    }

    static void composeTypes() throws Exception {
        int cw = 300, ch = 170, cols = 5, rows = 2, label = 26;
        BufferedImage img = new BufferedImage(cols * cw, rows * (ch + label), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        int i = 0;
        for (VehicleType t : VehicleType.values()) {
            int x = (i % cols) * cw, y = (i / cols) * (ch + label);
            if (typeCrops.containsKey(t)) {
                g.drawImage(typeCrops.get(t), x, y + label, null);
            }
            g.setColor(new Color(0x263238));
            g.drawString(typeLabels.getOrDefault(t, t.label() + " – nicht erfasst"), x + 8, y + 18);
            g.setColor(new Color(0xB0BEC5));
            g.drawRect(x, y, cw - 1, ch + label - 1);
            i++;
        }
        g.dispose();
        ImageIO.write(img, "png", out.resolve("s16_2_typen.png").toFile());
        p("\nTypentafel: " + typeCrops.size() + " von 10 Typen im laufenden Programm aufgenommen → s16_2_typen.png");
    }

    static void demoS16() throws Exception {
        p("\n=== S16: Fehlverhalten, Sandbox-Profil, Laufeinstellungen ===");
        load(ScenarioLibrary.VIOLATIONS_ID);
        runTo(160);
        VehicleSnapshot speeder = snap().vehicles().stream().filter(x -> x.profileLabel().contains("zu schnell") && center(x) != null)
                .findFirst().orElse(null);
        if (speeder != null) {
            focus(center(speeder), 4.0);
            select(speeder.id());
            p("  Auswahl V" + speeder.id() + ": " + speeder.profileLabel() + String.format(Locale.ROOT, ", %.1f km/h auf %s", speeder.speedMps() * 3.6,
                    speeder.roadId()));
        }
        SandboxPanel sp = find(w.getContentPane(), SandboxPanel.class);
        Field f = SandboxPanel.class.getDeclaredField("addProfile");
        f.setAccessible(true);
        JComboBox<?> profile = (JComboBox<?>) f.get(sp);
        SwingUtilities.invokeAndWait(() -> {
            profile.setSelectedIndex(3);
            profile.scrollRectToVisible(new Rectangle(0, 0, profile.getWidth(), profile.getHeight() + 40));
        });
        Thread.sleep(1200);
        SimulationSnapshot.Stats st = snap().stats();
        p("  Tick " + snap().tick() + ": zu schnell " + st.speedingViolations() + ", Rot missachtet " + st.redLightViolations() + " (Absichten "
                + st.redLightIntentions() + "); Sandbox-Profil „" + profile.getSelectedItem() + "“");
        shot("s16_fehlverhalten.png");
        SwingUtilities.invokeLater(() -> RunSettingsDialog.show(w, controller.scenario()));
        JDialog d = waitDialog("Laufeinstellungen", 10000);
        p("  Dialog: " + (d == null ? "nicht geöffnet" : d.getTitle()));
        ImageIO.write(robot.createScreenCapture(w.getBounds()), "png", out.resolve("s16_laufeinstellungen.png").toFile());
        p("  Bild s16_laufeinstellungen.png");
        closeDialogs();
    }

    /** S17: Szenen der beiden Codebeispiele (Test {@code codebeispiele}, Beschreibung in {@code docs/CODEBEISPIELE.md}). */
    static void demoCodeExamples() throws Exception {
        p("\n=== Codebeispiel 1: Entscheidung vor der Haltelinie (Hauptachse, Startwert 42, fest) ===");
        load(de.verkehrssimulation.experiment.ComparisonScenarios.build(de.verkehrssimulation.experiment.Experiment.MAIN_AND_SIDE, 42,
                de.verkehrssimulation.traffic.SignalMode.FIXED));
        Vec2 a3 = snap().network().intersection("A3").position();
        runTo(530);
        focusBoth(center(v(5)), a3);
        select(5);
        p("  Tick 530: V5 " + String.format(Locale.ROOT, "%.1f km/h", v(5).speedMps() * 3.6) + ", Grund: " + v(5).waitDetail());
        shot("s17_1_vor_gelb.png");
        step();
        p("  Tick " + snap().tick() + ": " + snap().signals().get("A3").status().describe() + "; V5: " + v(5).waitDetail());
        shot("s17_1_gelb_haelt.png");
        runTo(671);
        focusBoth(center(v(11)), a3);
        select(11);
        p("  Tick " + snap().tick() + ": " + snap().signals().get("A3").status().describe() + "; V11 "
                + String.format(Locale.ROOT, "%.1f km/h auf %s", v(11).speedMps() * 3.6, v(11).segmentId()) + ", Grund: "
                + (v(11).waitDetail() == null || v(11).waitDetail().isEmpty() ? "keiner (fährt durch)" : v(11).waitDetail()));
        shot("s17_1_gelb_durchfahrt.png");

        p("\n=== Codebeispiel 2: Auswahl der nächsten adaptiven Phase (Hauptachse, Startwert 42, adaptiv) ===");
        load(de.verkehrssimulation.experiment.ComparisonScenarios.build(de.verkehrssimulation.experiment.Experiment.MAIN_AND_SIDE, 42,
                de.verkehrssimulation.traffic.SignalMode.ADAPTIVE));
        runTo(834);
        focus(snap().network().intersection("A3").position(), 4.0);
        SwingUtilities.invokeAndWait(() -> w.view().select(new Selection(Selection.Kind.INTERSECTION, "A3")));
        Thread.sleep(600);
        p("  Tick 834: " + snap().signals().get("A3").diagnostics().decision());
        shot("s17_2_gleichstand.png");
        step();
        p("  Tick " + snap().tick() + ": " + snap().signals().get("A3").diagnostics().decision());
        shot("s17_2_wechsel.png");
    }
}
