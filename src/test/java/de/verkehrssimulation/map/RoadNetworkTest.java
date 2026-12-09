package de.verkehrssimulation.map;

import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;

import java.util.EnumSet;
import java.util.List;

public final class RoadNetworkTest {

    private RoadNetworkTest() {
    }

    public static void register(TestRegistry r) {
        r.add("Einstiegskarte: 5 Knoten, 8 gerichtete Straßen, Ziele an den Enden", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            Check.equal(5, n.intersections().size(), "Knoten");
            Check.equal(8, n.roads().size(), "gerichtete Straßen");
            Check.equal(4, n.places().size(), "Ziele");
            Check.near(160.0, n.road("W-K").lengthM(), 1e-9, "Länge W-K aus Geometrie");
            Check.equal("K-W", n.road("W-K").oppositeRoadId().orElse(null), "Gegenrichtung erkannt");
            Check.equal(0.0, n.intersection("W").radiusM(), "Kartenrand ohne Fläche");
            Check.isTrue(n.intersection("K").radiusM() > 3.0, "Kreuzung hat Fläche");
        });
        r.add("Rechtsverkehr: Spur 0 liegt rechts in Fahrtrichtung, auch in der Gegenrichtung", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            // W-K fährt nach Osten: rechts ist Süden (größeres y).
            Check.isTrue(n.lane("W-K-0").poseAt(50).position().y() > 120.0, "Ostrichtung südlich der Mitte");
            Check.isTrue(n.lane("K-W-0").poseAt(50).position().y() < 120.0, "Westrichtung nördlich der Mitte");
            // N-K fährt nach Süden: rechts ist Westen (kleineres x).
            Check.isTrue(n.lane("N-K-0").poseAt(50).position().x() < 160.0, "Südrichtung westlich der Mitte");
            Check.near(Math.PI / 2, n.lane("N-K-0").poseAt(10).headingRadians(), 1e-9, "Nach Süden = +90°");
        });
        r.add("Gerade Durchfahrt W→O ist so lang wie die Mittellinien (320 m)", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            List<Movement> ms = n.movementsBetween("W-K", "K-O");
            Check.equal(1, ms.size(), "eine Fahrbeziehung");
            Movement m = ms.get(0);
            Check.equal(TurnType.STRAIGHT, m.turnType(), "geradeaus");
            double total = n.lane("W-K-0").lengthM() + m.lengthM() + n.lane("K-O-0").lengthM();
            Check.near(320.0, total, 1e-6, "Gesamtlänge");
        });
        r.add("Abbiegearten an K: von W nach S rechts, nach N links, kein Wenden", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            Check.equal(TurnType.RIGHT, n.movementsBetween("W-K", "K-S").get(0).turnType(), "rechts");
            Check.equal(TurnType.LEFT, n.movementsBetween("W-K", "K-N").get(0).turnType(), "links");
            Check.isTrue(n.movementsBetween("W-K", "K-W").isEmpty(), "kein Wenden");
            Check.isTrue(n.movementsBetween("W-K", "K-S").get(0).speedLimitMps()
                    < n.movementsBetween("W-K", "K-N").get(0).speedLimitMps(), "enge Rechtskurve langsamer als Linkskurve");
        });
        r.add("Konflikte: Querverkehr schneidet sich, Gegenverkehr geradeaus nicht", () -> {
            RoadNetwork n = SampleMaps.starterCrossing();
            String wo = n.movementsBetween("W-K", "K-O").get(0).id();
            String sn = n.movementsBetween("S-K", "K-N").get(0).id();
            String ow = n.movementsBetween("O-K", "K-W").get(0).id();
            String wn = n.movementsBetween("W-K", "K-N").get(0).id();
            String sw = n.movementsBetween("S-K", "K-W").get(0).id();
            Check.isTrue(n.conflictsOf(wo).contains(sn), "W→O kreuzt S→N");
            Check.isFalse(n.conflictsOf(wo).contains(ow), "W→O und O→W parallel möglich");
            Check.isTrue(n.conflictsOf(wn).contains(ow), "Linksabbieger kreuzt Gegenverkehr");
            Check.isTrue(n.conflictsOf(sw).contains(ow), "Zusammenführung in K-W ist Konflikt");
        });
        r.add("Testnetz aus 8.5: Länge A→C 100 m, ausdrückliche Fahrbeziehung", () -> {
            RoadNetwork n = SampleMaps.testStraight();
            Movement m = n.movement("gerade-B");
            double total = n.lane("AB-0").lengthM() + m.lengthM() + n.lane("BC-0").lengthM();
            Check.near(100.0, total, 1e-6, "Gesamtlänge");
            Check.equal(1, n.movements().size(), "keine automatischen Zusatzbewegungen");
            Check.isFalse(n.lane("AB-0").allows(AccessClass.TRUCK), "nur Pkw zugelassen");
        });
        r.add("Validierung: fehlende Referenz meldet Pfad $.edges[1].to und Wert Z", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("kaputt", null);
            b.intersection("A", null, 0, 0, IntersectionControl.NONE);
            b.intersection("B", null, 50, 0, IntersectionControl.NONE);
            b.oneWayRoad("AB", "A", "B", RoadClass.RESIDENTIAL, 1);
            b.oneWayRoad("BC", "B", "Z", RoadClass.RESIDENTIAL, 1);
            MapValidationException ex = Check.throwsException(MapValidationException.class, b::build, "fehlender Knoten");
            Check.equal("$.edges[1].to", ex.problems().get(0).path(), "Pfad");
            Check.contains(ex.problems().get(0).message(), "'Z'", "Wert");
            Check.contains(ex.problems().get(0).message(), "fehlende Referenz", "Art");
        });
        r.add("Validierung: identische Endpunkte, doppelte IDs, verwaistes Ziel", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("kaputt2", null);
            b.intersection("A", null, 0, 0, IntersectionControl.NONE);
            b.intersection("A", null, 10, 0, IntersectionControl.NONE);
            b.oneWayRoad("AA", "A", "A", RoadClass.RESIDENTIAL, 1);
            MapValidationException ex = Check.throwsException(MapValidationException.class, b::build, "Fehler");
            String all = ex.getMessage();
            Check.contains(all, "doppelte Knoten-ID", "doppelt");
            Check.contains(all, "identisch", "Schleife");

            RoadNetwork.Builder c = RoadNetwork.builder("kaputt3", null);
            c.intersection("A", null, 0, 0, IntersectionControl.NONE);
            c.intersection("B", null, 50, 0, IntersectionControl.NONE);
            c.oneWayRoad("AB", "A", "B", RoadClass.RESIDENTIAL, 1);
            c.place(new Place("p", "Waise", PlaceKind.SHOP, "X", new Vec2(0, 0), 0));
            MapValidationException ex2 = Check.throwsException(MapValidationException.class, c::build, "Ziel ohne Knoten");
            Check.contains(ex2.getMessage(), "verwaistes Ziel", "Meldung");
        });
        r.add("Validierung: Fahrbeziehung zwischen nicht verbundenen Spuren wird abgewiesen", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("kaputt4", null);
            b.autoMovements(false);
            b.intersection("A", null, 0, 0, IntersectionControl.NONE);
            b.intersection("B", null, 50, 0, IntersectionControl.NONE);
            b.intersection("C", null, 100, 0, IntersectionControl.NONE);
            b.oneWayRoad("AB", "A", "B", RoadClass.RESIDENTIAL, 1);
            b.oneWayRoad("CB", "C", "B", RoadClass.RESIDENTIAL, 1);
            b.movement("falsch", "AB-0", "CB-0");
            MapValidationException ex = Check.throwsException(MapValidationException.class, b::build, "falsche Bewegung");
            Check.equal("$.movements[0]", ex.problems().get(0).path(), "Pfad");
        });
        r.add("Polylinie: Pose, Bogenlänge und Versatz", () -> {
            Polyline p = Polyline.of(new Vec2(0, 0), new Vec2(10, 0), new Vec2(10, 10));
            Check.near(20.0, p.length(), 1e-12, "Länge");
            Check.near(10.0, p.pointAt(15).x(), 1e-12, "x bei 15 m");
            Check.near(5.0, p.pointAt(15).y(), 1e-12, "y bei 15 m");
            Check.near(2.0, Polyline.of(new Vec2(0, 0), new Vec2(10, 0)).offset(2.0).start().y(), 1e-12, "rechts = +y");
            Polyline curve = Polyline.cubicBezier(new Vec2(0, 0), new Vec2(5, 0), new Vec2(10, 5), new Vec2(10, 10), 16);
            Check.isTrue(curve.length() > 14.14 && curve.length() < 20, "Bogen zwischen Sehne und Kontrollpolygon");
        });
        r.add("Mehrspurige Straße: Spurmitten nebeneinander, Index 0 außen rechts", () -> {
            RoadNetwork.Builder b = RoadNetwork.builder("zweispurig", null);
            b.intersection("A", null, 0, 0, IntersectionControl.NONE);
            b.intersection("B", null, 100, 0, IntersectionControl.NONE);
            b.twoWayRoad("A", "B", RoadClass.MAIN, 2);
            RoadNetwork n = b.build();
            double y0 = n.lane("A-B-0").poseAt(50).position().y();
            double y1 = n.lane("A-B-1").poseAt(50).position().y();
            Check.near(5.25, y0, 1e-9, "Spur 0: 3,5 + 1,75 m rechts der Mitte");
            Check.near(1.75, y1, 1e-9, "Spur 1 neben der Mittellinie");
            Check.isTrue(n.lane("B-A-0").poseAt(50).position().y() < -5.0, "Gegenrichtung Spur 0 außen");
            Check.equal(EnumSet.of(AccessClass.CAR, AccessClass.TRUCK, AccessClass.BUS, AccessClass.BICYCLE),
                    n.lane("A-B-0").allowedClasses(), "Standardzulassung");
        });
    }
}
