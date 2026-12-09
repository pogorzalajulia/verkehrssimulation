package de.verkehrssimulation.simulation;

import de.verkehrssimulation.environment.Weather;
import de.verkehrssimulation.environment.WeatherSetup;
import de.verkehrssimulation.events.PlannedEvent;
import de.verkehrssimulation.events.Severity;
import de.verkehrssimulation.map.ReferenceCityMap;
import de.verkehrssimulation.map.RoadClass;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.map.SampleMaps;
import de.verkehrssimulation.traffic.SignalMode;
import de.verkehrssimulation.vehicle.DrivingProfile;
import de.verkehrssimulation.vehicle.VehicleType;
import de.verkehrssimulation.walking.WalkingSetup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Eingebaute Szenarien; die Einstiegskarte ist das Startszenario der Anwendung. */
public final class ScenarioLibrary {

    public static final String STARTER_ID = "einstieg-m3";
    public static final String REFERENCE_ID = "referenzstadt";
    public static final String TEACHING_ID = "referenzstadt-lehrlauf";
    public static final String JAM_DETOUR_ID = "stau-umleitung-m5";
    public static final String ADAPTIVE_ID = "referenzstadt-adaptiv";
    public static final String EVENTS_ID = "referenzstadt-ereignisse";
    public static final String CORRIDOR_ID = "ereignisstrecke-s10";
    public static final String COLLISION_ID = "kollision-fehlerszenario";
    public static final String EMERGENCY_ID = "einsatzstrecke-s11";
    public static final String CITY_EMERGENCY_ID = "referenzstadt-einsatz";
    public static final String LINES_ID = "referenzstadt-linien";
    public static final String BIKE_ID = "radweg-bruecke-s12";
    public static final String GENERATED_RASTER_ID = "generiert-raster";
    public static final String GENERATED_RING_ID = "generiert-ring";
    public static final String VIOLATIONS_ID = "fehlverhalten-s16";
    /** Startwert der eingebauten generierten Karten. */
    public static final long GENERATED_SEED = 7;

    private static final Map<String, String> NAMES = new LinkedHashMap<>();

    static {
        NAMES.put(STARTER_ID, "Einstiegskarte (M3)");
        NAMES.put(REFERENCE_ID, "Referenzstadt – Referenztag ab 06:00");
        NAMES.put(TEACHING_ID, "Referenzstadt – Lehrlauf (verkürzte Zeiten)");
        NAMES.put(JAM_DETOUR_ID, "Stau und Umleitung (M5)");
        NAMES.put(ADAPTIVE_ID, "Referenzstadt – Lehrlauf, Ampeln adaptiv (A4 fest)");
        NAMES.put(EVENTS_ID, "Referenzstadt – Ereignisse und Wetterplan (S10)");
        NAMES.put(CORRIDOR_ID, "Ereignisstrecke – Baustelle, Panne, Sperrung (S10)");
        NAMES.put(COLLISION_ID, "Fehlerszenario – Kollision und Zufallsunfall (S10)");
        NAMES.put(VIOLATIONS_ID, "Fehlerszenario – zu schnell und Rotlichtverstoß (S16)");
        NAMES.put(EMERGENCY_ID, "Einsatzstrecke – schwerer Unfall, Rettungsgasse, Aufgabenplan (S11)");
        NAMES.put(CITY_EMERGENCY_ID, "Referenzstadt – Einsätze mit Ampelpriorität (S11)");
        NAMES.put(LINES_ID, "Referenzstadt – Bus, Straßenbahn, Rad- und Fußverkehr (S12)");
        NAMES.put(BIKE_ID, "Radweglücke und gesperrte Brücke – Kfz und Rad im Vergleich (S12)");
        NAMES.put(GENERATED_RASTER_ID, "Generierte Rasterstadt (Startwert " + GENERATED_SEED + ", S13)");
        NAMES.put(GENERATED_RING_ID, "Generierte Ringstadt mit Kurven (Startwert " + GENERATED_SEED + ", S13)");
    }

    private ScenarioLibrary() {
    }

    public static List<String> ids() {
        return List.copyOf(NAMES.keySet());
    }

    public static String name(String id) {
        return NAMES.getOrDefault(id, id);
    }

