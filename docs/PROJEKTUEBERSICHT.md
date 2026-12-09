# Technische Projektübersicht (Meilenstein M1 / Segment S01)

Stand: 22.11.2026 (Nachträge S16, S17) · erstellt mit Claude Code nach dem Masterprompt „Verkehrssimulation JDK 27“.

**Nachtrag S17:** Der Einstieg für das Team ist jetzt `docs/UEBERGABE.md`; die Annahmentabelle in Abschnitt 6 bleibt
die Referenz für alle bezifferten Modellannahmen (verwendet in `docs/ESSAYGRUNDLAGE.md` Abschnitt 3.2).

## 1 Ziel

Mikroskopische 2D-Verkehrssimulation für den Desktop mit **Swing/Java2D** und ausschließlich der
**Java-Standardbibliothek**. Ziel-JDK für Entwicklung, Build, Tests und Abnahme: **JDK 27**.
Abnahmeumfang: mindestens 16.001 gezählte produktive Java-Zeilen unter `src/main/java`, technische
Grundlage für einen Essay mit mehr als 4.000 Wörtern (Abschnitt 1.1 des Auftrags).

## 2 Verifizierte Umgebung (S01, tatsächliche Ausgabe)

| Prüfung | Ergebnis am Ausführungsort (Cloud-Container von Claude Code, Linux x86_64) |
|---|---|
| Arbeitsordner | `/home/claude/verkehrssimulation` – zu Beginn leer, keine Vorarbeit, keine IDE-Konfiguration, keine Skripte |
| `java -version` | `openjdk version "21.0.13.0.3" 2026-10-24` (Ubuntu-Build, `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`) |
| `javac -version` | `javac 21.0.13.0.3` |
| JDK 27 | **nicht vorhanden und nicht installierbar**: Downloads von github.com/adoptium und api.adoptium.net werden vom Netzwerkfilter des Containers mit HTTP 403 abgewiesen. |
| `cloc` | nicht vorinstalliert (Messweg siehe `docs/UMFANGSMESSUNG.md`) |

**Nachtrag S16 (Interviewpunkt 99):** Am Ausführungsort ist jetzt **OpenJDK 27.0.1.1** verfügbar
(`27.0.1.1+4-1-26.10.1-Ubuntu`). Die Ubuntu-Pakete `openjdk-27-jdk-headless` und `openjdk-27-jre-headless` wurden ohne
Installation entpackt, weil die Bezugswege über java.net, adoptium.net und GitHub weiter gesperrt sind. `scripts/build.sh`
läuft ohne Überschreibung (`--release 27`) ohne Warnung, alle 291 Tests bestehen, und die Anwendung startet
(`docs/SCHLUSSPRUEFUNG.md`). Offen bleibt der Build auf den Rechnern des Teams.

*Ursprünglicher Stand S01:* Build, Tests und Start unter JDK 27 waren am Ausführungsort nicht möglich. Der Code verwendet nur reguläre Sprachmittel ohne Preview-Schalter, die bereits in
Java 21 verfügbar sind (Records, Switch-Ausdrücke, `sealed` Schnittstellen). Die Build-Skripte
verwenden standardmäßig `--release 27`; für die vorläufige Prüfung hier wurde ausdrücklich
`JAVA_RELEASE=21` gesetzt. **Ein Teammitglied muss den Build einmal auf einem Rechner mit JDK 27
ausführen** (`scripts/build.sh` bzw. `scripts\build.ps1` ohne Überschreibung) und die Ausgabe in
`docs/FORTSCHRITT.md` eintragen.

## 3 Startpfad

```sh
scripts/build.sh            # sauberer Build + alle Tests (POSIX)
scripts/run.sh              # startet die Anwendung
```

PowerShell: `scripts\build.ps1` und `scripts\run.ps1`. Details und Einzelbefehle: `README.md`.

## 4 Projektrollen

