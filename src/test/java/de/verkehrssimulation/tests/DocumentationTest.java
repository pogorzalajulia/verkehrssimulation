package de.verkehrssimulation.tests;

import de.verkehrssimulation.events.RandomAccidentModel;
import de.verkehrssimulation.experiment.ComparisonRunner;
import de.verkehrssimulation.experiment.ComparisonScenarios;
import de.verkehrssimulation.experiment.Experiment;
import de.verkehrssimulation.simulation.FleetConfig;
import de.verkehrssimulation.simulation.SandboxCommands;
import de.verkehrssimulation.simulation.SimulationCommand;
import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.statistics.RunResult;
import de.verkehrssimulation.storage.ProgramInfo;
import de.verkehrssimulation.storage.json.JsonParser;
import de.verkehrssimulation.storage.json.JsonValue;
import de.verkehrssimulation.traffic.AdaptiveSignalController;
import de.verkehrssimulation.traffic.CongestionDetector;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.traffic.SignalTiming;
import de.verkehrssimulation.ui.view.MainWindow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * S16, zweiter Durchgang des Vollständigkeitsabgleichs (Auftrag Abschnitt 12.2): Dokumentation, Code, Versuchsbedingungen
 * und Nachweise werden mechanisch gegeneinander geprüft. Die Prüfungen lesen die Dateien im Projektordner (über dem
 * Build-Ordner); sie schlagen fehl, sobald eine Doku-Angabe nicht mehr zum Programm passt.
 */
public final class DocumentationTest {

    private DocumentationTest() {
    }