    public static Scenario byId(String id) {
        return switch (id) {
            case STARTER_ID -> starter();
            case REFERENCE_ID -> referenceCity(DayProfile.REFERENCE);
            case TEACHING_ID -> referenceCity(DayProfile.TEACHING);
            case JAM_DETOUR_ID -> jamDetour(SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED));
            case ADAPTIVE_ID -> adaptiveTeaching();
            case EVENTS_ID -> referenceEvents();
            case CORRIDOR_ID -> incidentCorridor(SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED)
                    .withRandomAccidents(false).withStartSecondOfDay(10 * 3600));
            case COLLISION_ID -> collisionErrorScenario();
            case VIOLATIONS_ID -> violationScenario();
            case EMERGENCY_ID -> emergencyCorridor();
            case CITY_EMERGENCY_ID -> referenceEmergencies();
            case LINES_ID -> referenceLines();
            case BIKE_ID -> bikeBridge();
            case GENERATED_RASTER_ID -> generated(de.verkehrssimulation.editor.CityGenerator.Variant.RASTER, GENERATED_SEED);
            case GENERATED_RING_ID -> generated(de.verkehrssimulation.editor.CityGenerator.Variant.RING, GENERATED_SEED);
            default -> throw new IllegalArgumentException("Unbekanntes Szenario '" + id + "'.");
        };
    }

    /**
     * Referenzstadt mit Standardflotte (30 Fahrzeuge einschließlich vier Einsatzfahrzeugen),
     * begrenztem Parken und automatisch erzeugten Tagesabläufen aus Startwert 42.
     */
    public static Scenario referenceCity(DayProfile profile) {
        RoadNetwork network = ReferenceCityMap.build();
        boolean teaching = profile == DayProfile.TEACHING;
        return new Scenario(teaching ? TEACHING_ID : REFERENCE_ID, name(teaching ? TEACHING_ID : REFERENCE_ID),
                "Hauptachse mit Nebenstrecke, Kreisverkehr, Wohn-, Arbeits- und Einkaufsorten; begrenzte Stellplätze. "
                        + (teaching ? "Ausdrücklich verkürzte Zeiten für Lehr- und Testläufe." : "Abfahrten 06:00–08:00, Rückfahrten 15:00–18:00."),
                network, SimulationConfig.defaults(), profile, FleetConfig.reference(), List.of());
    }

    /**
     * Lehrlauf der Referenzstadt mit stadtweit adaptiven Ampeln; die Kreuzung A4 überschreibt die
     * Vorgabe mit dem festen Programm (Auswahl Stadt/Kreuzung, Abschnitt 6.3 „Konfiguration“).
     */
    public static Scenario adaptiveTeaching() {
        Scenario base = referenceCity(DayProfile.TEACHING);
        SimulationConfig config = base.config().withSignalMode(SignalMode.ADAPTIVE).withSignalOverride("A4", SignalMode.FIXED);
        return new Scenario(ADAPTIVE_ID, name(ADAPTIVE_ID), "Wie der Lehrlauf; A3 steuert adaptiv nach Sensoren, A4 behält den "
                + "festen 40/20-s-Umlauf. Sensoren und Ausfälle lassen sich in der Sandbox auslösen.", base.network(), config,
                base.dayProfile(), base.fleet(), base.spawns());
    }

    /**
     * M3-Prototypaufstellung mit 15 Pkw (Abschnitt 5.1.1): zwei fahren sofort los – eines auf der
     * festen Folge W → K → O, eines mit berechnetem Weg S → K → N –, die übrigen starten gestaffelt.
     * V5 und V6 wollen zur selben Zeit an derselben Einfahrt starten und fädeln nacheinander ein.
     * Vereinfachtes Parken ohne Kapazitätsgrenze.
     */
    public static Scenario starter() {
        RoadNetwork network = SampleMaps.starterCrossing();
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        addCar(spawns, "W", "ziel-O", 0, List.of("W-K", "K-O"));
        addCar(spawns, "S", "ziel-N", 0, List.of());
        addCar(spawns, "N", "ziel-W", 5, List.of());
        addCar(spawns, "O", "ziel-S", 8, List.of());
        addCar(spawns, "W", "ziel-N", 12, List.of());
        addCar(spawns, "W", "ziel-S", 12, List.of());
        addCar(spawns, "S", "ziel-O", 18, List.of());
        addCar(spawns, "N", "ziel-S", 22, List.of("N-K", "K-S"));
        addCar(spawns, "O", "ziel-W", 26, List.of());
        addCar(spawns, "S", "ziel-W", 30, List.of());
        addCar(spawns, "W", "ziel-O", 34, List.of());
        addCar(spawns, "N", "ziel-O", 40, List.of());
        addCar(spawns, "O", "ziel-N", 45, List.of());
        addCar(spawns, "S", "ziel-N", 50, List.of());
        addCar(spawns, "W", "ziel-S", 60, List.of());
        return new Scenario(STARTER_ID, name(STARTER_ID),
                "Eine Kreuzung, vier Zufahrten, 15 Pkw mit festen und berechneten Routen.",
                network, SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED), DayProfile.REFERENCE,
                null, spawns);
    }

    /** Pendler (Q → Ziel Ost), Veranstaltungsabfahrt (Halle → Ziel Ost) und Querverkehr auf der Hauptachse. */
    static final int JAM_COMMUTERS = 10;
    static final int JAM_EVENT_CARS = 36;
    static final long JAM_EVENT_START_S = 30;

    /**
     * Stau und Umleitung (M5-Abnahme): Zwölf Pendler fahren ab t = 0 alle 8 s von „Pendler West“ los
     * und wählen bei freier Strecke den kürzeren Weg über K. Ab t = 30 s verlassen 34 Pkw die Halle in
     * Richtung Osten; vor der Ampel K (Nebenrichtung) wächst eine Warteschlange. Sobald die 3/30/5-Regel
     * einen Stau meldet, prüfen die Pendler vor B ihre Restfahrzeit; erreicht die Ersparnis der Route
     * über U und V die Schwelle (Standard 45 s), biegen sie bei B ab. Vier Fahrzeuge queren auf der
     * Hauptachse. Der Stau löst sich auf, wenn die Halle geleert ist.
     */
    public static Scenario jamDetour(SimulationConfig config) {
        RoadNetwork network = SampleMaps.jamDetour();
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (int i = 0; i < JAM_COMMUTERS; i++) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "pendler-west", "ziel-ost",
                    8L * i, List.of(), "Pendeln"));
        }
        for (int i = 0; i < JAM_EVENT_CARS; i++) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "halle", "ziel-ost",
                    JAM_EVENT_START_S + i, List.of(), "Veranstaltungsende"));
        }
        long[] cross = {10, 50, 90, 130};
        for (int i = 0; i < cross.length; i++) {
            boolean south = i % 2 == 0;
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, south ? "nord" : "sued",
                    south ? "sued" : "nord", cross[i], List.of(), "Querverkehr"));
        }
        return new Scenario(JAM_DETOUR_ID, name(JAM_DETOUR_ID),
                "Veranstaltungsabfahrt staut sich vor einer Ampel; Pendler auf der langen Zufahrt nehmen die "
                        + "Umleitung, sobald sie mindestens die gewählte Mindestersparnis bringt.",
                network, config, DayProfile.REFERENCE, null, spawns);
    }

    /** Wetterplan des Ereignisszenarios: Regen, Schnee, Glätte, Nebel, wieder klar (Abschnitt 6.6.1, Planmodus). */
    public static WeatherSetup eventsWeatherPlan() {
        return WeatherSetup.plan(Weather.CLEAR, 120L, Weather.RAIN, 360L, Weather.SNOW, 600L, Weather.ICE,
                840L, Weather.FOG, 1080L, Weather.CLEAR);
    }

    /**
     * Referenzstadt im Lehrlauf mit mehreren gleichzeitig wirkenden Ereignissen (Katalog D1–D7, D10):
     * Baustelle auf der rechten Spur A3–A4 (900 s, Nachbarspur 20 km/h), befristete Sperrung B2–B3
     * (300 s), Panne von V7, Ampelausfall A4 (120 s), hohe Nachfrage zum Markt (8 Fahrten in 600 s) und
     * ein Wetterplan. Zufallsunfälle sind eingeschaltet; regeltreue Fahrweise.
     */
    public static Scenario referenceEvents() {
        Scenario base = referenceCity(DayProfile.TEACHING);
        List<PlannedEvent> events = List.of(
                new PlannedEvent.Construction(30, "A3-A4-0", 60, 140, 900, 20),
                new PlannedEvent.Closure(90, "B2-B3", 300),
                new PlannedEvent.Breakdown(60, 7),
                new PlannedEvent.SignalFailure(200, "A4", 120),
                new PlannedEvent.HighDemand(400, "markt-zentrum", 8, 600, 300));
        return new Scenario(EVENTS_ID, name(EVENTS_ID), "Lehrlauf der Referenzstadt mit Baustelle, Sperrung, Panne, "
                + "Ampelausfall, hoher Nachfrage zum Markt und Wetterplan (Regen → Schnee → Glätte → Nebel → klar). "
                + "Regeltreue Fahrweise; Zufallsunfälle aktiv. Start 07:40 (Lehrlauf ohne Uhrzeitbezug), damit die "
                + "Morgendämmerung sichtbar ausläuft.", base.network(), base.config().withStartSecondOfDay(7 * 3600 + 40 * 60),
                base.dayProfile(),
                base.fleet(), base.spawns(), eventsWeatherPlan(), events, List.of());
    }

    /**
     * Ereignisstrecke: Pendler von West nach Ost, Baustelle auf der rechten Spur W–A, Panne von V3 auf
     * der zweispurigen Strecke (Vorbeifahrt links), danach befristete Sperrung A–O mit Umleitung über U
     * und V. Regeltreue Fahrweise, ohne Zufallsunfälle.
     */
    public static Scenario incidentCorridor(SimulationConfig config) {
        RoadNetwork network = SampleMaps.incidentCorridor();
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "west", "ost", 8L * i, List.of(),
                    "Pendeln"));
        }
        addServices(spawns, "polizei-u", "rettung-u", "feuerwehr-u", "betriebshof-u");
        List<PlannedEvent> events = List.of(
                new PlannedEvent.Construction(5, "W-A-0", 150, 250, 240, 20),
                new PlannedEvent.Breakdown(55, 3),
                new PlannedEvent.Closure(100, "A-O", 240));
        return new Scenario(CORRIDOR_ID, name(CORRIDOR_ID), "Baustelle mit 20 km/h auf der Nachbarspur, Panne mit "
                + "Vorbeifahrt, Sperrung der Engstelle A–O mit Umleitung (Modus " + config.closureStrategy().label() + ").",
                network, config, DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(), events, List.of());
    }

    /**
     * Fehlerszenario (absichtlich erzeugter Fehler, getrennt vom regeltreuen Betrieb): V2 fährt mit dem
     * Profil „unaufmerksam“ hinter V1 auf die Stoppkreuzung zu und fährt auf (Ursache Kollision).
     * Ein vorbereiteter Zufallswert löst beim ersten gültigen Zufallsversuch (t = 60 s) einen leichten
     * Zufallsunfall auf der Hauptachse aus (Ursache Zufallsereignis). Querverkehr auf der Hauptachse.
     */
    public static Scenario collisionErrorScenario() {
        RoadNetwork network = SampleMaps.stopCross();
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "nord", "sued", 0, List.of(), "Testfahrt"));
        spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.INATTENTIVE, "nord", "sued", 4, List.of(),
                "Fehlerfahrt (unaufmerksam)"));
        spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "nord", "sued", 30, List.of(), "Testfahrt"));
        for (int i = 0; i < 8; i++) {
            boolean east = i % 2 == 0;
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, east ? "west" : "ost",
                    east ? "ost" : "west", 10L + 12L * i, List.of(), "Querverkehr"));
        }
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.POLICE, "wache-nord"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.TOW_TRUCK, "abschlepp-nord"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.POLICE, "wache-ost"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.TOW_TRUCK, "abschlepp-ost"));
        return new Scenario(COLLISION_ID, name(COLLISION_ID), "Absichtlich erzeugter Fehler: ein unaufmerksamer Pkw "
                + "fährt an der Stoppkreuzung auf; dazu ein vorbereiteter Zufallsunfall. Beide erscheinen mit eigener Ursache.",
                network, SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withStartSecondOfDay(10 * 3600),
                DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(), List.of(), List.of(0.0, 0.0, 0.3));
    }

    /**
     * Fehlerszenario „Regelverstöße“ (S16, Abschnitt 5.2): Referenzstadt mit festen Ampeln und regeltreuem Durchgangsverkehr auf
     * der Hauptachse. Ein Pkw mit dem Profil „zu schnell“ fährt zweimal über die Hauptachse (bis 60 statt 50 km/h). Acht Fahrten
     * mit dem Profil „missachtet Rot“ kommen aus der Lindenstraße über die Nebenzufahrt B2-A3: Zeigt A3 dort Rot, wird die
     * Absicht protokolliert; eingefahren wird nur, wenn die Konfliktprüfung es erlaubt (sonst „erst bei Grün“). Alle Fälle
     * stehen im Protokoll und in den Kennzahlen; regeltreue Fahrzeuge bleiben unberührt.
     */
    public static Scenario violationScenario() {
        RoadNetwork network = ReferenceCityMap.build();
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            boolean east = i % 2 == 0;
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, east ? "einfahrt-west" : "einfahrt-ost",
                    east ? "einfahrt-ost" : "einfahrt-west", 5L + 13L * i, List.of(), "Durchgangsverkehr"));
        }
        spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.SPEEDING, "einfahrt-ost", "einfahrt-west", 20, List.of(),
                "Fehlverhalten: zu schnell"));
        spawns.add(new Scenario.VehicleSpawn(VehicleType.MOTORCYCLE, DrivingProfile.SPEEDING, "einfahrt-west", "einfahrt-ost", 110,
                List.of(), "Fehlverhalten: zu schnell"));
        for (int i = 0; i < 8; i++) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.RED_LIGHT, "wohnhof-lindenstrasse", "buero-zentrum",
                    15L + 37L * i, List.of("W2-B2", "B2-A3", "A3-C1", "C1-C0"), "Fehlverhalten: missachtet Rot"));
        }
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.POLICE, "polizeiwache"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.AMBULANCE, "rettungswache"));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.TOW_TRUCK, "betriebshof"));
        return new Scenario(VIOLATIONS_ID, name(VIOLATIONS_ID), "Ausdrücklich benanntes Fehlverhalten: ein Pkw und ein Motorrad "
                + "fahren 20 % über dem Straßenlimit, acht Pkw missachten Rot an A3 (Einfahrt nur bei freier Konfliktfläche). "
                + "Absicht, Ausführung und Fälle ohne Verstoß stehen im Protokoll; Durchgangsverkehr fährt regeltreu.",
                network, SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withStartSecondOfDay(10 * 3600),
                DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(), List.of(), List.of());
    }

    /**
     * Einsatzstrecke (S11): Pendelverkehr von A nach D und zur Parallelstraße; ein schwerer Unfall auf der
     * zweispurigen Hauptstraße B–C (erstes Fahrzeug ab 380 m) sperrt die ganze Richtung. Polizei,
     * Rettungswagen, Feuerwehr und Abschleppfahrzeug rücken von A aus; die Fahrzeuge bilden auf B–C eine
     * Rettungsgasse und weichen auf A–B an den rechten Rand aus. Die Stelle wird nach Absichern, Bergen,
     * Versorgen und Räumen freigegeben.
     */
    public static Scenario emergencyCorridor() {
        RoadNetwork network = SampleMaps.emergencyCorridor(RoadClass.MAIN);
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            spawns.add(new Scenario.VehicleSpawn(i % 6 == 5 ? VehicleType.TRUCK : VehicleType.CAR, DrivingProfile.REGULAR,
                    "start", "ziel", 3L * i, List.of(), "Pendeln"));
        }
        for (int i = 0; i < 4; i++) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "start", "parallel", 40L + 5L * i,
                    List.of(), "Parallelverkehr"));
        }
        addServices(spawns, "polizei-a", "rettung-a", "feuerwehr-a", "betriebshof-a");
        return new Scenario(EMERGENCY_ID, name(EMERGENCY_ID), "Schwerer Unfall auf der zweispurigen Hauptstraße: Alarmierung, "
                + "Zuteilung, Anfahrt mit Blaulicht und Martinshorn, Rettungsgasse, Aufgabenplan bis zur Freigabe, Rückfahrt "
                + "und Abschleppen. Die Parallelstraße reagiert nicht.", network,
                SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withRandomAccidents(false)
                        .withStartSecondOfDay(10 * 3600), DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(),
                List.of(new PlannedEvent.AccidentOnRoad(0, "B-C", 380, Severity.SEVERE)), List.of());
    }

    /**
     * Referenzstadt im Lehrlauf mit Einsätzen (S11): schwerer Unfall auf der zweispurigen Achse A3–A4
     * (Rettungsgasse zwischen den Ampeln, Priorität an A3/A4), danach ein mittlerer Unfall auf B1–B2 und
     * eine Panne. Standardflotte mit je einem Einsatzfahrzeug je Art; der zweite Einsatz wartet sichtbar.
     */
    public static Scenario referenceEmergencies() {
        Scenario base = referenceCity(DayProfile.TEACHING);
        List<PlannedEvent> events = List.of(
                new PlannedEvent.AccidentOnRoad(120, "A3-A4", 90, Severity.SEVERE),
                new PlannedEvent.AccidentOnRoad(200, "B1-B2", 60, Severity.MEDIUM),
                new PlannedEvent.Breakdown(420, 9));
        return new Scenario(CITY_EMERGENCY_ID, name(CITY_EMERGENCY_ID), "Lehrlauf der Referenzstadt mit einem schweren "
                + "Unfall auf A3–A4, einem mittleren Unfall auf B1–B2 und einer Panne. Einsatzfahrzeuge fordern an A3/A4 "
                + "Ampelpriorität an; Wartende Einsätze werden nach Schwere und Eingang bedient.", base.network(),
                base.config().withStartSecondOfDay(8 * 3600).withRandomAccidents(false), base.dayProfile(), base.fleet(),
                base.spawns(), WeatherSetup.clear(), events, List.of());
    }

    /**
     * Referenzstadt im Lehrlauf mit Linienbetrieb (S12): Buslinie 1 (Takt 600 s, zwei Busse) und
     * Straßenbahnlinie T (Takt 900 s), zwölf Fußgänger als Grundmenge und 24 zusätzliche Fußwege zwischen
     * 300 s und 1500 s. Ab 1800 s ist A4–C2 für 240 s gesperrt: Der Bus wartet auf seiner festen Linie und
     * meldet eine Linienunterbrechung, Pkw werden umgeleitet.
     */
    public static Scenario referenceLines() {
        Scenario base = referenceCity(DayProfile.TEACHING);
        return new Scenario(LINES_ID, name(LINES_ID), "Lehrlauf der Referenzstadt ab 07:00 mit Buslinie 1 (Ring Südplatz) und "
                + "Straßenbahnlinie T (Wendeschleife), Fußverkehr über die Fußgängerampel Zentrum und den Zebrastreifen Markt, "
                + "Radweg Nordallee. Sperrung A4–C2 ab 1800 s zeigt die Linienunterbrechung.", base.network(),
                base.config().withStartSecondOfDay(7 * 3600).withRandomAccidents(false), base.dayProfile(), base.fleet(),
                base.spawns(), WeatherSetup.clear(), List.of(new PlannedEvent.Closure(1800, "A4-C2", 240)), List.of(),
                new WalkingSetup(FleetConfig.DEFAULT_PEDESTRIANS, WalkingSetup.window(300, 1500, 24)));
    }

    /**
     * Radweglücke mit Brücke (S12): Je zwei Pkw und zwei Fahrräder fahren vor und nach der Sperrung der
     * Straßenbrücke C–D (60 s bis 900 s) von „Wohnen“ zum „Ziel“. Räder nutzen Uferweg, Lücke B–C auf der
     * Fahrbahn und die Radbrücke; Pkw müssen während der Sperrung über die Südbrücke.
     */
    public static Scenario bikeBridge() {
        RoadNetwork network = SampleMaps.bikeGap();
        List<Scenario.VehicleSpawn> spawns = new ArrayList<>();
        for (long t : new long[] {0, 120}) {
            spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "wohnen", "ziel", t, List.of(), "Pendeln"));
            spawns.add(new Scenario.VehicleSpawn(VehicleType.BICYCLE, DrivingProfile.REGULAR, "wohnen", "ziel", t + 5, List.of(), "Pendeln"));
        }
        return new Scenario(BIKE_ID, name(BIKE_ID), "Fahrräder bevorzugen Radwege und queren die Radweglücke B–C legal auf der "
                + "Fahrbahn (Zuschlag 15 % nur in der Wegwahl). Die Sperrung der Straßenbrücke zwingt Pkw auf den Umweg über die "
                + "Südbrücke; Räder fahren unverändert über die Radbrücke.", network,
                SimulationConfig.defaults().withParkingProfile(ParkingProfile.UNLIMITED).withRandomAccidents(false)
                        .withStartSecondOfDay(8 * 3600), DayProfile.REFERENCE, null, spawns, WeatherSetup.clear(),
                List.of(new PlannedEvent.Closure(60, "C-D", 840), new PlannedEvent.Closure(60, "D-C", 840)), List.of(), WalkingSetup.none());
    }

    /**
     * Generierte Stadt (S13): Karte aus dem Kartenzufallsstrom, Standardflotte (30 Fahrzeuge einschließlich je eines
     * Einsatzfahrzeugs), Lehrlauf. Gleicher Startwert ergibt dieselbe Karte und – mit demselben Laufstartwert –
     * denselben Lauf.
     */
    public static Scenario generated(de.verkehrssimulation.editor.CityGenerator.Variant variant, long mapSeed) {
        de.verkehrssimulation.editor.CityGenerator.Result result;
        try {
            result = de.verkehrssimulation.editor.CityGenerator.generate(variant, mapSeed);
        } catch (de.verkehrssimulation.map.MapValidationException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        String id = variant == de.verkehrssimulation.editor.CityGenerator.Variant.RASTER ? GENERATED_RASTER_ID : GENERATED_RING_ID;
        String name = mapSeed == GENERATED_SEED ? name(id) : "Generierte " + variant.label() + " (Startwert " + mapSeed + ", S13)";
        return new Scenario(id, name, variant.label() + " aus dem Kartenzufallsstrom mit Startwert " + mapSeed + " (" + result.attempts()
                + " Versuch(e)); Hauptachse, Nebenstraßen, Einbahnstraßen, Wohn- und Gewerbeziele, Wachen, Buslinie und Straßenbahn.",
                result.network(), SimulationConfig.defaults().withStartSecondOfDay(7 * 3600), DayProfile.TEACHING,
                FleetConfig.reference(), List.of());
    }

    /**
     * Szenario zu einer geladenen Kartendatei (S14) und ein Hinweis zur Eignung.
     *
     * @param note {@code null}, wenn die Referenzflotte auf das Netz passt, sonst der Grund für den Lauf ohne Flotte
     */
    public record LoadedMap(Scenario scenario, String note) {
    }

    /**
     * Startaufstellung für eine geladene Karte: Lehrlauf ab 07:00 mit der Standardflotte. Passt die Flotte nicht zum
     * Netz (fehlende Wohn- und Arbeitsorte, Wachen oder Linien), entsteht ein Lauf ohne Flotte, in dem die Sandbox
     * Fahrzeuge hinzufügen kann; der Grund wird genannt (Abschnitt 8.5: Eignung des Netzes für das Szenario).
     */
    public static LoadedMap forLoadedMap(de.verkehrssimulation.map.RoadNetwork network) {
        String id = "karte-" + network.id();
        String name = "Karte „" + network.name() + "“ (Datei, Rev. " + network.revision() + ")";
        SimulationConfig cfg = SimulationConfig.defaults().withStartSecondOfDay(7 * 3600);
        Scenario withFleet = new Scenario(id, name, "Aus einer Kartendatei geladen; Lehrlauf mit Standardflotte.", network, cfg,
                DayProfile.TEACHING, FleetConfig.reference(), List.of());
        try {
            withFleet.createSimulation();
            return new LoadedMap(withFleet, null);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            Scenario empty = new Scenario(id, name, "Aus einer Kartendatei geladen; ohne Flotte (" + ex.getMessage() + ").", network, cfg,
                    DayProfile.TEACHING, null, List.of());
            return new LoadedMap(empty, "Standardflotte passt nicht zur Karte: " + ex.getMessage()
                    + " – Lauf ohne Flotte, Fahrzeuge über die Sandbox hinzufügen.");
        }
    }

    /** Je ein Polizeiwagen, Rettungswagen, Feuerwehrfahrzeug und Abschleppfahrzeug an ihren Standorten. */
    static void addServices(List<Scenario.VehicleSpawn> spawns, String police, String rescue, String fire, String depot) {
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.POLICE, police));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.AMBULANCE, rescue));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.FIRE_ENGINE, fire));
        spawns.add(Scenario.VehicleSpawn.stationed(VehicleType.TOW_TRUCK, depot));
    }

    private static void addCar(List<Scenario.VehicleSpawn> spawns, String originNode, String destination,
                               long departure, List<String> fixedRoute) {
        spawns.add(new Scenario.VehicleSpawn(VehicleType.CAR, DrivingProfile.REGULAR, "ziel-" + originNode, destination,
                departure, fixedRoute, fixedRoute.isEmpty() ? "Testfahrt" : "Teststrecke"));
    }
}