Der Auftrag nennt einmal ein „Viererteam“, verteilt die Arbeit aber auf **Person A** und **Person B**
und spricht durchgehend von „beiden Teammitgliedern“. Umgesetzt wird die Zweierteilung aus
Abschnitt 7.1; bei vier Personen können A und B jeweils von zwei Personen besetzt werden.
**Bitte im Team klären.**

| Rolle | Schwerpunkt | Pakete |
|---|---|---|
| Person A | Zeit, Bewegung, Fahrzeugzustand, Fahrten, Ziele, Routing; später Ablauf und Experimente | `simulation`, `vehicle`, `routing`, `statistics` |
| Person B | Straßen, Kreuzungen, Spuren, Geometrie, Kartendarstellung; später Editor und Bedienung | `map`, `editor`, `ui`, `storage` (Karten) |
| Beide | Schnittstellen, Ampeln/Regeln, Integration, Tests, Bewertung, Essay | `traffic`, `events`, `emergency`, `transit`, `walking` |

## 5 Abhängigkeiten der Teilsysteme (Planungsschritt 6)

```
map  ──►  routing  ──►  simulation (Fahrten, Takt)  ──►  statistics
 │           ▲               │   ▲
 │           │               ▼   │
 └──►  vehicle (Typdaten)   traffic (Regeln/Signale) ◄── events, environment, emergency, transit, walking
                             │
ui (view/controller) ──liest Snapshots──► simulation ◄──Befehle── ui.controller
storage ──Dateimodelle──► map / simulation (nur über validierte Datenobjekte)
```

Regeln: Modellpakete importieren niemals `javax.swing`/`java.awt` (Ausnahme: keine).
`ui` darf alles lesen, schreibt aber ausschließlich über Befehle (`SimulationCommand`).

## 6 Modellannahmen als benannte Standardwerte

Alle Werte sind **Simulationsparameter** (keine amtlichen Verkehrsregeln, keine Messdaten).
Sie stehen als Konstanten in `SimulationConfig`, `VehicleType` bzw. den genannten Klassen.

