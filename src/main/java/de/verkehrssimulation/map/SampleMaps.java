package de.verkehrssimulation.map;

import java.util.EnumSet;
import java.util.List;

/**
 * Eingebaute Beispielkarten. Bis S14 (JSON-Karten) werden sie im Code aufgebaut; danach liegen sie
 * zusätzlich als Ressourcen unter {@code src/main/resources/de/verkehrssimulation/maps/}.
 */
public final class SampleMaps {

    public static final String STARTER_ID = "einstieg-m3";
    public static final String TEST_STRAIGHT_ID = "test-gerade";
    public static final String JAM_DETOUR_ID = "engstelle-umleitung";
    public static final String INCIDENT_CORRIDOR_ID = "ereignisstrecke";
    public static final String STOP_CROSS_ID = "stoppkreuzung";
    public static final String EMERGENCY_CORRIDOR_ID = "einsatzstrecke";
    public static final String BUS_LOOP_ID = "linienring";
    public static final String BIKE_GAP_ID = "radwegluecke";
    public static final String CROSSING_STREET_ID = "querungsstrasse";

    private SampleMaps() {
    }

    /**
     * Einstiegskarte für M3 (Abschnitt 5.1.1): Kreuzung K bei (160, 120), äußere Knoten
     * W (0, 120), O (320, 120), N (160, 0), S (160, 240); jede Zufahrt in beiden Richtungen,
     * erreichbare Ziele an den äußeren Enden.
     */
    public static RoadNetwork starterCrossing() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(STARTER_ID, "Einstiegskarte (eine Kreuzung)");
            b.intersection("K", "Kreuzung K", 160, 120, IntersectionControl.RIGHT_BEFORE_LEFT);
            b.intersection("W", "West", 0, 120, IntersectionControl.NONE);
            b.intersection("O", "Ost", 320, 120, IntersectionControl.NONE);
            b.intersection("N", "Nord", 160, 0, IntersectionControl.NONE);
            b.intersection("S", "Süd", 160, 240, IntersectionControl.NONE);
            for (String outer : List.of("W", "O", "N", "S")) {
                b.twoWayRoad(outer, "K", RoadClass.COLLECTOR, 1);
            }
            b.place(new Place("ziel-W", "Ziel West", PlaceKind.DESTINATION, "W", new Vec2(-8, 120), 0));
            b.place(new Place("ziel-O", "Ziel Ost", PlaceKind.DESTINATION, "O", new Vec2(328, 120), 0));
            b.place(new Place("ziel-N", "Ziel Nord", PlaceKind.DESTINATION, "N", new Vec2(160, -8), 0));
            b.place(new Place("ziel-S", "Ziel Süd", PlaceKind.DESTINATION, "S", new Vec2(160, 248), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Einstiegskarte ist ungültig", e);
        }
    }

    /**
     * Testnetz aus Abschnitt 8.5: A (0,0) – B (50,0) – C (100,0), Einbahnkanten AB und BC mit je
     * einer Pkw-Spur, ausdrückliche Fahrbeziehung „gerade-B“ und Ziel „Büro“ an C.
     */
    public static RoadNetwork testStraight() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(TEST_STRAIGHT_ID, "Testgerade");
            b.autoMovements(false);
            b.intersection("A", "A", 0, 0, IntersectionControl.NONE);
            b.intersection("B", "B", 50, 0, IntersectionControl.NONE);
            b.intersection("C", "C", 100, 0, IntersectionControl.NONE);
            List<RoadNetwork.LaneSpec> carLane = List.of(new RoadNetwork.LaneSpec(3.0, EnumSet.of(AccessClass.CAR)));
            b.road(new RoadNetwork.RoadSpec("AB", null, "A", "B", RoadClass.RESIDENTIAL,
                    List.of(new Vec2(0, 0), new Vec2(50, 0)), 30, carLane));
            b.road(new RoadNetwork.RoadSpec("BC", null, "B", "C", RoadClass.RESIDENTIAL,
                    List.of(new Vec2(50, 0), new Vec2(100, 0)), 30, carLane));
            b.movement("gerade-B", "AB-0", "BC-0");
            b.place(new Place("ziel-buero", "Büro", PlaceKind.DESTINATION, "C", new Vec2(100, 0), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebautes Testnetz ist ungültig", e);
        }
    }

