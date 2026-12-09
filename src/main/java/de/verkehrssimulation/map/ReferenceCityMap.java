package de.verkehrssimulation.map;

import java.util.ArrayList;
import java.util.List;

/**
 * Referenzstadt für M4–M7 (Abschnitt 5.1.1), 24 Straßenknoten zuzüglich vier Gleisknoten und Gehwegknoten.
 *
 * <pre>
 *            W3 ~~~~~~ W2        H1                   (~ Radweg Nordallee)
 *            |         |         |                    G1 (Gewerbepark)
 *   W1 ----- B1 ------ B2 ------ B3                   |
 *            |         |         |                    RN
 *   A1 ----- A2 ------ A3 ====== A4 ------------ RW  (Kreisel)  RO ---- A6
 *                      |         |                    RS
 *            C0 ------ C1 -- Z - C2                   |
 *                          |     |                    S1 (Betriebshof, Feuerwache)
 *                          P1    T1                     GK (Wendeschleife)
 *               GW ======================= GO <
 *                                                      GL
 * </pre>
 *
 * <ul>
 *   <li>Hauptstraßenkorridor A1–A6 (50 km/h), zwischen A3 und A4 zwei Spuren je Richtung.</li>
 *   <li>Nebenstrecke B1–B3 im Norden und Südschleife C1–Z–C2: zwei verschiedene legale Wege zum
 *       zentralen Ziel „Markt“ an Z.</li>
 *   <li>T-Kreuzung A2, Ampelkreuzungen A3/A4, Kreisverkehr RW/RS/RO/RN (einspurig, gegen den
 *       Uhrzeigersinn), Rechts-vor-links an B1, Stoppschilder an B2.</li>
 *   <li>Wohnhöfe (je 18 Plätze), Arbeitsorte (je 12), Markt (6), Ersatzparkplatz (4) im Abstand
 *       von 120 m zum Markt, Tankstelle, Betriebshof, Wachen, Straßenbahndepot mit Gleis.</li>
 * </ul>
 * <p><b>S12:</b> Buslinie 1 als Ring Südplatz → Zentrum → Südost → Markt → Südplatz (Endpunkt Busbahnhof
 * Südplatz, Takt 600 s), Straßenbahnlinie T vom Depot über die Parkstraße zur Wendeschleife Ost und zurück
 * (Takt 900 s), Radweg Nordallee W3–W2 mit ausdrücklichen Anschlüssen, Gehwegnetz Rathaus – Fußgängerampel
 * Zentrum – Haltestelle – Zebrastreifen Markt – Südpark. Gehwegknoten haben den Radius 0 und verändern die
 * Fahrbahnlängen nicht.</p>
 */
public final class ReferenceCityMap {

    public static final String ID = "referenzstadt";
    private static final double RING_RADIUS = 20.0;
    private static final Vec2 RING_CENTER = new Vec2(850, 300);

    private ReferenceCityMap() {
    }

