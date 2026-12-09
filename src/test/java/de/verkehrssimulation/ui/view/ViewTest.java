package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.map.Vec2;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.simulation.VehicleSnapshot;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.vehicle.VehicleState;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.vehicle.WaitReason;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

/** Tests der Ansicht ohne Fenster (headless): Interpolation, Treffer, Zeichnen, Detailtext. */
public final class ViewTest {

    private ViewTest() {
    }

    private static BufferedImage paint(SimulationView view, int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        view.paintScene(g, w, h);
        g.dispose();
        return image;
    }

    private static VehicleSnapshot fake(VehicleState state, List<VehicleSnapshot.BodyPose> poses) {
        return new VehicleSnapshot(1, VehicleType.CAR, state, "regeltreu", "x", "r", 0, 0, 0, 0, false, false,
                "A", "z", "Ziel", List.of("r"), 0, false, WaitReason.NONE, "", 0, 0, 0, 0, null, null, null, null, false, -1,
                List.of(), null, null, null, null, null, false, poses);
    }

    public static void register(TestRegistry r) {
        r.add("Interpolation zwischen Subschritt-Lagen", () -> {
            List<VehicleSnapshot.BodyPose> poses = new java.util.ArrayList<>();
            for (int i = 0; i <= 10; i++) {
                poses.add(new VehicleSnapshot.BodyPose(new Vec2(i, 0), new Vec2(i - 4.5, 0)));
            }
            VehicleSnapshot v = fake(VehicleState.DRIVING, poses);
            Check.near(0.0, SimulationView.interpolate(v, 0.0, 10).front().x(), 1e-12, "Anfang");
            Check.near(10.0, SimulationView.interpolate(v, 1.0, 10).front().x(), 1e-12, "Ende");
            Check.near(3.5, SimulationView.interpolate(v, 0.35, 10).front().x(), 1e-9, "Mitte");
        });
        r.add("Im Tick angekommenes Fahrzeug verschwindet nach seiner letzten Lage", () -> {
            List<VehicleSnapshot.BodyPose> poses = List.of(
                    new VehicleSnapshot.BodyPose(new Vec2(0, 0), new Vec2(-4.5, 0)),
                    new VehicleSnapshot.BodyPose(new Vec2(1, 0), new Vec2(-3.5, 0)),
                    new VehicleSnapshot.BodyPose(new Vec2(2, 0), new Vec2(-2.5, 0)));
            VehicleSnapshot arrived = fake(VehicleState.PARKED, poses);
            Check.isTrue(SimulationView.interpolate(arrived, 0.15, 10) != null, "noch sichtbar");
            Check.isTrue(SimulationView.interpolate(arrived, 0.5, 10) == null, "danach ausgeblendet");
        });
        r.add("Zeichnen beider Ansichten ohne Fenster; Auswahl bleibt beim Wechsel erhalten", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            sim.run(15);
            SimulationView view = new SimulationView();
            view.update(sim.snapshot(), 1.0);
            view.select(Selection.vehicle(1));
            BufferedImage detail = paint(view, 900, 700);
            Vec2 centerBefore = view.camera().center();
            double scaleBefore = view.camera().scale();
            view.setMode(ViewMode.ANALYSIS);
            BufferedImage analysis = paint(view, 900, 700);
            Check.equal(Selection.vehicle(1), view.selection(), "gleiche ID ausgewählt");
            Check.equal(centerBefore, view.camera().center(), "gleicher Weltmittelpunkt");
            Check.near(scaleBefore, view.camera().scale(), 0, "gleicher Zoom");
            Check.isTrue(detail.getRGB(5, 5) != analysis.getRGB(5, 5), "unterschiedlicher Hintergrund");
        });
        r.add("Klick auf ein Fahrzeug trifft dessen ID; freier Grund hebt die Auswahl auf", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            sim.run(8);
            SimulationView view = new SimulationView();
            view.update(sim.snapshot(), 1.0);
            paint(view, 900, 700);
            VehicleSnapshot v1 = sim.snapshot().vehicle(1);
            Check.isTrue(v1.onRoad(), "V1 fährt");
            Vec2 center = v1.finalPose().center();
            Check.equal(List.of(1), view.vehiclesAt(center), "Treffer V1");
            Selection s = view.pick(center, false);
            Check.equal(Selection.vehicle(1), s, "Auswahl V1");
            Check.isTrue(view.pick(new Vec2(40, 40), false) == null, "freier Grund");
            Selection k = view.pick(sim.network().intersection("K").position(), false);
            Check.equal(new Selection(Selection.Kind.INTERSECTION, "K"), k, "Kreuzung K");
            Vec2 freeLanePoint = sim.network().lane("K-W-0").poseAt(120).position();
            Check.isTrue(view.vehiclesAt(freeLanePoint).isEmpty(), "Testpunkt ohne Fahrzeug");
            Check.equal(new Selection(Selection.Kind.ROAD, "K-W"), view.pick(freeLanePoint, false), "Straße K-W");
            Check.equal(Selection.vehicle(1), view.pick(center, false), "Fahrzeug hat Vorrang vor Straße");
        });
        r.add("Kamera: Zoom um den Mauszeiger hält den Weltpunkt fest", () -> {
            Camera c = new Camera();
            c.set(new Vec2(100, 50), 2.0);
            Vec2 before = c.toWorld(300, 200, 800, 600);
            c.zoomAt(300, 200, 1.5, 800, 600);
            Vec2 after = c.toWorld(300, 200, 800, 600);
            Check.near(before.x(), after.x(), 1e-9, "x");
            Check.near(before.y(), after.y(), 1e-9, "y");
            Check.near(3.0, c.scale(), 1e-12, "Zoomfaktor");
        });
        r.add("Detailtext nennt ID, Route und Grund als Text", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            sim.run(5);
            String html = DetailPanel.render(sim.snapshot(), Selection.vehicle(1));
            Check.contains(html, "V1 – Pkw", "Kopf");
            Check.contains(html, "W-K", "Route");
            Check.contains(html, "feste Teststrecke", "Routenart");
            Check.contains(html, "Grund", "Grundzeile");
            Check.contains(DetailPanel.render(sim.snapshot(), new Selection(Selection.Kind.INTERSECTION, "K")), "Knoten K", "Kreuzung");
        });
        r.add("M5: Stau, Stauprüfung und Umleitung erscheinen als Text in Karte, Details und Kennzahlen", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.JAM_DETOUR_ID).createSimulation();
            sim.run(150);
            SimulationSnapshot s = sim.snapshot();
            Check.equal(1, s.jams().size(), "ein aktiver Stau");
            Check.contains(SimulationView.jamLabel(s.jams().get(0)), "Stau J1", "Kartenbeschriftung");
            String vehicle = DetailPanel.render(s, Selection.vehicle(5));
            Check.contains(vehicle, "Routenprüfung", "Zeile zur Routenprüfung");
            Check.contains(vehicle, "Umleitung", "Entscheidung");
            Check.contains(vehicle, "B-U", "neue Route");
            Check.contains(DetailPanel.render(s, new Selection(Selection.Kind.ROAD, "M-K")), "J1 seit", "Straße nennt den Stau");
            String stats = StatisticsPanel.trafficText(s);
            Check.contains(stats, "Staus: 1 aktiv, 1 erkannt", "Kennzahl");
            Check.contains(stats, "Umleitungen: 10", "Umleitungen");
            BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
            SimulationView view = new SimulationView();
            view.update(s, 1.0);
            for (ViewMode mode : ViewMode.values()) {
                view.setMode(mode);
                Graphics2D g = image.createGraphics();
                view.paintScene(g, 600, 400);
                g.dispose();
            }
        });
        r.add("S09: Kreuzungsdetails nennen Modus, Begründung, Nachfrage und Sensoren; Analyseansicht zeichnet Sensoren", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.ADAPTIVE_ID).createSimulation();
            sim.run(240);
            SimulationSnapshot s = sim.snapshot();
            String a3 = DetailPanel.render(s, new Selection(Selection.Kind.INTERSECTION, "A3"));
            Check.contains(a3, "Ampel (adaptiv)", "Modus");
            Check.contains(a3, "Begründung", "Entscheidung erklärt");
            Check.contains(a3, "Rang 2·Q + A", "Rangformel");
            Check.contains(a3, "Radar bis 80 m", "Radar");
            Check.contains(a3, "Kamera bis 100 m", "Kamera");
            Check.contains(a3, "Fahrzeuge nicht einzeln erkennbar", "begrenzte Beobachtbarkeit der Schleife");
            String a4 = DetailPanel.render(s, new Selection(Selection.Kind.INTERSECTION, "A4"));
            Check.contains(a4, "Ampel (fest)", "Überschreibung A4");
            Check.contains(a4, "fester Umlauf", "feste Begründung");
            Check.contains(StatisticsPanel.trafficText(s), "Ampeln: 2 (1 adaptiv)", "Kennzahl");
            Check.equal("adaptiv", SimulationView.signalModeShort(s.signals().get("A3")), "Kartenbeschriftung");
            sim.submit(new de.verkehrssimulation.simulation.SandboxCommands.SetSignalFailure("A3", true));
            sim.run(3);
            Check.equal("AUS", SimulationView.signalModeShort(sim.snapshot().signals().get("A3")), "Ausfall auf der Karte");
            BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
            SimulationView view = new SimulationView();
            view.update(sim.snapshot(), 1.0);
            view.setMode(ViewMode.ANALYSIS);
            Graphics2D g = image.createGraphics();
            view.paintScene(g, 600, 400);
            view.camera().set(sim.network().intersection("A3").position(), 4.0);
            view.paintScene(g, 600, 400);
            g.dispose();
        });
        r.add("S10: Ereignisliste, Karte, Details und Kennzahlen nennen Ursache, Wirkung und Stand", () -> {
            Simulation sim = ScenarioLibrary.collisionErrorScenario().createSimulation();
            sim.run(70);
            SimulationSnapshot s = sim.snapshot();
            List<String> lines = EventListPanel.lines(s, null);
            Check.isTrue(lines.stream().anyMatch(l -> l.contains("E1 Unfall (Kollision, leicht)") && l.contains("N-X-0 gesperrt")),
                    "Kollision mit Wirkung in der Liste");
            Check.isTrue(lines.stream().anyMatch(l -> l.contains("Zufallsereignis") && l.contains("Abschluss aller Aufgaben")),
                    "Zufallsunfall mit Ende-Bedingung");
            Check.contains(DetailPanel.render(s, Selection.vehicle(2)), "außer Betrieb: E1 Unfall (Kollision, leicht)", "Fahrzeugdetail");
            Check.contains(DetailPanel.render(s, new Selection(Selection.Kind.ROAD, "N-X")), "<b>gesperrt</b> N-X-0", "Straßendetail");
            Check.contains(DetailPanel.render(s, Selection.vehicle(2)), "unaufmerksam", "Fehlerprofil erkennbar");
            String stats = StatisticsPanel.incidentText(s);
            Check.contains(stats, "Kollision 1, Zufall 1", "Unfälle nach Ursache");
            Check.contains(stats, "außer Betrieb: 3", "außer Betrieb stehende Fahrzeuge");
            Check.contains(SimulationView.eventLabel(s.event("E1")), "E1 Unfall (Kollision, leicht)", "Kartenbeschriftung");
            BufferedImage image = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
            SimulationView view = new SimulationView();
            view.update(s, 1.0);
            Graphics2D g = image.createGraphics();
            view.paintScene(g, 400, 300);
            g.dispose();
        });
        r.add("S11: Blaulicht auf der Karte, Einsatzzeile im Detail, Platzmachen sichtbar, Einsatzkennzahlen", () -> {
            Simulation sim = ScenarioLibrary.emergencyCorridor().createSimulation();
            sim.run(100);
            SimulationSnapshot s = sim.snapshot();
            VehicleSnapshot e = s.vehicles().stream().filter(VehicleSnapshot::signalActive).findFirst().orElseThrow();
            Check.contains(DetailPanel.render(s, Selection.vehicle(e.id())), "Anfahrt mit Sondersignal", "Einsatzstatus");
            Check.contains(DetailPanel.render(s, Selection.vehicle(e.id())), "Blaulicht und Martinshorn", "Sondersignal");
            VehicleSnapshot y = s.vehicles().stream().filter(v -> v.waitReason() == de.verkehrssimulation.vehicle.WaitReason.EMERGENCY_YIELD)
                    .findFirst().orElseThrow();
            Check.contains(DetailPanel.render(s, Selection.vehicle(y.id())), "erkannt über Martinshorn", "Grund des Platzmachens");
            String stats = StatisticsPanel.incidentText(s);
            Check.contains(stats, "Einsätze: 1 aktiv", "Einsatzkennzahl");
            Check.contains(stats, "machen Platz:", "Kennzahl Platzmachen");
            String road = DetailPanel.render(s, new Selection(Selection.Kind.ROAD, "B-C"));
            Check.contains(road, "Einsatz E1", "Straßendetail nennt den Einsatz");
            Check.contains(road, "auf Anfahrt seit", "Stand je Einsatzart");
            Check.contains(road, "Alarmierung", "Einsatzchronik");
            SimulationView view = new SimulationView();
            view.update(s, 1.0);
            VehicleSnapshot.BodyPose pose = e.poses().get(e.poses().size() - 1);
            view.camera().set(pose.center(), 8.0);
            BufferedImage image = paint(view, 300, 200);
            int blue = 0;
            for (int x = 110; x < 190; x++) {
                for (int yy = 60; yy < 140; yy++) {
                    java.awt.Color c = new java.awt.Color(image.getRGB(x, yy));
                    if (c.getBlue() > 150 && c.getRed() < 120 && c.getBlue() > c.getGreen() + 30) {
                        blue++;
                    }
                }
            }
            Check.isTrue(blue > 40, "blauer Schein um das Einsatzfahrzeug: " + blue + " Bildpunkte");
        });
        r.add("S12: Linienbus mit Linie und Besetzung, Haltestellen, Übergänge und Fußgänger in Karte und Details", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.LINES_ID).createSimulation();
            sim.run(700);
            SimulationSnapshot s = sim.snapshot();
            VehicleSnapshot bus = s.vehicles().stream().filter(v -> v.type() == VehicleType.BUS && v.onRoad()).findFirst().orElseThrow();
            String detail = DetailPanel.render(s, Selection.vehicle(bus.id()));
            Check.contains(detail, "Buslinie 1 (Ring Südplatz)", "Linie im Detail");
            Check.contains(detail, "/60 Fahrgäste", "Besetzung");
            Check.contains(detail, "Fahrplan bedienbar", "Fahrplanprüfung");
            Check.contains(detail, "Soll-Abfahrt", "Soll- und Istzeiten der Fahrten");
            Check.contains(s.transit().vehicleTags().get(bus.id()), "1 · ", "Kartenbeschriftung Linie · Besetzung");
            String road = DetailPanel.render(s, new Selection(Selection.Kind.ROAD, "A3-A4"));
            Check.contains(road, "Haltestelle", "Haltestelle an der Straße");
            Check.contains(road, "Fußgängerampel Zentrum", "Übergang an der Straße");
            String stats = StatisticsPanel.transitText(s);
            Check.contains(stats, "Buslinie 1:", "Linienkennzahl");
            Check.contains(stats, "Straßenbahnlinie T:", "Straßenbahnkennzahl");
            Check.contains(stats, "Fußverkehr:", "Fußgängerkennzahl");
            Check.contains(SimulationView.stopLabel(s.transit().stops().get(0)), "H ", "Haltestellenbeschriftung");
            Check.contains(SimulationView.crossingLabel(s.crossings().get(0)), "·", "Übergangsbeschriftung mit Zustand");
            SimulationView view = new SimulationView();
            view.update(s, 1.0);
            SimulationSnapshot.PedestrianView p = s.pedestrians().get(0);
            view.camera().set(p.position(), 10.0);
            BufferedImage image = paint(view, 200, 200);
            int dark = 0;
            for (int x = 90; x < 110; x++) {
                for (int y = 90; y < 110; y++) {
                    java.awt.Color c = new java.awt.Color(image.getRGB(x, y));
                    if (c.getBlue() > c.getRed() + 40 || c.getRed() > c.getBlue() + 120 || c.getGreen() > c.getRed() + 60) {
                        dark++;
                    }
                }
            }
            Check.isTrue(dark > 10, "Person als farbiger Punkt sichtbar: " + dark);
        });
        r.add("S13-Abnahme: Detail- und Analyseansicht zeigen dieselbe ausgewählte Fahrzeug-ID, Zoom und Mittelpunkt bleiben", () -> {
            Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.run(120);
            SimulationSnapshot s = sim.snapshot();
            VehicleSnapshot v = s.vehicles().stream().filter(VehicleSnapshot::onRoad).findFirst().orElseThrow();
            SimulationView view = new SimulationView();
            view.update(s, 1.0);
            VehicleSnapshot.BodyPose pose = v.poses().get(v.poses().size() - 1);
            view.camera().set(pose.center(), 6.0);
            java.awt.geom.Point2D sp = view.camera().toScreen(pose.center(), 960, 680);
            Selection hit = view.pick(view.camera().toWorld(sp.getX(), sp.getY(), 960, 680), false);
            view.select(hit);
            Check.equal(Selection.vehicle(v.id()), hit, "Klick trifft das Fahrzeug");
            String detailText = DetailPanel.render(s, view.selection());
            paint(view, 960, 680);
            Vec2 center = view.camera().center();
            double scale = view.camera().scale();
            view.setMode(ViewMode.ANALYSIS);
            paint(view, 960, 680);
            Check.equal(Selection.vehicle(v.id()), view.selection(), "Auswahl bleibt beim Wechsel");
            Check.equal("Auswahl: " + v.label(), SimulationView.selectionText(view.selection()), "Kopfzeile in beiden Ansichten");
            Check.equal(detailText, DetailPanel.render(s, view.selection()), "Details unverändert");
            Check.near(scale, view.camera().scale(), 0.0, "Zoom bleibt");
            Check.near(center.x(), view.camera().center().x(), 0.0, "Mittelpunkt bleibt");
            Check.equal(s.tick(), sim.snapshot().tick(), "Modellzeit unverändert");
        });
        r.add("S13: Editor in der Karte – Klickfolge baut eine Kurve mit Längenvorschau; neue Revision behält den Ausschnitt", () -> {
            Simulation sim = ScenarioLibrary.starter().createSimulation();
            SimulationView view = new SimulationView();
            view.setSize(960, 680);
            view.update(sim.snapshot(), 1.0);
            view.camera().set(new Vec2(250, 80), 2.0);
            de.verkehrssimulation.editor.EditSession session = new de.verkehrssimulation.editor.EditSession(sim.network());
            session.setTool(de.verkehrssimulation.editor.EditSession.Tool.CURVE);
            view.setEditor(session, null);
            java.awt.geom.Point2D o = view.camera().toScreen(new Vec2(320, 120), 960, 680);
            Check.isFalse(view.editorClick(o.getX(), o.getY()).error(), "Start am Knoten O");
            java.awt.geom.Point2D c = view.camera().toScreen(new Vec2(420, 120), 960, 680);
            view.editorClick(c.getX(), c.getY());
            de.verkehrssimulation.editor.EditSession.Preview preview = session.pendingPreview(new Vec2(320, -40));
            Check.contains(preview.text(), " m ·", "Vorschau nennt die Länge");
            java.awt.geom.Point2D e = view.camera().toScreen(new Vec2(320, -40), 960, 680);
            de.verkehrssimulation.editor.EditSession.Feedback f = view.editorClick(e.getX(), e.getY());
            Check.contains(f.text(), "Kurve O → K1", "Kurve gebaut");
            BufferedImage image = paint(view, 960, 680);
            Check.isTrue(image.getWidth() == 960, "Entwurf zeichnet ohne Fehler");
            sim.applyMapChange(session.draft().build());
            view.setEditor(null, null);
            view.update(sim.snapshot(), 1.0);
            paint(view, 960, 680);
            Check.near(2.0, view.camera().scale(), 0.0, "neue Revision: Zoom bleibt");
            Check.near(250.0, view.camera().center().x(), 1e-9, "neue Revision: Ausschnitt bleibt");
        });
        r.add("S10: Wetter und Tageslicht verändern nur die Darstellung; Kopfzeile nennt Sicht und Helligkeit", () -> {
            int[] centers = new int[2];
            BufferedImage[] shots = new BufferedImage[2];
            int i = 0;
            for (de.verkehrssimulation.environment.Weather w : List.of(de.verkehrssimulation.environment.Weather.CLEAR,
                    de.verkehrssimulation.environment.Weather.FOG)) {
                Simulation sim = new Simulation(de.verkehrssimulation.map.SampleMaps.stopCross(),
                        de.verkehrssimulation.simulation.SimulationConfig.defaults().withStartSecondOfDay(12 * 3600),
                        de.verkehrssimulation.simulation.DayProfile.REFERENCE,
                        new de.verkehrssimulation.environment.WeatherSetup(w, de.verkehrssimulation.environment.WeatherMode.MANUAL, List.of()));
                sim.run(1);
                Check.near(1.0, sim.snapshot().environment().brightness(), 0.0, "Mittag hell");
                BufferedImage image = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
                SimulationView view = new SimulationView();
                view.update(sim.snapshot(), 1.0);
                Graphics2D g = image.createGraphics();
                view.paintScene(g, 300, 200);
                g.dispose();
                shots[i++] = image;
            }
            // Messpunkt auf Grünfläche (Gebäude und Beschriftungen ausgenommen): erster Bildpunkt in Grasfarbe bei klarem Wetter
            int px = -1;
            int py = -1;
            for (int y = 30; y < 190 && px < 0; y += 3) {
                for (int x = 10; x < 290; x += 3) {
                    if ((shots[0].getRGB(x, y) & 0xffffff) == (MapRenderer.GRASS.getRGB() & 0xffffff)) {
                        px = x;
                        py = y;
                        break;
                    }
                }
            }
            Check.isTrue(px >= 0, "Grünfläche gefunden");
            for (int k = 0; k < 2; k++) {
                int rgb = shots[k].getRGB(px, py);
                centers[k] = ((rgb >> 16) & 0xff) + ((rgb >> 8) & 0xff) + (rgb & 0xff);
            }
            Check.isTrue(centers[1] > centers[0] + 60, "Nebel hellt die Karte sichtbar auf: " + centers[0] + " → " + centers[1]);
            for (de.verkehrssimulation.environment.Weather w : de.verkehrssimulation.environment.Weather.values()) {
                Simulation sim = new Simulation(de.verkehrssimulation.map.SampleMaps.stopCross(),
                        de.verkehrssimulation.simulation.SimulationConfig.defaults(), de.verkehrssimulation.simulation.DayProfile.REFERENCE,
                        new de.verkehrssimulation.environment.WeatherSetup(w, de.verkehrssimulation.environment.WeatherMode.MANUAL, List.of()));
                SimulationView view = new SimulationView();
                view.update(sim.snapshot(), 1.0);
                BufferedImage image = new BufferedImage(200, 150, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = image.createGraphics();
                view.paintScene(g, 200, 150);
                g.dispose();
                Check.contains(sim.snapshot().environment().describe(), w.label(), "Wettertext " + w);
            }
        });
        r.add("M4: Detailtext zeigt Standort, Fahrtenplan und manuelle Fahrt getrennt gekennzeichnet", () -> {
            de.verkehrssimulation.simulation.Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            sim.submit(new de.verkehrssimulation.simulation.SandboxCommands.AssignDestination(1, "tankstelle"));
            sim.step();
            String html = DetailPanel.render(sim.snapshot(), Selection.vehicle(1));
            Check.contains(html, "Fahrtenplan", "Plan");
            Check.contains(html, "<i>M</i> manuelles Ziel → Tankstelle", "manuell markiert");
            Check.contains(html, "Heimat / Arbeit", "Stammorte");
        });
        r.add("M4: Ortsbeschriftung nennt Art und Belegung begrenzter Parkplätze", () -> {
            de.verkehrssimulation.simulation.Simulation sim = ScenarioLibrary.byId(ScenarioLibrary.TEACHING_ID).createSimulation();
            String label = SimulationView.placeLabel(sim.network().place("markt-zentrum"), sim.snapshot());
            Check.equal("Markt (Einkauf) · P 0/6", label, "Markt");
            Check.equal("Ersatzparkplatz · P 0/4", SimulationView.placeLabel(sim.network().place("ersatzparkplatz"), sim.snapshot()),
                    "keine doppelte Artangabe");
            Check.equal("Tankstelle", SimulationView.placeLabel(sim.network().place("tankstelle"), sim.snapshot()), "unbegrenzt");
            SimulationView view = new SimulationView();
            view.update(sim.snapshot(), 1.0);
            BufferedImage image = paint(view, 1000, 760);
            Check.isTrue(image.getWidth() == 1000, "Referenzstadt zeichnet ohne Fehler");
        });
        r.add("Alle zehn Fahrzeugtypen lassen sich zeichnen", () -> {
            BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            g.scale(5, 5);
            for (VehicleType t : VehicleType.values()) {
                VehicleRenderer.drawDetailed(g, t, 3, new Vec2(35, 20), new Vec2(35 - t.lengthM(), 20), true, true);
                VehicleRenderer.drawAnalysis(g, t, new Vec2(35, 20), new Vec2(35 - t.lengthM(), 20), 0.5, true);
            }
            g.dispose();
            Check.isTrue((image.getRGB(170, 100) >>> 24) != 0, "Pixel gezeichnet");
        });
    }
}