    /**
     * Karte für Stau und Umleitung (M5): Eine lange, abknickende Zufahrt Q–B (rund 1,3 km) führt zum
     * Abzweig B. Der direkte Weg B–M–K–E quert bei K eine Hauptachse mit Ampel (Ost-West ist
     * Nebenrichtung, 20 s Grün je 70 s); die Aufstellstrecke M–K hat zwei Spuren, die hinter K auf eine
     * Spur zusammenlaufen. Die Umleitung B–U–V–E quert dieselbe Hauptachse bei V mit gleichem
     * Signalplan und ist rund 80 m länger. An der Halle (M) beginnt eine Veranstaltungsabfahrt, deren
     * Warteschlange vor K den direkten Weg verstopft.
     *
     * <pre>
     *   Q (-450,-900)                 N (700,-250)
     *    |                             |
     *    \_____ B (0,0) ---- M (300,0) ---- K (700,0) ---- E (1200,40)
     *            |                           |            /
     *            U (0,80) ---------------- V (700,80) ---
     *                                        |
     *                                      S (700,330)
     * </pre>
     */
    public static RoadNetwork jamDetour() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(JAM_DETOUR_ID, "Engstelle und Umleitung");
            b.intersection("Q", "Pendler West", -450, -900, IntersectionControl.NONE);
            b.intersection("B", "Abzweig B", 0, 0, IntersectionControl.PRIORITY_SIGNS);
            b.intersection("M", "Halle", 300, 0, IntersectionControl.NONE);
            b.intersection("K", "Ampel K", 700, 0, IntersectionControl.TRAFFIC_LIGHT);
            b.intersection("E", "Ziel Ost", 1200, 40, IntersectionControl.NONE);
            b.intersection("U", "Umleitung U", 0, 80, IntersectionControl.NONE);
            b.intersection("V", "Ampel V", 700, 80, IntersectionControl.TRAFFIC_LIGHT);
            b.intersection("N", "Nord", 700, -250, IntersectionControl.NONE);
            b.intersection("S", "Süd", 700, 330, IntersectionControl.NONE);
            // Lange Zufahrt als abknickende Landstraße (Polylinie, beide Richtungen).
            List<Vec2> approach = List.of(new Vec2(-450, -900), new Vec2(-450, -80), new Vec2(-370, 0), new Vec2(0, 0));
            List<RoadNetwork.LaneSpec> one = List.of(new RoadNetwork.LaneSpec(RoadClass.COLLECTOR.defaultLaneWidthM(), null));
            b.road(new RoadNetwork.RoadSpec("Q-B", "Landstraße", "Q", "B", RoadClass.COLLECTOR, approach,
                    RoadClass.COLLECTOR.defaultLimitKmh(), one));
            b.road(new RoadNetwork.RoadSpec("B-Q", "Landstraße", "B", "Q", RoadClass.COLLECTOR, approach.reversed(),
                    RoadClass.COLLECTOR.defaultLimitKmh(), one));
            for (String[] pair : new String[][] {{"B", "M"}, {"K", "E"}, {"B", "U"}, {"U", "V"}, {"V", "E"}}) {
                b.twoWayRoad(pair[0], pair[1], RoadClass.COLLECTOR, 1);
            }
            // Zweispurige Aufstellstrecke vor K: beide Spuren führen auf die einspurige Ausfahrt K–E (Engstelle).
            b.twoWayRoad("M", "K", RoadClass.COLLECTOR, 2);
            for (String[] pair : new String[][] {{"N", "K"}, {"K", "V"}, {"V", "S"}}) {
                b.twoWayRoad(pair[0], pair[1], RoadClass.MAIN, 1);
            }
            b.place(new Place("pendler-west", "Pendler West", PlaceKind.HOME, "Q", new Vec2(-450, -912), 0));
            b.place(new Place("halle", "Halle", PlaceKind.EVENT, "M", new Vec2(300, -16), 0));
            b.place(new Place("ziel-ost", "Ziel Ost", PlaceKind.DESTINATION, "E", new Vec2(1212, 40), 0));
            b.place(new Place("nord", "Nord", PlaceKind.DESTINATION, "N", new Vec2(700, -262), 0));
            b.place(new Place("sued", "Süd", PlaceKind.DESTINATION, "S", new Vec2(700, 342), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Karte Engstelle/Umleitung ist ungültig", e);
        }
    }

