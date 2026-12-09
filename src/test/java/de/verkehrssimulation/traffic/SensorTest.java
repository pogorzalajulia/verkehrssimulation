package de.verkehrssimulation.traffic;

import de.verkehrssimulation.map.Intersection;
import de.verkehrssimulation.map.IntersectionControl;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.tests.Check;
import de.verkehrssimulation.tests.TestRegistry;
import de.verkehrssimulation.traffic.sensor.MeasurementSet;
import de.verkehrssimulation.traffic.sensor.PhaseDemand;
import de.verkehrssimulation.traffic.sensor.Sensor;
import de.verkehrssimulation.traffic.sensor.SensorNetwork;
import de.verkehrssimulation.traffic.sensor.SensorReading;
import de.verkehrssimulation.traffic.sensor.SensorType;
import de.verkehrssimulation.traffic.sensor.VehicleObservation;

import java.util.List;

/** S09: virtuelle Schleife, Radar und Kamera, Messsatz je Sekunde, Nachfrage je Phase. */
public final class SensorTest {

    private SensorTest() {
    }

    /** Ampelkreuzung X: Hauptachse N–S (Hauptstraße), Nebenrichtung W–O (Wohnstraße), Arme 150 m. */
    static RoadNetwork cross() throws Exception {
        RoadNetwork.Builder b = RoadNetwork.builder("ampelkreuz", null);
        b.intersection("X", null, 0, 0, IntersectionControl.TRAFFIC_LIGHT);
        b.intersection("N", null, 0, -150, IntersectionControl.NONE);
        b.intersection("S", null, 0, 150, IntersectionControl.NONE);
        b.intersection("W", null, -150, 0, IntersectionControl.NONE);
        b.intersection("O", null, 150, 0, IntersectionControl.NONE);
        b.twoWayRoad("N", "X", RoadClass.MAIN, 1);
        b.twoWayRoad("S", "X", RoadClass.MAIN, 1);
        b.twoWayRoad("W", "X", RoadClass.RESIDENTIAL, 1);
        b.twoWayRoad("O", "X", RoadClass.RESIDENTIAL, 1);
        return b.build();
    }

    static List<SignalPhase> phases(RoadNetwork n) {
        Intersection x = n.intersection("X");
        return SignalPlans.phases(n, x, SignalTiming.DEFAULT);
    }

    static String straight(RoadNetwork n, String from, String to) {
        return n.movementsBetween(from, to).get(0).id();
    }

    private static VehicleObservation car(int id, String lane, double frontToLine, double speed, String movement) {
        return new VehicleObservation(id, lane, frontToLine, frontToLine + 4.5, speed, movement);
    }

    private static SensorReading reading(MeasurementSet m, String sensorId) {
        return m.readings().stream().filter(r -> r.sensor().id().equals(sensorId)).findFirst().orElseThrow();
    }