    public static RoadNetwork build() {
        try {
            RoadNetwork.Builder b = RoadNetwork.builder(ID, "Referenzstadt");
            node(b, "A1", "Einfahrt West", 0, 300, IntersectionControl.NONE);
            node(b, "A2", "Einmündung A2", 200, 300, IntersectionControl.PRIORITY_SIGNS);
            node(b, "A3", "Zentrum West", 400, 300, IntersectionControl.TRAFFIC_LIGHT);
            node(b, "A4", "Zentrum Ost", 600, 300, IntersectionControl.TRAFFIC_LIGHT);
            node(b, "RW", "Kreisel West", 830, 300, IntersectionControl.ROUNDABOUT);
            node(b, "RN", "Kreisel Nord", 850, 280, IntersectionControl.ROUNDABOUT);
            node(b, "RO", "Kreisel Ost", 870, 300, IntersectionControl.ROUNDABOUT);
            node(b, "RS", "Kreisel Süd", 850, 320, IntersectionControl.ROUNDABOUT);
            node(b, "A6", "Einfahrt Ost", 1020, 300, IntersectionControl.NONE);
            node(b, "B1", "Birkenplatz", 200, 120, IntersectionControl.RIGHT_BEFORE_LEFT);
            node(b, "B2", "Lindenkreuz", 400, 120, IntersectionControl.STOP_SIGNS);
            node(b, "B3", "Nordring", 600, 120, IntersectionControl.PRIORITY_SIGNS);
            node(b, "W1", "Birkenweg", 60, 120, IntersectionControl.NONE);
            b.intersection("W3", "Ahornweg", 200, 20, IntersectionControl.NONE, 0.0);
            b.intersection("W2", "Lindenstraße", 400, 20, IntersectionControl.NONE, 0.0);
            node(b, "H1", "Wachenhof", 600, 20, IntersectionControl.NONE);
            node(b, "G1", "Gewerbepark", 850, 100, IntersectionControl.NONE);
            node(b, "S1", "Betriebshof", 850, 520, IntersectionControl.NONE);
            node(b, "C0", "Büroviertel", 250, 480, IntersectionControl.NONE);
            node(b, "C1", "Südplatz", 400, 480, IntersectionControl.PRIORITY_SIGNS);
            node(b, "Z", "Markt", 500, 480, IntersectionControl.PRIORITY_SIGNS);
            node(b, "C2", "Südost", 600, 480, IntersectionControl.PRIORITY_SIGNS);
            node(b, "P1", "Parkplatz Süd", 500, 600, IntersectionControl.NONE);
            node(b, "T1", "Tankstelle", 600, 600, IntersectionControl.NONE);
            node(b, "GW", "Gleis West", 300, 660, IntersectionControl.NONE);
            node(b, "GO", "Gleis Ost", 700, 660, IntersectionControl.NONE);
            node(b, "GK", "Wendeschleife Nord", 780, 625, IntersectionControl.NONE);
            node(b, "GL", "Wendeschleife Süd", 780, 695, IntersectionControl.NONE);
            for (String[] f : FOOT_NODES) {
                b.intersection(f[0], f[1], Double.parseDouble(f[2]), Double.parseDouble(f[3]), IntersectionControl.NONE, 0.0);
            }

            b.twoWayRoad("A1", "A2", RoadClass.MAIN, 1);
            b.twoWayRoad("A2", "A3", RoadClass.MAIN, 1);
            b.twoWayRoad("A3", "A4", RoadClass.MAIN, 2);
            b.twoWayRoad("A4", "RW", RoadClass.MAIN, 1);
            b.twoWayRoad("RO", "A6", RoadClass.MAIN, 1);
            ring(b, "RW", "RS", Math.PI, Math.PI / 2);
            ring(b, "RS", "RO", Math.PI / 2, 0.0);
            ring(b, "RO", "RN", 0.0, -Math.PI / 2);
            ring(b, "RN", "RW", -Math.PI / 2, -Math.PI);
            for (String[] pair : new String[][] {{"RN", "G1"}, {"RS", "S1"}, {"A2", "B1"}, {"B1", "B2"}, {"B2", "B3"},
                    {"A3", "B2"}, {"A4", "B3"}, {"A3", "C1"}, {"A4", "C2"}, {"C1", "Z"}, {"Z", "C2"}}) {
                b.twoWayRoad(pair[0], pair[1], RoadClass.COLLECTOR, 1);
            }
            for (String[] pair : new String[][] {{"W1", "B1"}, {"W3", "B1"}, {"W2", "B2"}, {"H1", "B3"},
                    {"C0", "C1"}, {"P1", "Z"}, {"T1", "C2"}}) {
                b.twoWayRoad(pair[0], pair[1], RoadClass.RESIDENTIAL, 1);
            }
            b.twoWayRoad("GW", "GO", RoadClass.TRACK, 1);
            b.oneWayRoad("GO-GK", "GO", "GK", RoadClass.TRACK, 1);
            b.oneWayRoad("GK-GL", "GK", "GL", RoadClass.TRACK, 1);
            b.oneWayRoad("GL-GO", "GL", "GO", RoadClass.TRACK, 1);
            SampleMaps.bikePath(b, "W3", "W2", "Radweg Nordallee",
                    List.of(new Vec2(200, 20), new Vec2(215, 6), new Vec2(385, 6), new Vec2(400, 20)));
            b.bikeConnection("W3").bikeConnection("W2");
            for (String[] pair : new String[][] {{"FRH", "FZN"}, {"FZN", "FZS"}, {"FZS", "FHZ"}, {"FZS", "FMW"}, {"FMW", "FMP"},
                    {"FMW", "FMN"}, {"FMN", "FMS"}, {"FMS", "FSP"}}) {
                b.twoWayRoad(pair[0], pair[1], RoadClass.FOOT_PATH, 1);
            }
            b.crossing("ampel-zentrum", "Fußgängerampel Zentrum", CrossingType.SIGNAL, "FZN-FZS");
            b.crossing("zebra-markt", "Zebrastreifen Markt", CrossingType.ZEBRA, "FMN-FMS");

            place(b, "einfahrt-west", "Einfahrt West", PlaceKind.DESTINATION, "A1", -12, 300, 0);
            place(b, "einfahrt-ost", "Einfahrt Ost", PlaceKind.DESTINATION, "A6", 1032, 300, 0);
            place(b, "wohnhof-birkenweg", "Wohnhof Birkenweg", PlaceKind.HOME, "W1", 44, 120, 18);
            place(b, "wohnhof-ahornweg", "Wohnhof Ahornweg", PlaceKind.HOME, "W3", 200, 4, 18);
            place(b, "wohnhof-lindenstrasse", "Wohnhof Lindenstraße", PlaceKind.HOME, "W2", 400, 4, 18);
            place(b, "buero-zentrum", "Büroviertel", PlaceKind.WORK, "C0", 234, 480, 12);
            place(b, "gewerbepark-nord", "Gewerbepark Nord", PlaceKind.WORK, "G1", 850, 84, 12);
            place(b, "markt-zentrum", "Markt", PlaceKind.SHOP, "Z", 500, 464, 6);
            place(b, "ersatzparkplatz", "Ersatzparkplatz", PlaceKind.PARKING, "P1", 500, 616, 4);
            place(b, "tankstelle", "Tankstelle", PlaceKind.FUEL, "T1", 600, 616, 0);
            place(b, "betriebshof", "Betriebshof", PlaceKind.DEPOT, "S1", 835, 536, 0);
            place(b, "feuerwache", "Feuerwache", PlaceKind.FIRE_STATION, "S1", 868, 536, 0);
            place(b, "polizeiwache", "Polizeiwache", PlaceKind.POLICE_STATION, "H1", 618, 20, 0);
            place(b, "rettungswache", "Rettungswache", PlaceKind.RESCUE_STATION, "H1", 582, 20, 0);
            place(b, "strassenbahn-depot", "Straßenbahndepot", PlaceKind.DEPOT, "GW", 284, 660, 0);
            place(b, BUS_TERMINUS, "Busbahnhof Südplatz", PlaceKind.TERMINUS, "C1", 400, 500, 0);
            transit(b);
            return b.build();
        } catch (MapValidationException e) {
            throw new IllegalStateException("Eingebaute Referenzstadt ist ungültig", e);
        }
    }