    /**
     * Ereignisstrecke (S10): zweispurige Hauptstrecke W–A mit einspuriger Fortsetzung A–O und einer
     * langsamen Umleitung über U und V. Für Baustelle, Panne, Unfall, Sperrung, Warten/Umleiten und
     * hohe Nachfrage.
     * <pre>
     *   Q (-300,0) --- W (0,0) ==2 Spuren== A (400,0) --- O (800,0)
     *                  |                                  |
     *                  U (0,160) ----------------------- V (800,160)
     * </pre>
     * Ab S11 liegen Polizeiposten, Rettungs- und Feuerwache sowie ein Betriebshof am Knoten U.
     */
    public static RoadNetwork incidentCorridor() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(INCIDENT_CORRIDOR_ID, "Ereignisstrecke");
            b.intersection("Q", "Wohnviertel", -300, 0, IntersectionControl.NONE);
            b.intersection("W", "Abzweig W", 0, 0, IntersectionControl.PRIORITY_SIGNS);
            b.intersection("A", "Engstelle A", 400, 0, IntersectionControl.NONE);
            b.intersection("O", "Ost", 800, 0, IntersectionControl.PRIORITY_SIGNS);
            b.intersection("U", "Umleitung U", 0, 160, IntersectionControl.NONE);
            b.intersection("V", "Umleitung V", 800, 160, IntersectionControl.NONE);
            b.twoWayRoad("Q", "W", RoadClass.COLLECTOR, 1);
            b.twoWayRoad("W", "A", RoadClass.COLLECTOR, 2);
            b.twoWayRoad("A", "O", RoadClass.COLLECTOR, 1);
            for (String[] pair : new String[][] {{"W", "U"}, {"U", "V"}, {"V", "O"}}) {
                b.twoWayRoad(pair[0], pair[1], RoadClass.RESIDENTIAL, 1);
            }
            b.place(new Place("west", "Wohnviertel", PlaceKind.HOME, "Q", new Vec2(-312, 0), 0));
            b.place(new Place("ost", "Gewerbe Ost", PlaceKind.WORK, "O", new Vec2(812, 0), 0));
            b.place(new Place("halle", "Stadthalle", PlaceKind.EVENT, "V", new Vec2(812, 172), 0));
            // Wachen und Betriebshof am Umleitungsknoten U (S11): Anfahrt über U–W bzw. U–V.
            b.place(new Place("polizei-u", "Polizeiposten U", PlaceKind.POLICE_STATION, "U", new Vec2(-24, 172), 0));
            b.place(new Place("rettung-u", "Rettungswache U", PlaceKind.RESCUE_STATION, "U", new Vec2(-12, 184), 0));
            b.place(new Place("feuerwehr-u", "Feuerwache U", PlaceKind.FIRE_STATION, "U", new Vec2(12, 184), 0));
            b.place(new Place("betriebshof-u", "Betriebshof U", PlaceKind.DEPOT, "U", new Vec2(24, 172), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Ereignisstrecke ist ungültig", e);
        }
    }