    public static void register(TestRegistry r) {
        r.add("Standardausstattung: je Zufahrtsspur Schleife, Hauptachse Radar, Nebenrichtung Kamera", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.standard(n, List.of("X"));
            Check.equal(8, s.sensorsAt("X").size(), "vier Spuren × zwei Sensoren");
            Check.equal(SensorType.RADAR, s.sensor("N-X-0:R").type(), "Hauptachse");
            Check.equal(SensorType.CAMERA, s.sensor("W-X-0:K").type(), "Nebenrichtung");
            Check.equal(SensorType.LOOP, s.sensor("O-X-0:S").type(), "Schleife");
        });
        r.add("Schleife: Durchfahren des ganzen Feldes in einem Subschritt erzeugt einen Impuls; Stehen genau einen", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.standard(n, List.of("X"));
            double len = n.lane("W-X-0").lengthM();
            double edge = SensorNetwork.loopFieldStartM(len);
            s.observeSubStep("W-X-0", edge - 6.0, edge + 9.0); // überspringt Feld (2 m) vollständig
            MeasurementSet m = s.measure("X", 1, List.of(), phases(n), false);
            Check.equal(1, reading(m, "W-X-0:S").impulses(), "Überfahrtsimpuls");
            Check.isFalse(reading(m, "W-X-0:S").occupied(), "danach frei");
            // Fahrzeug fährt aufs Feld und bleibt dort stehen: Präsenz und genau ein Einfahrtsimpuls.
            s.observeSubStep("W-X-0", edge - 0.4, edge + 0.6);
            int impulses = 0;
            for (int t = 2; t < 6; t++) {
                s.observeSubStep("W-X-0", edge + 0.6, edge + 0.6);
                MeasurementSet k = s.measure("X", t, List.of(car(7, "W-X-0", 4.0, 0.0, null)), phases(n), false);
                Check.isTrue(reading(k, "W-X-0:S").occupied(), "belegt bei t=" + t);
                impulses += reading(k, "W-X-0:S").impulses();
            }
            Check.equal(1, impulses, "genau ein Einfahrtsimpuls");
        });
        r.add("Schleife liegt 5 bis 3 m vor der Linie: ein an der Linie wartender Pkw belegt sie", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.standard(n, List.of("X"));
            MeasurementSet m = s.measure("X", 1, List.of(car(1, "W-X-0", 0.5, 0.0, null)), phases(n), false);
            Check.isTrue(reading(m, "W-X-0:S").occupied(), "Heck 5,0 m vor der Linie überdeckt das Feld");
            MeasurementSet far = s.measure("X", 2, List.of(car(1, "W-X-0", 5.2, 0.0, null)), phases(n), false);
            Check.isFalse(reading(far, "W-X-0:S").occupied(), "Front 5,2 m vor der Linie: Feld frei");
        });
        r.add("Reichweiten: Radar 80 m (Nebel 60 m), Kamera 100 m (Nebel 30 m)", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.standard(n, List.of("X"));
            List<VehicleObservation> obs = List.of(car(1, "N-X-0", 80.0, 10, null), car(2, "N-X-0", 80.1, 10, null),
                    car(3, "W-X-0", 100.0, 10, null), car(4, "W-X-0", 30.0, 10, null), car(5, "W-X-0", 31.0, 10, null));
            MeasurementSet clear = s.measure("X", 1, obs, phases(n), false);
            Check.equal(List.of(1), reading(clear, "N-X-0:R").vehicleIds(), "Radar 80,0 m ja, 80,1 m nein");
            Check.equal(List.of(3, 4, 5), reading(clear, "W-X-0:K").vehicleIds(), "Kamera bis 100 m");
            MeasurementSet fog = s.measure("X", 2, obs, phases(n), true);
            Check.isTrue(reading(fog, "N-X-0:R").vehicleIds().isEmpty(), "Radar bei Nebel 60 m");
            Check.equal(List.of(4), reading(fog, "W-X-0:K").vehicleIds(), "Kamera bei Nebel 30 m");
            Check.near(30.0, reading(fog, "W-X-0:K").rangeM(), 0.0, "wirksame Reichweite");
        });
        r.add("Nachfrage: wartend (< 2 m/s) zählt als Q, Ankunft ≤ 8 s als A, weiter entfernt gar nicht", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.standard(n, List.of("X"));
            String ns = straight(n, "N-X", "X-S");
            MeasurementSet m = s.measure("X", 1, List.of(car(1, "N-X-0", 2.0, 0.0, ns), car(2, "N-X-0", 40.0, 10.0, ns),
                    car(3, "N-X-0", 79.0, 9.0, ns)), phases(n), false);
            PhaseDemand main = m.demand().get("P1");
            Check.equal(1, main.queued(), "Q");
            Check.equal(1, main.arriving(), "A: 40 m bei 10 m/s = 4 s; 79 m bei 9 m/s ≈ 8,8 s zählt nicht");
            Check.equal(List.of(1, 2), main.vehicleIds(), "erkannte Fahrzeuge");
            Check.isFalse(m.demand().get("P2").hasDemand(), "gesunde Nullmeldung der Nebenrichtung");
            Check.isTrue(m.demand().get("P2").observed(), "Null ist ein gültiger Messwert");
        });
        r.add("Zwei Sensoren erfassen dasselbe Fahrzeug: es zählt je Phase nur einmal", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.of(n, List.of(Sensor.of("X", "W-X-0", SensorType.RADAR),
                    Sensor.of("X", "W-X-0", SensorType.CAMERA)));
            MeasurementSet m = s.measure("X", 1, List.of(car(9, "W-X-0", 10.0, 0.0, straight(n, "W-X", "X-O"))), phases(n), false);
            Check.equal(1, m.demand().get("P2").queued(), "einmal");
        });
        r.add("Ausfall meldet „unbekannt“; nur Schleife: geschätzte Anforderung; Spur ohne Messung: Ersatzanforderung", () -> {
            RoadNetwork n = cross();
            SensorNetwork s = SensorNetwork.standard(n, List.of("X"));
            s.setFailed("W-X-0:K", true);
            VehicleObservation waiting = car(4, "W-X-0", 0.5, 0.0, straight(n, "W-X", "X-O"));
            MeasurementSet first = s.measure("X", 1, List.of(waiting), phases(n), false);
            Check.isFalse(reading(first, "W-X-0:K").healthy(), "Kamera unbekannt");
            Check.contains(reading(first, "W-X-0:K").describe(), "unbekannt", "Text");
            PhaseDemand side = first.demand().get("P2");
            Check.isTrue(side.observed() && side.limited(), "nur Schleife: beobachtbar, eingeschränkt");
            Check.equal(1, side.queued(), "Belegung seit 1 s ergibt eine geschätzte Anforderung");
            Check.isTrue(side.estimated(), "als Schätzung gekennzeichnet");
            s.setFailed("W-X-0:S", true);
            MeasurementSet second = s.measure("X", 2, List.of(waiting), phases(n), false);
            PhaseDemand partial = second.demand().get("P2");
            Check.isTrue(partial.observed(), "O-X liefert weiter Messwerte");
            Check.contains(partial.note(), "W-X-0 ohne Messung", "Einschränkung benannt");
            Check.contains(partial.note(), "Ersatzanforderung", "unbeobachtete Spur wird nicht vergessen");
            Check.equal(1, partial.queued(), "Ersatzanforderung");
            s.setFailed("O-X-0:K", true);
            s.setFailed("O-X-0:S", true);
            MeasurementSet none = s.measure("X", 3, List.of(waiting), phases(n), false);
            Check.equal(List.of("P2"), none.unobservableGroups(), "Nebenrichtung ohne verlässliche Messung");
            Check.isFalse(none.allGroupsObservable(), "nicht alle Gruppen beobachtbar");
        });
    }
}