    /** Gehwegknoten: ID, Name, x, y (Radius 0). */
    private static final String[][] FOOT_NODES = {
        {"FRH", "Rathaus", "500", "250"},
        {"FZN", "Zentrum Nordseite", "500", "292"},
        {"FZS", "Zentrum Südseite", "500", "308"},
        {"FHZ", "Wartebereich Zentrum", "532", "313"},
        {"FMW", "Marktweg", "550", "420"},
        {"FMP", "Marktplatz", "522", "452"},
        {"FMN", "Markt Nordseite", "550", "476.5"},
        {"FMS", "Markt Südseite", "550", "483.5"},
        {"FSP", "Südpark", "550", "645"},
    };

    /** Endpunkt der Buslinie 1. */
    public static final String BUS_TERMINUS = "busbahnhof-suedplatz";
    /** Endpunkt der Straßenbahnlinie T. */
    public static final String TRAM_TERMINUS = "strassenbahn-depot";

    /**
     * Buslinie 1 (Ring, Takt 600 s) und Straßenbahnlinie T (Wendeschleife, Takt 900 s). Zulauf: zentrale Halte
     * eine Person je 30 s, Randhalte je 60 s; die Haltestelle Wendeschleife hat keinen Zulauf.
     */
    private static void transit(RoadNetwork.Builder b) {
        b.stop(new Stop("h-zentrum", "Zentrum", "A3-A4", 120, AccessClass.BUS));
        b.stop(new Stop("h-suedost", "Südost", "A4-C2", 100, AccessClass.BUS));
        b.stop(new Stop("h-markt", "Markt", "C2-Z", 60, AccessClass.BUS));
        b.line(new TransitLine("1", "Ring Südplatz", AccessClass.BUS, BUS_TERMINUS,
                List.of("C1-A3", "A3-A4", "A4-C2", "C2-Z", "Z-C1"),
                List.of(new TransitLine.LineStop("h-zentrum", 0.5, 30), new TransitLine.LineStop("h-suedost", 0.25, 60),
                        new TransitLine.LineStop("h-markt", 0.5, 30)), 600, 60, 60));
        b.stop(new Stop("t-parkstrasse-ost", "Parkstraße (stadtauswärts)", "GW-GO", 200, AccessClass.TRAM));
        b.stop(new Stop("t-wendeschleife", "Wendeschleife Ost", "GK-GL", 50, AccessClass.TRAM));
        b.stop(new Stop("t-parkstrasse-west", "Parkstraße (stadteinwärts)", "GO-GW", 160, AccessClass.TRAM));
        b.line(new TransitLine("T", "Parkstraße – Wendeschleife", AccessClass.TRAM, TRAM_TERMINUS,
                List.of("GW-GO", "GO-GK", "GK-GL", "GL-GO", "GO-GW"),
                List.of(new TransitLine.LineStop("t-parkstrasse-ost", 0.3, 60), new TransitLine.LineStop("t-wendeschleife", 0.6, 0),
                        new TransitLine.LineStop("t-parkstrasse-west", 0.5, 60)), 900, 120, 60));
    }