    /**
     * Stoppkreuzung (S10, Fehlerszenario): Hauptachse W–O, Nebenrichtung N–S mit Stoppschildern.
     * <pre>
     *              N (0,-160)
     *              |
     *   W (-220,0) X (0,0) O (220,0)
     *              |
     *              S (0,160)
     * </pre>
     */
    public static RoadNetwork stopCross() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(STOP_CROSS_ID, "Stoppkreuzung");
            b.intersection("X", "Stoppkreuzung X", 0, 0, IntersectionControl.STOP_SIGNS);
            b.intersection("W", "West", -220, 0, IntersectionControl.NONE);
            b.intersection("O", "Ost", 220, 0, IntersectionControl.NONE);
            b.intersection("N", "Nord", 0, -160, IntersectionControl.NONE);
            b.intersection("S", "Süd", 0, 160, IntersectionControl.NONE);
            b.twoWayRoad("W", "X", RoadClass.MAIN, 1);
            b.twoWayRoad("X", "O", RoadClass.MAIN, 1);
            b.twoWayRoad("N", "X", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("X", "S", RoadClass.RESIDENTIAL, 1);
            b.place(new Place("west", "West", PlaceKind.DESTINATION, "W", new Vec2(-232, 0), 0));
            b.place(new Place("ost", "Ost", PlaceKind.DESTINATION, "O", new Vec2(232, 0), 0));
            b.place(new Place("nord", "Nord", PlaceKind.DESTINATION, "N", new Vec2(0, -172), 0));
            b.place(new Place("sued", "Süd", PlaceKind.DESTINATION, "S", new Vec2(0, 172), 0));
            // Wachen und Abschleppdienste am Nord- und Ostende (S11).
            b.place(new Place("wache-nord", "Wache Nord", PlaceKind.POLICE_STATION, "N", new Vec2(-16, -176), 0));
            b.place(new Place("rettung-nord", "Rettungswache Nord", PlaceKind.RESCUE_STATION, "N", new Vec2(0, -188), 0));
            b.place(new Place("abschlepp-nord", "Abschleppdienst Nord", PlaceKind.DEPOT, "N", new Vec2(16, -176), 0));
            b.place(new Place("wache-ost", "Wache Ost", PlaceKind.POLICE_STATION, "O", new Vec2(236, -16), 0));
            b.place(new Place("abschlepp-ost", "Abschleppdienst Ost", PlaceKind.DEPOT, "O", new Vec2(236, 16), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Stoppkreuzung ist ungültig", e);
        }
    }

    /**
     * Einsatzstrecke (S11): einspurige Zufahrt A–B (Klasse wählbar), zweispurige Hauptstraße B–C mit
     * Rettungsgasse, einspurige Fortsetzung C–D und eine 40 m entfernte Parallelstraße R–S, die nicht auf
     * dem Fahrweg der Einsatzfahrzeuge liegt. Polizei, Rettungs- und Feuerwache sowie Betriebshof an A.
     * <pre>
     *   A (-300,0) --- B (0,0) ==2 Spuren== C (600,0) --- D (1000,0)
     *                  |
     *                  R (0,40) ------------ S (600,40)
     * </pre>
     */
    public static RoadNetwork emergencyCorridor(RoadClass approach) {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(approach == RoadClass.MAIN ? EMERGENCY_CORRIDOR_ID
                    : EMERGENCY_CORRIDOR_ID + "-" + approach.name().toLowerCase(java.util.Locale.ROOT), "Einsatzstrecke");
            b.intersection("A", "Wachen", -300, 0, IntersectionControl.NONE);
            b.intersection("B", "Abzweig B", 0, 0, IntersectionControl.PRIORITY_SIGNS);
            b.intersection("C", "Engstelle C", 600, 0, IntersectionControl.NONE);
            b.intersection("D", "Ost", 1000, 0, IntersectionControl.NONE);
            b.intersection("R", "Parallel R", 0, 40, IntersectionControl.NONE);
            b.intersection("S", "Parallel S", 600, 40, IntersectionControl.NONE);
            b.twoWayRoad("A", "B", approach, 1);
            b.twoWayRoad("B", "C", RoadClass.MAIN, 2);
            b.twoWayRoad("C", "D", RoadClass.MAIN, 1);
            b.twoWayRoad("B", "R", RoadClass.COLLECTOR, 1);
            b.twoWayRoad("R", "S", RoadClass.COLLECTOR, 1);
            b.place(new Place("start", "Wohnen", PlaceKind.HOME, "A", new Vec2(-312, -12), 0));
            b.place(new Place("polizei-a", "Polizei", PlaceKind.POLICE_STATION, "A", new Vec2(-324, 0), 0));
            b.place(new Place("rettung-a", "Rettungswache", PlaceKind.RESCUE_STATION, "A", new Vec2(-312, 12), 0));
            b.place(new Place("feuerwehr-a", "Feuerwache", PlaceKind.FIRE_STATION, "A", new Vec2(-300, 24), 0));
            b.place(new Place("betriebshof-a", "Betriebshof", PlaceKind.DEPOT, "A", new Vec2(-288, 12), 0));
            b.place(new Place("ziel", "Gewerbe", PlaceKind.WORK, "D", new Vec2(1012, 0), 0));
            b.place(new Place("parallel", "Parallelziel", PlaceKind.WORK, "S", new Vec2(612, 40), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Einsatzstrecke ist ungültig", e);
        }
    }

    /**
     * Linienring für S12: Quadrat N1–N2–N3–N4 (300 m Kantenlänge, Sammelstraßen mit Gegenverkehr), Endpunkt
     * „Endstelle“ an N1, Buslinie R im Uhrzeigersinn mit drei Halten (Nord mit Zulauf 30 s, Ost 60 s, Süd ohne
     * Zulauf). Takt und Anzahl der Busse wählt das Szenario.
     *
     * @param headwayS Takt der Linie
     */
    public static RoadNetwork busLoop(long headwayS) {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(BUS_LOOP_ID, "Linienring");
            b.intersection("N1", "Endstelle", 0, 0, IntersectionControl.NONE, 8.0);
            b.intersection("N2", "Ecke Nordost", 300, 0, IntersectionControl.NONE, 8.0);
            b.intersection("N3", "Ecke Südost", 300, 300, IntersectionControl.NONE, 8.0);
            b.intersection("N4", "Ecke Südwest", 0, 300, IntersectionControl.NONE, 8.0);
            b.twoWayRoad("N1", "N2", RoadClass.COLLECTOR, 1);
            b.twoWayRoad("N2", "N3", RoadClass.COLLECTOR, 1);
            b.twoWayRoad("N3", "N4", RoadClass.COLLECTOR, 1);
            b.twoWayRoad("N4", "N1", RoadClass.COLLECTOR, 1);
            b.place(new Place("endstelle", "Endstelle", PlaceKind.TERMINUS, "N1", new Vec2(-16, -16), 0));
            b.place(new Place("wohnen", "Wohnen", PlaceKind.HOME, "N1", new Vec2(-16, 16), 0));
            b.place(new Place("arbeit", "Arbeit", PlaceKind.WORK, "N3", new Vec2(316, 316), 0));
            b.stop(new Stop("s-nord", "Nord", "N1-N2", 150, AccessClass.BUS));
            b.stop(new Stop("s-ost", "Ost", "N2-N3", 150, AccessClass.BUS));
            b.stop(new Stop("s-sued", "Süd", "N3-N4", 150, AccessClass.BUS));
            b.line(new TransitLine("R", "Ring", AccessClass.BUS, "endstelle", List.of("N1-N2", "N2-N3", "N3-N4", "N4-N1"),
                    List.of(new TransitLine.LineStop("s-nord", 0.25, 30), new TransitLine.LineStop("s-ost", 0.5, 60),
                            new TransitLine.LineStop("s-sued", 0.5, 0)), headwayS, 30, 60));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebauter Linienring ist ungültig", e);
        }
    }

    /**
     * Radweglücke mit Brücke (S12): Fahrbahn A–B–C–D–E, Straßenbrücke C–D, Umweg für Kfz über die Südbrücke
     * C–S1–S2–D. Radwege A–B (Uferweg West), Radbrücke C–D und D–E (Uferweg Ost) mit Anschlüssen an A, B, C,
     * D und E; zwischen B und C fehlt der Radweg (Lücke von 150 m Fahrbahn).
     */
    public static RoadNetwork bikeGap() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(BIKE_GAP_ID, "Radweglücke mit Brücke");
            b.intersection("A", "Wohnen", 0, 0, IntersectionControl.NONE);
            b.intersection("B", "Uferweg-Ende", 150, 0, IntersectionControl.NONE);
            b.intersection("C", "Brücke West", 300, 0, IntersectionControl.PRIORITY_SIGNS);
            b.intersection("D", "Brücke Ost", 420, 0, IntersectionControl.PRIORITY_SIGNS);
            b.intersection("E", "Ziel", 570, 0, IntersectionControl.NONE);
            b.intersection("S1", "Südbrücke West", 300, 220, IntersectionControl.NONE);
            b.intersection("S2", "Südbrücke Ost", 420, 220, IntersectionControl.NONE);
            b.twoWayRoad("A", "B", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("B", "C", RoadClass.RESIDENTIAL, 1);
            b.road(new RoadNetwork.RoadSpec("C-D", "Flussbrücke", "C", "D", RoadClass.COLLECTOR, null, Double.NaN,
                    List.of(new RoadNetwork.LaneSpec(RoadClass.COLLECTOR.defaultLaneWidthM(), null))));
            b.road(new RoadNetwork.RoadSpec("D-C", "Flussbrücke", "D", "C", RoadClass.COLLECTOR, null, Double.NaN,
                    List.of(new RoadNetwork.LaneSpec(RoadClass.COLLECTOR.defaultLaneWidthM(), null))));
            b.twoWayRoad("D", "E", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("C", "S1", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("S1", "S2", RoadClass.RESIDENTIAL, 1);
            b.twoWayRoad("S2", "D", RoadClass.RESIDENTIAL, 1);
            bikePath(b, "A", "B", "Uferweg West", List.of(new Vec2(0, 0), new Vec2(10, -10), new Vec2(140, -10), new Vec2(150, 0)));
            bikePath(b, "C", "D", "Radbrücke", List.of(new Vec2(300, 0), new Vec2(310, -10), new Vec2(410, -10), new Vec2(420, 0)));
            bikePath(b, "D", "E", "Uferweg Ost", List.of(new Vec2(420, 0), new Vec2(430, -10), new Vec2(560, -10), new Vec2(570, 0)));
            for (String n : List.of("A", "B", "C", "D", "E")) {
                b.bikeConnection(n);
            }
            b.place(new Place("wohnen", "Wohnen", PlaceKind.HOME, "A", new Vec2(-14, 0), 0));
            b.place(new Place("ziel", "Ziel", PlaceKind.WORK, "E", new Vec2(584, 0), 0));
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Radweglücke ist ungültig", e);
        }
    }

    /** Radweg in beiden Richtungen mit den IDs {@code rad-from-to} und {@code rad-to-from}. */
    public static void bikePath(RoadNetwork.Builder b, String from, String to, String name, List<Vec2> points) {
        List<Vec2> back = new java.util.ArrayList<>(points);
        java.util.Collections.reverse(back);
        RoadNetwork.LaneSpec lane = new RoadNetwork.LaneSpec(RoadClass.BIKE_PATH.defaultLaneWidthM(), java.util.EnumSet.of(AccessClass.BICYCLE));
        b.road(new RoadNetwork.RoadSpec("rad-" + from + "-" + to, name, from, to, RoadClass.BIKE_PATH, points, Double.NaN, List.of(lane)));
        b.road(new RoadNetwork.RoadSpec("rad-" + to + "-" + from, name, to, from, RoadClass.BIKE_PATH, back, Double.NaN, List.of(lane)));
    }

    /**
     * Querungsstraße (S12): Sammelstraße W–O (400 m, Gegenverkehr, 6,5 m breit) mit einem markierten Übergang
     * bei x = 200 m. Der Gehweg führt von „Nord“ (200, −60) über die Bordsteine (±3,5 m, Querung 7 m) nach „Süd“
     * (200, 60). Optional ein zweiter Gehweg ohne Markierung bei x = 300 m (für die Validierung).
     */
    public static RoadNetwork crossingStreet(CrossingType type, boolean unmarkedSecondPath) throws MapValidationException {
        RoadNetwork.Builder b = RoadNetwork.builder(CROSSING_STREET_ID, "Querungsstraße");
        b.intersection("W", "West", 0, 0, IntersectionControl.NONE);
        b.intersection("O", "Ost", 400, 0, IntersectionControl.NONE);
        b.twoWayRoad("W", "O", RoadClass.COLLECTOR, 1);
        b.intersection("FN", "Nord", 200, -60, IntersectionControl.NONE, 0.0);
        b.intersection("FNB", "Bordstein Nord", 200, -3.5, IntersectionControl.NONE, 0.0);
        b.intersection("FSB", "Bordstein Süd", 200, 3.5, IntersectionControl.NONE, 0.0);
        b.intersection("FS", "Süd", 200, 60, IntersectionControl.NONE, 0.0);
        b.twoWayRoad("FN", "FNB", RoadClass.FOOT_PATH, 1);
        b.twoWayRoad("FNB", "FSB", RoadClass.FOOT_PATH, 1);
        b.twoWayRoad("FSB", "FS", RoadClass.FOOT_PATH, 1);
        b.crossing("uebergang", type == CrossingType.ZEBRA ? "Zebrastreifen Mitte" : "Fußgängerampel Mitte", type, "FNB-FSB");
        if (unmarkedSecondPath) {
            b.intersection("GN", "Nord 2", 300, -60, IntersectionControl.NONE, 0.0);
            b.intersection("GS", "Süd 2", 300, 60, IntersectionControl.NONE, 0.0);
            b.twoWayRoad("GN", "GS", RoadClass.FOOT_PATH, 1);
        }
        b.place(new Place("west", "West", PlaceKind.HOME, "W", new Vec2(-14, 0), 0));
        b.place(new Place("ost", "Ost", PlaceKind.WORK, "O", new Vec2(414, 0), 0));
        return b.build();
    }
}