| Größe | Standard | Einheit | gültiger Bereich | Wirkung / Ort |
|---|---|---|---|---|
| Startzeit | 06:00 | Uhrzeit | 00:00–23:59 | `SimulationConfig.startSecondOfDay` |
| Subschritte je Sekunde | 10 | 1/s | 1–100, empfohlen 5/10/20 | Bewegungsauflösung, `SimulationClock` |
| Darstellungsziel | 30 | Bilder/s | fest | `SimulationController` |
| Startwert Zufall | 42 | – | beliebig `long` | `SimulationConfig.seed` |
| Flottengröße Normalstart | 30 (davon 4 Einsatz) | Fahrzeuge | 15–50 | ab S05 `FleetComposer` |
| Fußgängergrundmenge | 12 | Personen | 0–100 | `FleetConfig.pedestrians`, `walking/WalkingSetup` (zusätzliche Starts in Zeitfenstern) |
| Gehtempo / Aufenthalt am Ziel | 1,4 / 30–120 | m/s bzw. s | fest | `walking/Pedestrian`, `simulation/WalkingService` |
| Startplatz frei / Querungswunsch | kein Mensch näher als 1 / bis 3 vor dem Bordstein | m | fest | `WalkingService` |
| Fußgängerampel | Fahrzeuggrün ≥ 20, Gelb 3, Alles-Rot 2, Fußgängergrün 8, Räumen bis frei (≥ 2) | s | fest | `walking/CrossingSignal` |
| Haltelinie vor Übergang | 1 vor der Querungsfläche (Breite 4 m) | m | fest | `WalkingService.STOP_LINE_GAP_M` |
| Takt Bus / Straßenbahn | 600 / 900 | s | > 0 je Linie | `map/TransitLine` |
| Kapazität Bus / Straßenbahn | 60 / 120 | Personen | fest | `VehicleType.passengerCapacity` |
| Haltezeit Bus / Straßenbahn | 8 + A + 2·E / 12 + ⌈(A+E)/2⌉ | s | fest | `transit/PassengerExchange` |
| Fahrplan | freie Fahrzeit × 1,3 + 12 s je Knoten + Sollhaltezeit aus mittlerer Nachfrage (≥ 10 s) | s | fest | `transit/Timetable` |
| Zulauf | zentral 1 Person/30 s, Rand 1/60 s, Endpunkt 1/60 s je Linie | – | je Halt | `TransitLine.LineStop` |
| Einstieg am Endpunkt / Wendezeit | ab 60 s vor Sollabfahrt / 60 s (Bestandsprüfung) | s | fest | `simulation/TransitService` |
| Radverkehr: Zuschlag Fahrbahn im Mischnetz | 15 | % | fest | `DijkstraRoutePlanner.BIKE_ROAD_SURCHARGE` |
| Editor: Raster / freie Platzierung | 5 / 0,1 | m | Raster zuschaltbar | `editor/MapDraft.GRID_M` |
| Editor: Kurvenabtastung | ≤ 4 (Punkte auf 1 mm gerundet) | m | fest | `editor/CurveGeometry.SAMPLE_SPACING_M` |
| Editor: Spuren je Richtung | 1–4 vorwärts, 0–4 Gegenrichtung (0 = Einbahn) | Spuren | Editor | `MapDraft.MAX_LANES` |
| Generator Rasterstadt | 5 × 4 Knoten, 220 m ± 20 m, Hauptachse 1–2 Spuren, ≥ 2 Zusatzwege, 20 % Einbahn | – | Startwert, Strom 6 | `editor/CityGenerator` |
| Generator Ringstadt | 8 Ringknoten, 320 m ± 25 m, Ring als Kurven, 4 Radialen, 15 % Einbahn | – | Startwert, Strom 6 | `editor/CityGenerator` |
| Generator: Versuche | höchstens 8 | – | fest | `CityGenerator.MAX_ATTEMPTS` |
| Dateiformat | Version 1 (`kind`: `map`, `state`, `result`) | – | fest | `storage/FileKind.SCHEMA_VERSION`, `docs/DATEIFORMAT.md` |
| JSON-Schachtelungstiefe | höchstens 200 Ebenen | – | fest | `storage/json/JsonParser.MAX_DEPTH` |
| Einzeilige Darstellung beim Schreiben | bis 100 Zeichen | Zeichen | fest | `JsonWriter.INLINE_LIMIT` |
| Sicherung | `<name>.sicherung.json` im selben Ordner | – | fest | `SafeFileWriter.backupOf` |
| Spurbreite in Kartendateien | 0,5–10 | m | Datei | `MapCodec` |
| Zeitreihen | je vollendeter Sekunde, 9 Spalten (seit S15 mit Strecke und aktiver Fahrzeugzeit) | s | fest | `statistics/TimeSeries` |
| Messfenster eines Ergebnisses | [von, bis) in Ticks; Vergleichsszenario: [600, 4200) = 06:10–07:10; sonst im Fenster [Laufbeginn, jetzt) | s | Szenario/Kommandozeile/Fenster | `simulation/RunMeasurement`, `Scenario.MeasurementWindow` |
| Vergleich: Start / Aufwärmen / Fenster | 06:00 / 600 / 3 600 | – / s / s | fest | `experiment/ExperimentPlan` |
| Vergleich: Startwerte | 42 (Referenz), 43–46 (Wiederholung) | – | Menü/`--seeds` | `ExperimentPlan.REPETITION_SEEDS` |
| Vergleich: Anforderungsabstand / Muster / Aufenthalt | 10–30 s (schwach 60–150 s) / 3 Haupt : 1 Neben (schwach abwechselnd) / 30 s | s | je Versuch | `experiment/Experiment`, `ComparisonScenarios` |
| Vergleich: Zufallsstrom des Fahrtenplans | Startwert + 7 000 019 | – | fest | `ExperimentPlan.DEMAND_STREAM_OFFSET` |
| Vergleichskreuzung | A3 (Hauptachse A2–A3–A4) | – | fest | `ExperimentPlan.FOCUS_INTERSECTION` |
| Rückstau-Messung | erstes Fahrzeug ≤ 15 m vor der Haltelinie, Lücke ≤ 8 m, unter 0,5 m/s | m | fest | `Simulation.QUEUE_HEAD_MAX_M`, `QUEUE_GAP_MAX_M` |
| Zufallsversuche im Vergleich | vorbereitet je (Startwert, Tick, Straße) | – | `config.accidentDraws` | `simulation/AccidentDraws` |
| Straßenlimits einhalten | an (Standard) / aus: nur Fahrzeuglimit und Kurventempo | – | Laufeinstellungen | `SimulationConfig.respectRoadLimits` |
| Standabstand | 2,0 | m | 0,5–10 (seit S16 in den Laufeinstellungen) | Fahrzeugfolge |
| Zeitabstand | 2,0 | s | 0,5–5 (seit S16 in den Laufeinstellungen) | Fahrzeugfolge |
| Fahrprofile (Tempo × / Zeitabstand ×) | regeltreu 1,0/1,0 · vorausschauend 0,9/1,25 · unaufmerksam (nur Fehlerszenario) · „Fehlverhalten: zu schnell“ 1,2/1,0 · „Fehlverhalten: missachtet Rot“ 1,0/1,0 | – | Szenario, Sandbox (S16) | `vehicle/DrivingProfile` |
| Erkennung „zu schnell“ | über Straßenlimit + 1 km/h, nur bei eingeschalteten Straßenlimits; eine Meldung je Fahrzeug und Straße mit Höchstwert | km/h | fest | `Simulation.SPEEDING_TOLERANCE_MPS` |
| „missachtet Rot“ | überspringt nur die Signalprüfung; Konflikt-, Vorfahrts- und Ausfahrtsprüfung bleiben | – | fest | `PriorityTrafficRules`, `TrafficRules.EntryRequest#ignoreRed` |
| Haltentscheidung am geschlossenen Übergang (S16) | erstmals: Betriebsbremse + ein Subschritt Weg; danach milder (−0,3 m) | m | fest | `WalkingService.decidesToStop` |
| Reaktionszeit (Vorausschau) | 1,0 | s | fest | Bremsprüfung |
| Hauptgrün / Nebengrün (fest) | 40 / 20 | s | 5–120 | ab S07 |
| Adaptives Grün | 15–50 | s | fest | `AdaptiveSignalController` |
| Rang je Phase | 2·Q + A + min(W,120)/15 | – | fest | Gleichstand: älteste Anforderung, dann Phasen-ID |
| Fairness | 90 | s | fest | überfällige Anforderung zuerst |
| Ampelmodus | fest (stadtweit), je Kreuzung überschreibbar | – | fest/adaptiv | `SimulationConfig.signalMode/signalOverrides` |
| Schleife | Messfeld 5–3 m vor der Linie (2 m) | m | fest | `SensorNetwork` |
| Radar / Kamera | 80 / 100 (Nebel 60 / 30) | m | fest | `SensorType` |
| Wartend (Q) / Ankömmling (A) | < 2 m/s / Ankunft ≤ 8 s | – | fest | `SensorNetwork` |
| Ersatzprogramm / Rückkehr | 3 s ohne Messung / 5 s beobachtbar | s | fest | `SignalPlant` |
| Gelb / Alles-Rot | 3 / 2 | s | fest | ab S07 |
| Stau | ≥ 3 Fzg., ≥ 30 s, < 5 km/h, Lücke ≤ 12 m | – | fest | `traffic/CongestionDetector` |
| Mindestvorteil Stauumleitung | 45 | s | 30–60 (ganzzahlig) | `SimulationConfig.rerouteThresholdS`, Werkzeugleiste |
| Abflusszeit je wartendem Fahrzeug | 2 | s | fest | `LiveTravelTimeEstimator` |
| Signalanteil ohne Vorgeschichte | 20 | s | fest | `SignalController.secondsUntilGreen` |
| Spurwechseldauer / Pause danach | 2 / 6 | s | fest | `simulation/LaneChangeController` |
| Spurwechsel: Vorteil links / Rechtsfahrgebot / Höflichkeit | 0,4 / 0,3 / 0,3 | m/s² bzw. – | fest | `LaneChangeController` |
| Sicherheitsgrenze Spurwechsel (Verzögerung) | 2,0 | m/s² | fest (notwendig: Betriebsbremse) | `LaneChangeController` |
| Wetter (Tempo / Bremsen / Sicht / Unfall) | klar 1,00/1,00/150 m/1,0 · Regen 0,85/0,75/100 m/1,4 · Schnee 0,70/0,55/75 m/1,9 · Glätte 0,55/0,30/100 m/2,4 · Nebel 0,65/1,00/35 m/1,6 | – | fest | `environment/Weather` |
| Wettermodus | manuell klar | – | manuell / Zufall (alle 900 s, p = 0,30) / Plan; seit S16 in den Laufeinstellungen umstellbar | `WeatherSetup` je Szenario |
| Tageslicht | Dämmerung 06:00–08:00 und 18:00–20:00 | Uhrzeit | fest | `environment/Daylight` (nur Darstellung) |
| Zufallsunfall | Prüfung alle 60 s je Straßenrichtung, p = min(0,02; 0,004·D·Wetterfaktor) | – | an/aus | `events/RandomAccidentModel`, `SimulationConfig.randomAccidents` |
| Unfallschwere | \|Δv\| < 3 leicht, < 8 mittel, sonst schwer; Zufall 60/30/10 % | m/s | fest | `events/Severity` |
| Aufgaben | Absichern 45, Versorgen 90, Bergen 120, Räumen 60 | s | fest | `events/TaskKind` |
| Sperrflächenzuschlag | Panne 1, leicht 2, mittel 10, schwer 15 (ganze Richtung) | m | fest | `simulation/IncidentEngine` |
| Disposition | sofort, nach Freiwerden, bei neuer Sperrlage, sonst alle 15 | s | fest | `events/DispatchPolicy` |
| Ankunft / behinderte Anfahrt | ≤ 15 m vor dem Anfahrtspunkt / ≥ 3 s Stillstand bis 100 m (≥ 30 s bis 300 m) | m bzw. s | fest | `simulation/EmergencyService` |
| Seitenraum (Ausweichfläche) | Hauptstraße 2,0, Sammelstraße 1,75, Wohnstraße 0,5 | m | fest | `map/RoadClass#shoulderM` |
| Gasse: Abstand / Randabstand / Querbewegung | 0,3 / 0,2 / Ausweichen 1,0, Einsatzfahrzeug 1,5 | m bzw. m/s | fest | `EmergencyGeometry`, `EmergencyService` |
| Vorrang am Knoten (Einsatzfahrzeug erkannt) | 120 | m | fest | `EmergencyService.junctionBlock` |
| Verhalten bei Sperrung | Umleiten | – | Umleiten / Warten | `SimulationConfig.closureStrategy`; Prüfung spätestens alle 15 s |
| Baustelle / Sperrung / Ampelausfall / Nachfrage (Beispiel) | 900 s, Nachbarspur 20 km/h / 300 s / 120 s / Fenster 600 s | – | je Ereignis | `events/PlannedEvent` |
| Hörreichweite Einsatzhorn | 300 | m | 50–1000 | `SimulationConfig.hearingRangeM` (entlang des Fahrwegs; genau 300 m zählt) |
| Parkplatzsuchradius | 300 | m Luftlinie | fest | ab S06 |

Die Fahrzeugtypdaten (Abschnitt 5.2.1) stehen vollständig in `de.verkehrssimulation.vehicle.VehicleType`.

## 7 Anforderungsliste und Nachweise

Die vollständige Zuordnung von Interviewpunkten 01–100 und Katalog A–H zu Segmenten und Nachweisen
wird in `docs/FORTSCHRITT.md` geführt (eine einzige Fortschrittsübersicht nach Abschnitt 2.3).