    private static void node(RoadNetwork.Builder b, String id, String name, double x, double y, IntersectionControl c) {
        b.intersection(id, name, x, y, c);
    }

    private static void place(RoadNetwork.Builder b, String id, String name, PlaceKind kind, String access,
                              double x, double y, int capacity) {
        b.place(new Place(id, name, kind, access, new Vec2(x, y), capacity));
    }

    /** Einspuriges Kreisverkehrsstück als Bogen gegen den Uhrzeigersinn (Bildschirmwinkel fallend). */
    private static void ring(RoadNetwork.Builder b, String from, String to, double fromAngle, double toAngle) {
        List<Vec2> arc = new ArrayList<>();
        int samples = 8;
        for (int i = 0; i <= samples; i++) {
            double a = fromAngle + (toAngle - fromAngle) * i / samples;
            double x = RING_CENTER.x() + RING_RADIUS * Math.cos(a);
            double y = RING_CENTER.y() + RING_RADIUS * Math.sin(a);
            arc.add(new Vec2(Math.round(x * 1e6) / 1e6, Math.round(y * 1e6) / 1e6));
        }
        b.road(new RoadNetwork.RoadSpec(from + "-" + to, "Kreisverkehr", from, to, RoadClass.COLLECTOR, arc, 30,
                List.of(new RoadNetwork.LaneSpec(RoadClass.COLLECTOR.defaultLaneWidthM(), null))));
    }
}