    /** Projektordner: zwei Ebenen über {@code build/test}, sonst das Arbeitsverzeichnis. */
    static Path root() throws Exception {
        Path classes = Path.of(DocumentationTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        for (Path candidate : new Path[]{classes.getParent() == null ? null : classes.getParent().getParent(),
                Path.of("").toAbsolutePath()}) {
            if (candidate != null && Files.isDirectory(candidate.resolve("docs")) && Files.isDirectory(candidate.resolve("src/main/java"))) {
                return candidate;
            }
        }
        throw new AssertionError("Projektordner mit docs/ und src/main/java nicht gefunden (Build-Ordner: " + classes + ")");
    }

    static String read(String relative) throws Exception {
        return Files.readString(root().resolve(relative));
    }

    private static List<Path> javaFiles(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    // ===== Vollständigkeitstabelle ===========================================================================

    /** Pflichtzeilen des Katalogs A–H nach Abschnitt 10 des Auftrags (G2/G3 waren nicht ausgewählt). */
    static List<String> catalogIds() {
        List<String> ids = new ArrayList<>();
        int[][] ranges = {{'A', 1, 10}, {'B', 1, 10}, {'C', 1, 7}, {'D', 1, 10}, {'E', 1, 12}, {'F', 1, 11}, {'G', 4, 12}, {'H', 1, 9}};
        for (int[] r : ranges) {
            for (int i = r[1]; i <= r[2]; i++) {
                ids.add((char) r[0] + String.valueOf(i));
            }
        }
        ids.add(ids.indexOf("G4"), "G1");
        return ids;
    }

    private static final Pattern REFERENCE = Pattern.compile("`([^`]+)`(?:\\s*›\\s*„([^“]+)“)?");
    private static final List<String> STATES = List.of("erfüllt", "teilweise", "offen", "bewusst nicht", "laufend");

    /** Prüft eine Tabellenzeile {@code | ID | Vorgabe | Komponente | Nachweis | Stand |}; liefert Befunde. */
    static List<String> checkRow(String id, String line, List<String> testNames, Path root) {
        List<String> problems = new ArrayList<>();
        String[] cells = line.split("\\|", -1);
        if (cells.length < 7) {
            problems.add(id + ": Zeile hat nicht fünf Spalten");
            return problems;
        }
        String proof = cells[4];
        String state = cells[5].trim();
        if (STATES.stream().noneMatch(state::startsWith)) {
            problems.add(id + ": Stand „" + state + "“ ist keiner von " + STATES);
        }
        Matcher m = REFERENCE.matcher(proof);
        int valid = 0;
        while (m.find()) {
            String token = m.group(1);
            String keyword = m.group(2);
            if (token.contains("/") || token.contains(".")) {
                if (Files.exists(root.resolve(token))) {
                    valid++;
                } else {
                    problems.add(id + ": Datei " + token + " fehlt");
                }
                continue;
            }
            String prefix = token + " › ";
            boolean group = testNames.stream().anyMatch(n -> n.startsWith(prefix));
            if (!group) {
                problems.add(id + ": Testgruppe `" + token + "` gibt es nicht");
            } else if (keyword != null && testNames.stream().noneMatch(n -> n.startsWith(prefix) && n.contains(keyword))) {
                problems.add(id + ": kein Test in `" + token + "` enthält „" + keyword + "“");
            } else {
                valid++;
            }
        }
        if (valid == 0) {
            problems.add(id + ": kein gültiger Nachweis (Testgruppe › „Stichwort“ oder vorhandene Datei)");
        }
        return problems;
    }

    // ===== Versuchsplan ======================================================================================

    private static double num(String german) {
        return Double.parseDouble(german.replace("−", "-").replace("+", "").replace(" ", "").replace(",", "."));
    }

    private static final Pattern GERMAN_NUMBER = Pattern.compile("[−+]?\\d[\\d ]*,\\d+");

    private static JsonValue.Obj obj(JsonValue v, String field) {
        return (JsonValue.Obj) ((JsonValue.Obj) v).get(field);
    }

    private static String str(JsonValue v, String field) {
        return ((JsonValue.Str) ((JsonValue.Obj) v).get(field)).value();
    }

    private static List<JsonValue> arr(JsonValue v, String field) {
        return ((JsonValue.Arr) ((JsonValue.Obj) v).get(field)).items();
    }

    private static double metric(JsonValue run, String id) {
        for (JsonValue m : arr(run, "metrics")) {
            if (str(m, "id").equals(id)) {
                return ((JsonValue.Num) ((JsonValue.Obj) m).get("value")).asDouble();
            }
        }
        throw new AssertionError("Kennzahl " + id + " fehlt");
    }

    private static double[] summary(JsonValue comparison, String id) {
        for (JsonValue s : arr(comparison, "summary")) {
            if (str(s, "metricId").equals(id)) {
                JsonValue.Obj o = (JsonValue.Obj) s;
                return new double[]{((JsonValue.Num) o.get("meanDifference")).asDouble(),
                        ((JsonValue.Num) o.get("minDifference")).asDouble(), ((JsonValue.Num) o.get("maxDifference")).asDouble()};
            }
        }
        throw new AssertionError("Zusammenfassung " + id + " fehlt");
    }

    private static final Pattern EXCERPT = Pattern.compile("<!-- auszug: (\\S+) (\\d+)-(\\d+) -->");

    private static double sampleSize(JsonValue run, String id) {
        for (JsonValue m : arr(run, "metrics")) {
            if (str(m, "id").equals(id)) {
                return ((JsonValue.Num) ((JsonValue.Obj) m).get("sampleSize")).asDouble();
            }
        }
        throw new AssertionError("Kennzahl " + id + " fehlt");
    }

    /** Kleinste und größte Fallzahl einer Kennzahl über alle Paare ({@code samplesFixed} oder {@code samplesAdaptive}). */
    private static int[] sampleRange(JsonValue comparison, String id, String field) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (JsonValue p : arr(comparison, "pairs")) {
            for (JsonValue d : arr(p, "differences")) {
                if (str(d, "metricId").equals(id)) {
                    int n = (int) ((JsonValue.Num) ((JsonValue.Obj) d).get(field)).asDouble();
                    min = Math.min(min, n);
                    max = Math.max(max, n);
                }
            }
        }
        Check.isTrue(min <= max, "Fallzahlen für " + id + " fehlen");
        return new int[]{min, max};
    }

    private static String range(int[] r) {
        return r[0] == r[1] ? String.valueOf(r[0]) : r[0] + "–" + r[1];
    }

    /** Vergleicht die Differenzspalte einer Versuchsplanzeile (Mittel, kleinste, größte) mit der Ergebnisdatei. */
    private static void checkDifferenceRow(String section, String rowStart, double[] expected, String what) {
        String line = section.lines().filter(l -> l.startsWith(rowStart)).findFirst()
                .orElseThrow(() -> new AssertionError(what + ": Zeile „" + rowStart + "“ fehlt"));
        String[] cells = line.split("\\|");
        Matcher m = GERMAN_NUMBER.matcher(cells[cells.length - 1]);
        List<Double> values = new ArrayList<>();
        while (m.find()) {
            values.add(num(m.group()));
        }
        Check.isTrue(values.size() >= 3, what + ": Differenzspalte mit Mittel, kleinster und größter Differenz");
        for (int i = 0; i < 3; i++) {
            Check.near(expected[i], values.get(i), 0.00501,
                    what + " " + rowStart.substring(2).trim() + " [" + i + "] laut Datei " + String.format(Locale.ROOT, "%.4f", expected[i]));
        }
    }

    public static void register(TestRegistry r, TestRegistry all) {
        r.add("Nur Standardbibliothek: alle Importe im Produktivcode stammen aus java.*, javax.* oder dem eigenen Paket", () -> {
            List<String> foreign = new ArrayList<>();
            for (Path f : javaFiles(root().resolve("src/main/java"))) {
                for (String line : Files.readAllLines(f)) {
                    String t = line.trim();
                    if (t.startsWith("import ")) {
                        String name = t.substring(7).replace("static ", "").trim();
                        if (!(name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("de.verkehrssimulation."))) {
                            foreign.add(root().relativize(f) + ": " + t);
                        }
                    }
                }
            }
            Check.isTrue(foreign.isEmpty(), "fremde Importe: " + foreign);
        });

        r.add("MVC: Modellpakete (alles außer ui und app) verwenden weder Swing/AWT noch die Oberfläche", () -> {
            Path base = root().resolve("src/main/java/de/verkehrssimulation");
            List<String> leaks = new ArrayList<>();
            for (Path f : javaFiles(base)) {
                String rel = base.relativize(f).toString().replace('\\', '/');
                if (rel.startsWith("ui/") || rel.startsWith("app/")) {
                    continue;
                }
                String text = Files.readString(f);
                for (String forbidden : List.of("javax.swing", "java.awt", "de.verkehrssimulation.ui")) {
                    if (text.contains(forbidden)) {
                        leaks.add(rel + " → " + forbidden);
                    }
                }
            }
            Check.isTrue(leaks.isEmpty(), "Abhängigkeiten vom Modell zur Oberfläche: " + leaks);
        });

        r.add("IDE-Projekt ohne Maven/Gradle; Build-Skript kompiliert standardmäßig mit --release 27", () -> {
            for (String f : List.of("pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "mvnw", "gradlew")) {
                Check.isFalse(Files.exists(root().resolve(f)), f + " darf nicht existieren");
            }
            String build = read("scripts/build.sh");
            Check.contains(build, "RELEASE=\"${JAVA_RELEASE:-27}\"", "Vorgabe JDK 27");
            Check.contains(build, "javac --release \"$RELEASE\"", "Kompilieren mit --release");
            Check.isTrue(Files.exists(root().resolve(".project")) || Files.exists(root().resolve(".idea")), "IDE-Projektdateien vorhanden");
        });

        r.add("Bezifferte Vorgaben stehen so im Code: Subschritte 10, Start 06:00, Abstand 2 m / 2 s, Hörweite 300 m, Grün 40/20 s, Gelb 3 s, Alles-Rot 2 s, adaptiv 15–50 s, Stau 3/30 s/5 km/h, Flotte 15–50, Bildtakt 33 ms", () -> {
            SimulationConfig c = SimulationConfig.defaults();
            Check.equal(10, c.subStepsPerSecond(), "Subschritte (56)");
            Check.equal(6 * 3600, c.startSecondOfDay(), "Startzeit 06:00 (57)");
            Check.near(2.0, c.standstillGapM(), 0.0, "Standabstand 2 m (20)");
            Check.near(2.0, c.timeGapS(), 0.0, "Zeitabstand 2 s (20)");
            Check.near(300.0, c.hearingRangeM(), 0.0, "Hörabstand 300 m (28, 38)");
            Check.equal(45, c.rerouteThresholdS(), "Umleitungsschwelle 45 s im Bereich 30–60 (85, 86)");
            Check.isTrue(c.respectRoadLimits(), "Straßenlimit eingeschaltet (78)");
            Check.equal(SignalMode.FIXED, c.signalMode(), "Stadtvorgabe fest (18)");
            SignalTiming t = SignalTiming.DEFAULT;
            Check.equal(40, t.mainGreenS(), "Hauptstraße 40 s (17)");
            Check.equal(20, t.sideGreenS(), "Nebenstraße 20 s (17)");
            Check.equal(3, t.yellowS(), "Gelb 3 s (15)");
            Check.equal(2, t.allRedS(), "Alles-Rot 2 s (15)");
            Check.equal(15, t.adaptiveMinS(), "adaptiv mindestens 15 s (14)");
            Check.equal(50, t.adaptiveMaxS(), "adaptiv höchstens 50 s (14)");
            Check.equal(5, AdaptiveSignalController.RED_HISTORY, "Rotzeit-Schätzung aus fünf Rotzeiten (5.4.1)");
            Check.equal(3, CongestionDetector.MIN_VEHICLES, "Stau ab 3 Fahrzeugen (82)");
            Check.near(30.0, CongestionDetector.MIN_SLOW_SECONDS, 0.0, "Stau ab 30 s (82)");
            Check.near(5.0 / 3.6, CongestionDetector.SLOW_SPEED_MPS, 1e-12, "unter 5 km/h (82)");
            Check.equal(15, FleetConfig.MIN_NORMAL_FLEET, "Flotte ab 15 (74)");
            Check.equal(50, FleetConfig.MAX_NORMAL_FLEET, "Flotte bis 50 (74)");
            Check.near(0.004, RandomAccidentModel.BASE_RATE, 0.0, "Zufallsunfall-Grundrate (6.6.1)");
            Check.near(0.02, RandomAccidentModel.MAX_PROBABILITY, 0.0, "höchstens 0,02 je Versuch (6.6.1)");
            Check.equal(33, MainWindow.FRAME_INTERVAL_MS, "Zieltempo 30 Bilder/s (90)");
        });

        r.add("Vollständigkeitsabgleich: Interviewpunkte 01–100, Frage 101 und Katalog A–H haben je eine Zeile mit Stand und gültigem Nachweis", () -> {
            String doc = read("docs/VOLLSTAENDIGKEIT.md");
            List<String> names = all.names();
            Set<String> ids = new LinkedHashSet<>();
            for (int i = 1; i <= 101; i++) {
                ids.add(String.format("%02d", i));
            }
            ids.addAll(catalogIds());
            List<String> problems = new ArrayList<>();
            for (String id : ids) {
                List<String> rows = doc.lines().filter(l -> l.startsWith("| " + id + " |")).toList();
                if (rows.size() != 1) {
                    problems.add(id + ": " + rows.size() + " Zeilen statt genau einer");
                    continue;
                }
                problems.addAll(checkRow(id, rows.get(0), names, root()));
            }
            Check.isTrue(problems.isEmpty(), problems.size() + " Befunde: " + String.join("; ", problems));
        });

        r.add("Dateiformat nennt jeden Bedienbefehl, der in Zustandsdateien stehen kann", () -> {
            String doc = read("docs/DATEIFORMAT.md");
            List<String> missing = new ArrayList<>();
            for (Class<?> c : SandboxCommands.class.getDeclaredClasses()) {
                if (c.isRecord() && SimulationCommand.class.isAssignableFrom(c) && !doc.contains(c.getSimpleName())) {
                    missing.add(c.getSimpleName());
                }
            }
            Check.isTrue(missing.isEmpty(), "in DATEIFORMAT.md fehlen: " + missing);
        });

        r.add("Versuchsplan und Ergebnisdateien: Programmstand, Ausgangslage und Differenzen passen zum Code; Startwert 42 nachgerechnet gleich", () -> {
            String plan = read("docs/VERSUCHSPLAN.md");
            for (Experiment e : Experiment.values()) {
                String fileName = "vergleich-" + e.key() + "-42-46.json";
                Path file = root().resolve("docs/ergebnisse").resolve(fileName);
                Check.isTrue(Files.exists(file), fileName + " vorhanden");
                Check.isTrue(plan.contains("`" + e.key() + "`"), "Versuchsplan nennt `" + e.key() + "` nicht");
                JsonValue comparison = obj(JsonParser.parse(Files.readAllBytes(file)), "comparison");
                List<JsonValue> pairs = arr(comparison, "pairs");
                Check.equal(5, pairs.size(), fileName + ": fünf Startwerte");
                for (JsonValue p : pairs) {
                    long seed = ((JsonValue.Num) ((JsonValue.Obj) p).get("seed")).asLongOrNull();
                    String expected = ComparisonScenarios.build(e, seed, SignalMode.FIXED).startFingerprint();
                    Check.equal(expected, str(p, "startFingerprint"), fileName + " Startwert " + seed + ": Ausgangslage = Code");
                    for (String mode : List.of("fixed", "adaptive")) {
                        Check.equal(ProgramInfo.text(), str(obj(obj(p, mode), "run"), "program"), fileName + " " + mode + ": Programmstand");
                    }
                }
                int at = plan.indexOf("(`" + fileName + "`)");
                if (e != Experiment.RANDOM_ACCIDENTS) {
                    Check.isTrue(at >= 0, "Abschnitt zu " + fileName);
                    int end = plan.indexOf("\n### ", at);
                    String section = plan.substring(at, end < 0 ? plan.length() : end);
                    checkDifferenceRow(section, "| Ø Wartezeit je Fahrt", summary(comparison, "averageWaitingTime"), e.key());
                    checkDifferenceRow(section, "| Ø Fahrzeit", summary(comparison, "averageTravelTime"), e.key());
                }
                if (e == Experiment.MAIN_AND_SIDE) {
                    JsonValue p42 = pairs.get(0);
                    for (SignalMode mode : List.of(SignalMode.FIXED, SignalMode.ADAPTIVE)) {
                        RunResult now = ComparisonRunner.runSingle(ComparisonScenarios.build(e, 42, mode), "Prüfung", "Prüfung");
                        JsonValue saved = obj(p42, mode == SignalMode.FIXED ? "fixed" : "adaptive");
                        for (String id : List.of("averageWaitingTime", "averageTravelTime", "throughput", "averageSpeed", "emptyGreen")) {
                            double v = now.metrics().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow().value();
                            Check.near(metric(saved, id), v, 1e-9, "Hauptachse 42 " + mode + " " + id + ": heute gerechnet = Datei");
                        }
                    }
                }
            }
        });

        r.add("Codebeispiele: jeder Auszug in CODEBEISPIELE.md stimmt Zeile für Zeile mit der Quelldatei überein", () -> {
            List<String> doc = read("docs/CODEBEISPIELE.md").lines().toList();
            int excerpts = 0;
            for (int i = 0; i < doc.size(); i++) {
                Matcher m = EXCERPT.matcher(doc.get(i));
                if (!m.matches()) {
                    continue;
                }
                excerpts++;
                String file = m.group(1);
                int from = Integer.parseInt(m.group(2));
                int to = Integer.parseInt(m.group(3));
                Check.isTrue(Files.exists(root().resolve(file)), "Auszug " + file + ": Datei fehlt");
                List<String> source = Files.readAllLines(root().resolve(file));
                Check.isTrue(to <= source.size(), "Auszug " + file + " " + from + "–" + to + ": Datei hat nur " + source.size() + " Zeilen");
                int start = i + 1;
                while (start < doc.size() && !doc.get(start).equals("```java")) {
                    start++;
                }
                Check.isTrue(start - i <= 3, "Auszug " + file + ": Codeblock folgt nicht direkt auf die Markierung");
                List<String> shown = new ArrayList<>();
                for (int k = start + 1; k < doc.size() && !doc.get(k).equals("```"); k++) {
                    shown.add(doc.get(k));
                }
                Check.equal(source.subList(from - 1, to), shown,
                        "Auszug " + file + " Zeilen " + from + "–" + to + " (Code geändert? Doku nachziehen)");
                Check.isTrue(doc.get(i + 1).contains("Zeilen " + from + "–" + to), "Auszug " + file + ": Überschrift nennt die Zeilen");
            }
            Check.isTrue(excerpts >= 8, "mindestens acht Auszüge, gefunden " + excerpts);
        });

        r.add("Essaygrundlage: jede Aussage E… und jede Richtungszeile R… stimmt mit der Ergebnisdatei überein (Differenz, Fallzahl, Anteile)", () -> {
            String doc = read("docs/ESSAYGRUNDLAGE.md");
            int claims = 0;
            int directions = 0;
            for (String line : doc.lines().toList()) {
                String[] cells = line.split("\\|", -1);
                if (line.matches("^\\| E\\d+ \\|.*") && cells.length >= 9) {
                    claims++;
                    String nr = cells[1].trim();
                    String file = cells[3].trim().replace("`", "");
                    String id = cells[4].trim().replace("`", "");
                    JsonValue comparison = obj(JsonParser.parse(Files.readAllBytes(root().resolve("docs/ergebnisse").resolve(file))), "comparison");
                    double[] expected = summary(comparison, id);
                    Matcher m = GERMAN_NUMBER.matcher(cells[5]);
                    List<Double> shown = new ArrayList<>();
                    while (m.find()) {
                        shown.add(num(m.group()));
                    }
                    Check.isTrue(shown.size() >= 3, nr + ": Differenz mit Mittel, kleinster und größter Differenz");
                    for (int k = 0; k < 3; k++) {
                        Check.near(expected[k], shown.get(k), 0.00501, nr + " " + id + " [" + k + "] laut " + file);
                    }
                    int[] fixed = sampleRange(comparison, id, "samplesFixed");
                    int[] adaptive = sampleRange(comparison, id, "samplesAdaptive");
                    Check.equal("fest " + range(fixed) + " / adaptiv " + range(adaptive), cells[6].trim(), nr + ": Fallzahlen je Lauf laut " + file);
                }
                if (line.matches("^\\| R\\d+ \\|.*") && cells.length >= 7) {
                    directions++;
                    String nr = cells[1].trim();
                    String file = cells[2].trim().replace("`", "");
                    JsonValue comparison = obj(JsonParser.parse(Files.readAllBytes(root().resolve("docs/ergebnisse").resolve(file))), "comparison");
                    double[] sums = new double[4];      // fest Haupt, fest Neben, adaptiv Haupt, adaptiv Neben (Summe der Wartezeiten)
                    double[] passages = new double[4];  // dieselbe Reihenfolge, Durchfahrten
                    for (JsonValue p : arr(comparison, "pairs")) {
                        for (int s = 0; s < 2; s++) {
                            JsonValue run = obj(p, s == 0 ? "fixed" : "adaptive");
                            sums[2 * s] += metric(run, "mainWaitTotal");
                            sums[2 * s + 1] += metric(run, "sideWaitTotal");
                            passages[2 * s] += sampleSize(run, "mainWait");
                            passages[2 * s + 1] += sampleSize(run, "sideWait");
                        }
                    }
                    double share = 100.0 * (sums[1] - sums[3]) / ((sums[0] - sums[2]) + (sums[1] - sums[3]));
                    double adaptedMain = sums[2] / passages[2] * passages[0];
                    double adaptedSide = passages[3] == 0 ? 0.0 : sums[3] / passages[3] * passages[1];
                    double adjusted = 100.0 * (sums[1] - adaptedSide) / ((sums[0] - adaptedMain) + (sums[1] - adaptedSide));
                    double passageShare = 100.0 * passages[1] / (passages[0] + passages[1]);
                    Check.near(share, num(cells[3].replace("%", "").trim()), 0.0501, nr + ": Anteil an der Abnahme laut " + file);
                    Check.near(adjusted, num(cells[4].replace("%", "").trim()), 0.0501, nr + ": bei fester Fallzahl laut " + file);
                    Matcher pm = Pattern.compile("([\\d,]+) % \\((\\d+) von (\\d+)\\)").matcher(cells[5]);
                    Check.isTrue(pm.find(), nr + ": Durchfahrtenanteil „x % (n von N)“");
                    Check.near(passageShare, num(pm.group(1)), 0.0501, nr + ": Durchfahrtenanteil laut " + file);
                    Check.equal((long) passages[1], Long.parseLong(pm.group(2)), nr + ": Durchfahrten Nebenrichtung fest");
                    Check.equal((long) (passages[0] + passages[1]), Long.parseLong(pm.group(3)), nr + ": Durchfahrten gesamt fest");
                }
            }
            Check.isTrue(claims >= 10, "mindestens zehn belegte Aussagen, gefunden " + claims);
            Check.isTrue(directions >= 4, "mindestens vier Richtungszeilen, gefunden " + directions);
        });

        r.add("Übergabe, Essaygrundlage und Codebeispiele: jeder genannte Pfad unter src/, docs/ und scripts/ existiert", () -> {
            List<String> missing = new ArrayList<>();
            Path base = root();
            Pattern code = Pattern.compile("`((?:src|docs|scripts)/[^`\\s]*)`");
            for (String name : List.of("docs/UEBERGABE.md", "docs/ESSAYGRUNDLAGE.md", "docs/CODEBEISPIELE.md", "README.md")) {
                String text = read(name).replaceAll("(?s)```.*?```", "");
                Matcher m = code.matcher(text);
                while (m.find()) {
                    String token = m.group(1).replaceAll("[.,;:]$", "");
                    if (token.contains("*")) {
                        String dir = token.substring(0, token.lastIndexOf('/'));
                        String glob = token.substring(token.lastIndexOf('/') + 1);
                        boolean any;
                        java.nio.file.PathMatcher matcher = base.getFileSystem().getPathMatcher("glob:" + glob);
                        try (Stream<Path> s = Files.isDirectory(base.resolve(dir)) ? Files.list(base.resolve(dir)) : Stream.empty()) {
                            any = s.anyMatch(p -> matcher.matches(p.getFileName()));
                        }
                        if (!any) {
                            missing.add(name + ": " + token);
                        }
                    } else if (!Files.exists(base.resolve(token))) {
                        missing.add(name + ": " + token);
                    }
                }
            }
            Check.isTrue(missing.isEmpty(), "fehlende Pfade: " + missing);
        });

        r.add("Fortschrittsübersicht nennt den tatsächlichen Teststand (Zahl der registrierten Fälle)", () -> {
            String text = read("docs/FORTSCHRITT.md");
            String expected = all.names().size() + " bestanden, 0 gescheitert";
            Check.isTrue(text.contains(expected), "FORTSCHRITT.md nennt nicht „" + expected + "“");
        });
    }
}
