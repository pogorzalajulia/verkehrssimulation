# Übergabe an das Team (Stand S17, Programmstand 1.0.0)

Dieses Dokument ist der Einstieg für beide Teammitglieder: Es erklärt, wie man das Programm baut, startet und prüft,
wo was im Code steht, welche Dateien die Ergebnisse tragen und wie man eine Aussage des Essays bis zum Versuch und zur
Messregel zurückverfolgt. Weiterführende Dokumente sind jeweils verlinkt.

| Frage | Dokument |
|---|---|
| Was ist umgesetzt, was ist offen, welche Fehler gab es? | `docs/FORTSCHRITT.md` |
| Welche Anforderung ist wo umgesetzt und womit belegt? | `docs/VOLLSTAENDIGKEIT.md` |
| Wie ist das Programm aufgebaut, wie fließen die Daten? | `docs/ARCHITEKTUR.md` |
| Welche Annahmen und Standardwerte gelten? | `docs/PROJEKTUEBERSICHT.md` Abschnitt 6 |
| Wie sind die Versuche aufgebaut, was kam heraus? | `docs/VERSUCHSPLAN.md` |
| Was steht im Essay, welche Zahl stammt woher? | `docs/ESSAYGRUNDLAGE.md` |
| Die zwei erklärten Codebeispiele | `docs/CODEBEISPIELE.md` |
| Aufbau der JSON-Dateien | `docs/DATEIFORMAT.md` |
| Vorführfolge mit Bildern | `docs/SCHLUSSPRUEFUNG.md` |
| Umfang (produktive Zeilen) | `docs/UMFANGSMESSUNG.md` |
| Beiträge von KI und Team | `docs/KI_NUTZUNG.md` |

## 1 Voraussetzungen

* **JDK 27** (Auftrag: Entwicklung, Build, Tests und Abnahme mit JDK 27). JDK 27 ist seit 15.09.2026 allgemein
  verfügbar (Oracle, Release Notes JDK 27). Prüfen:

  ```sh
  java -version     # erwartet: version "27…"
  javac -version    # erwartet: javac 27…
  ```

  IDE und Kommandozeile müssen dasselbe JDK verwenden (IntelliJ: *Project Structure → Project SDK*; Eclipse:
  Ausführungsumgebung *JavaSE-27*). Das Ergebnis bitte in `docs/FORTSCHRITT.md` in der Umgebungstabelle oben (Zeile „Offen“) eintragen.
* Keine weiteren Bibliotheken, kein Maven/Gradle. Belegt ist der Build bisher nur im Linux-Container der Entwicklung
  (OpenJDK 27.0.1.1, `docs/nachweise/S17_build_jdk27.txt`). Der Nachweis auf den eigenen Rechnern steht noch aus.
* Zum Starten der Oberfläche eine grafische Anzeige; Tests und Vergleichsläufe laufen ohne Fenster.

## 2 Bauen, Testen, Starten

| Schritt | Linux / macOS | Windows (PowerShell) |
|---|---|---|
| sauber bauen und alle Tests | `scripts/build.sh` | `.\scripts\build.ps1` |
| bauen ohne Tests | `SKIP_TESTS=1 scripts/build.sh` | `$env:SKIP_TESTS = "1"; .\scripts\build.ps1` |
| Anwendung starten | `scripts/run.sh` | `.\scripts\run.ps1` |
| nur eine Testgruppe | `java -ea -Djava.awt.headless=true -cp build/main:build/test de.verkehrssimulation.tests.AllTests vergleich` | Klassenpfad `"build/main;build/test"` |

Erwartete letzte Zeile der Tests: **„296 bestanden, 0 gescheitert“** (Testlauf rund 65 s im Container, davon etwa 16 s
für die Nachrechnung in der Gruppe `dokumentation`). Ein gescheiterter Fall wird mit Ursache gemeldet, der Starter endet dann
mit Status 1. Ohne JDK 27 lässt sich vorläufig mit `JAVA_RELEASE=21` bauen; das ersetzt den JDK-27-Nachweis nicht.

Die Tests sind in 36 Gruppen gegliedert, der Filter ist ein Teil des Namens. Die für den Essay wichtigsten:

| Gruppe | Was sie zeigt |
|---|---|
| `codebeispiele` | die beiden Szenen aus `docs/CODEBEISPIELE.md` laufen genau so ab |
| `vergleich` | Messvertrag, gleiche Ausgangslage, Reproduzierbarkeit, Differenz aus Einzelwerten |
| `adaptiv` | Zustandsfolge, Mindest- und Höchstgrün, Rang, Fairness der adaptiven Steuerung |
| `vorfahrt` | Gelb und Alles-Rot, feste Ampel A3, Vorfahrtsregeln |
| `dokumentation` | Doku = Code = Ergebnisdateien (Zahlen, Auszüge, Pfade, Teststand) |

## 3 Wichtigste Bedienwege

* **Start und Beobachten:** Anwendung starten, sie öffnet pausiert. „Start“ oder Leertaste startet, Punkt rückt in der
  Pause genau eine Modellsekunde vor. Ein Klick auf ein Fahrzeug zeigt Tempo, Route und den Grund für Bremsen oder
  Warten. Ein Klick auf eine Ampelkreuzung zeigt Betriebsart, Q/A/W, Rang und die Begründung der letzten Phasenwahl.
* **Vergleich fest/adaptiv in der Oberfläche:** Menü „Auswertung → Vergleichslauf vorbereiten …“, Versuch und
  Startwert wählen, dann „Auswertung → Bis Messende rechnen“. Danach dieselbe Vorbereitung mit der anderen Steuerung und
  „Ergebnisse vergleichen (fest/adaptiv) …“. Oder in einem Schritt: „Automatischer Vergleich …“.
* **Gespeicherte Ergebnisse ansehen:** Menü „Datei → Ergebnis öffnen …“ öffnet auch die Vergleichsdateien aus
  `docs/ergebnisse/` in der Vergleichsansicht (Kennzahlen mit Einheit, Fallzahl und Differenz).
* **Vorführung:** Die Folge Einstieg → Stadtverkehr → Störung und Rettung → Editor und Speicherung → Vergleich steht
  mit Bildern in `docs/SCHLUSSPRUEFUNG.md` Abschnitt 2. Ein Programm erzeugt die Bilder neu (braucht eine Anzeige):
  `java -cp build/main:build/test de.verkehrssimulation.ui.view.Vorfuehrung ausgabeordner`, nur die Codebeispiel-Szenen
  mit `… Vorfuehrung ausgabeordner codebeispiele`.

## 4 Versuche wiederholen

```sh
java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42-46 --save-result vergleich.json
```

Versuche: `schwach`, `hauptachse`, `baustelle`, `wetter-einsatz`, `zufallsunfaelle`; ein Versuch mit fünf Startwerten
dauert rund 70 s. Die neue Datei stimmt bis auf den Speicherzeitpunkt mit der gleichnamigen Datei in `docs/ergebnisse/`
überein. Beim Überschreiben bleibt die vorherige Fassung als `*.sicherung.json` liegen. Für einen einzelnen Startwert:
`--seeds 42`. Bedingungen und Begründung der fünf Versuche: `docs/VERSUCHSPLAN.md` Abschnitte 2–4.

## 5 Projektbaum und Zuständigkeiten

```
src/main/java/de/verkehrssimulation/
  app/          Start, Kommandozeilenmodi                                        Person B (UI) / beide
  common/       Einheiten, Prüfungen, Zufallsströme                              beide
  map/          Netz: Knoten, Straßen, Spuren, Fahrbeziehungen, Beispielkarten   Person B
  vehicle/      Fahrzeugtypen, Bewegungs- und Folgemodell (IDM), Fahrprofile     Person A
  routing/      Ziele, Fahrten, Dijkstra, Fahrzeitschätzung, Umleitung           Person A
  traffic/      Vorfahrt, Signale (fest, adaptiv, Anlage), Sensoren, Stau        beide (Schnittstelle Signale)
  simulation/   Kern (Tick, Freigaben, Fahrsteuerung), Szenarien, Flotte, Messung Person A
  events/ environment/ transit/ walking/   Ereignisse, Wetter, Linien, Fußverkehr  Person A
  editor/       Karteneditor                                                     Person B
  statistics/   Kennzahlen, Messprotokoll, Ergebnis, Paarvergleich               beide
  storage/      JSON, Karten-, Zustands-, Ergebnisdateien                        beide
  experiment/   Versuche, vorbereitete Vergleichsstarts                          Person A
  ui/           Hauptfenster, Kartenansicht, Panels, Dialoge                     Person B
src/test/java/  Tests in gleicher Paketstruktur, Teststarter tests/AllTests       beide
docs/           Dokumentation, ergebnisse/, nachweise/, bilder/                    beide
scripts/        build/run für POSIX-Shell und PowerShell                         beide
```

Die rechte Spalte ist der Vorschlag aus Auftrag 7.1 (Person A: Zeit, Fahrzeuge, Fahrten, Routen, Versuche; Person B:
Straßen, Kreuzungen, Karte, Darstellung, Editor und Oberfläche; beide: Schnittstellen, Signale, Tests, Auswertung,
Essay). Die tatsächliche Aufteilung legt das Team fest und hält sie in `docs/KI_NUTZUNG.md` fest.

## 6 Datenflüsse in einem Satz je Schritt

1. **Laden:** Ein Szenario (`simulation/Scenario`) liefert Netz, Flotte, Fahrtenplan und Konfiguration. Daraus entsteht
   eine `Simulation`.
2. **Tick:** `Simulation.step` rechnet eine Modellsekunde in 10 Subschritten: Befehle aus der Oberfläche anwenden,
   Signale schalten, Freigaben an Kreuzungen vergeben, Fahrzeuge bewegen, Ereignisse, Messung (`docs/ARCHITEKTUR.md`
   Abschnitt 4).
3. **Darstellung:** Nach jedem Tick entsteht ein unveränderlicher `SimulationSnapshot`. Die Oberfläche zeichnet nur
   Snapshots und schickt Eingriffe als Befehle, die an der nächsten Tickgrenze wirken (MVC, Abschnitt 2).
4. **Messung:** Durchfahrten, Fahrten und Zeitreihen sammelt `statistics/MeasurementLog`. `RunMeasurement` fasst das
   Fenster zu einem `RunResult` mit Kennzahl, Einheit, Fallzahl und Definition zusammen.
5. **Vergleich und Speicherung:** `ComparisonRunner` rechnet beide Läufe aus derselben vorbereiteten Aufstellung,
   `statistics/Comparison` bildet die Differenzen, `storage/ResultCodec` schreibt JSON (`docs/DATEIFORMAT.md`).

## 7 Wichtige Codestellen

| Thema | Datei | Einstieg |
|---|---|---|
| Ablauf eines Ticks | `src/main/java/de/verkehrssimulation/simulation/Simulation.java` | `step`, `runSubStep` |
| Freigabe an der Haltelinie, Gelbrücknahme | `src/main/java/de/verkehrssimulation/simulation/Simulation.java` | Codebeispiel 1 |
| Vorfahrt und Rot | `src/main/java/de/verkehrssimulation/traffic/PriorityTrafficRules.java` | `evaluate` |
| Folgemodell und Halten | `src/main/java/de/verkehrssimulation/simulation/DrivingController.java` | IDM, Haltelinie als Hindernis |
| Anhalteweg | `src/main/java/de/verkehrssimulation/vehicle/MotionModel.java` | `stoppingDistance` |
| feste Ampel | `src/main/java/de/verkehrssimulation/traffic/FixedSignalController.java` | Umlauf 40/20 s |
| adaptive Ampel | `src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java` | Codebeispiel 2: `decideDuringGreen`, `chooseNext`, `rank` |
| Routensuche | `src/main/java/de/verkehrssimulation/routing/DijkstraRoutePlanner.java` | Dijkstra über Fahrbeziehungen |
| Umleitung bei Stau | `src/main/java/de/verkehrssimulation/routing/RerouteDecision.java` | Schwelle 30–60 s |
| Stauerkennung | `src/main/java/de/verkehrssimulation/traffic/CongestionDetector.java` | 3 Fahrzeuge, 30 s, unter 5 km/h |
| Messung je Richtung | `src/main/java/de/verkehrssimulation/simulation/RunMeasurement.java` | `direction`, `addDirection` |
| Versuche | `src/main/java/de/verkehrssimulation/experiment/ComparisonScenarios.java` | vorbereitete Aufstellung je Startwert |
| JSON ohne Bibliothek | `src/main/java/de/verkehrssimulation/storage/json/JsonParser.java` | Parser, dazu `JsonWriter.java` |
| Hauptfenster | `src/main/java/de/verkehrssimulation/ui/view/MainWindow.java` | Leiste, Menüs, Takt 33 ms |

Austauschbare Verhaltensweisen (Interfaces `TrafficRules`, `SignalController`, `RoutePlanner` u. a.) stehen in
`docs/ARCHITEKTUR.md` Abschnitt 5.

## 8 Ergebnisdateien, Nachweise, Bilder

* `docs/ergebnisse/vergleich-schwach-42-46.json`, `docs/ergebnisse/vergleich-hauptachse-42-46.json`,
  `docs/ergebnisse/vergleich-baustelle-42-46.json`, `docs/ergebnisse/vergleich-wetter-einsatz-42-46.json`,
  `docs/ergebnisse/vergleich-zufallsunfaelle-42-46.json`: je fünf Paare (Startwerte 42–46) mit beiden Einzelläufen,
  Differenzen und Zusammenfassung. Programmstand in jeder Datei: „Verkehrssimulation 1.0.0“.
* `docs/nachweise/S17_build_jdk27.txt`: frischer Build und Testlauf des Endstands aus dem Lieferpaket unter JDK 27 im
  Container (S16: `docs/nachweise/S16_build_jdk27.txt`).
  `docs/nachweise/S16_vorfuehrung.txt`: Protokoll der Vorführfolge.
  `docs/nachweise/S17_codebeispiele.txt`: Protokoll der Codebeispiel-Szenen.
* `docs/bilder/`: Bildschirmfotos je Segment. Für den Essay: `docs/bilder/s17_1_gelb_haelt.png`,
  `docs/bilder/s17_1_gelb_durchfahrt.png`, `docs/bilder/s17_2_wechsel.png` (Codebeispiele) sowie die Vergleichsansicht
  aus S15/S16.

## 9 Eine Essay-Aussage zurückverfolgen (Beispiel)

Satz im Essay: *„Bei mittlerer Nachfrage wartet die Nebenrichtung an A3 adaptiv im Mittel 12,76 s kürzer je
Durchfahrt.“*

1. **Aussage → Beleg:** `docs/ESSAYGRUNDLAGE.md` Abschnitt 5.1, Zeile **E2**. Dort stehen Datei, Kennzahl `sideWait`,
   Differenz −12,76 s (−14,90 … −9,74) und die Fallzahlen je Lauf (fest 42–48, adaptiv 28–40 Durchfahrten).
2. **Beleg → Datei:** `docs/ergebnisse/vergleich-hauptachse-42-46.json`.
   * Zusammenfassung: `comparison.summary[]` mit `"metricId": "sideWait"` → `meanDifference`, `minDifference`,
     `maxDifference`.
   * Je Startwert: `comparison.pairs[k].differences[]` mit `fixed`, `adaptive`, `difference`, `samplesFixed`,
     `samplesAdaptive`.
   * Einzellauf: `comparison.pairs[k].fixed.metrics[]` bzw. `.adaptive.metrics[]` mit `"id": "sideWait"` → `value`,
     `sampleSize`, `definition`.
3. **Datei → Messregel:** Feld `definition`: „verkehrsbedingte Wartezeit auf der Zufahrt je Durchfahrt (seit Einfahrt in
   die Zufahrtsstraße)“. Dazu `docs/VERSUCHSPLAN.md` Abschnitt 3 (Messvertrag: Wartezeit unter 0,5 m/s mit Verkehrsgrund,
   Durchfahrt zählt beim Räumen, Fenster `[von, bis)`) und das Feld `window` jedes Laufs (06:10–07:10).
4. **Messregel → Versuch:** `docs/VERSUCHSPLAN.md` Abschnitte 2 und 4, Versuch `hauptachse`: Referenzstadt, 30 Fahrzeuge,
   Nachfrage 3 : 1 alle 10–30 s, gleiche Ausgangslage (Fingerabdruck `startFingerprint` je Paar). Im Code:
   `src/main/java/de/verkehrssimulation/experiment/ComparisonScenarios.java`.
5. **Versuch → Code der Messung:** Die Simulation meldet jede Durchfahrt mit Wartezeit an
   `src/main/java/de/verkehrssimulation/statistics/MeasurementLog.java` (`addPassage`).
   `src/main/java/de/verkehrssimulation/simulation/RunMeasurement.java` mittelt je Richtung (`direction`) und legt
   die Kennzahlen an (`addDirection`).
6. **Code → Tests:** `vergleich` › „S15-Abnahme: Paarvergleich Hauptachse“ (Differenz aus den Einzelwerten
   nachgerechnet), `vergleich` › „Reproduzierbarkeit“, `dokumentation` › „Essaygrundlage“ (jede E-Zeile gegen die Datei)
   und `dokumentation` › „Versuchsplan und Ergebnisdateien“ (Startwert 42 heute gerechnet = Datei).
7. **Selbst nachrechnen:** Befehl aus Abschnitt 4. Danach in der neuen Datei dieselben Felder ansehen oder sie über
   „Datei → Ergebnis öffnen …“ in der Vergleichsansicht öffnen.

## 10 Modellgrenzen und offene Punkte

Die Annahmen stehen mit Wert und Ort in `docs/PROJEKTUEBERSICHT.md` Abschnitt 6. Die Grenzen der Versuche stehen in
`docs/VERSUCHSPLAN.md` Abschnitt 7, die der Codebeispiele in `docs/CODEBEISPIELE.md` Abschnitte 1.3 und 2.3.
Für den Essay am wichtigsten:

* Die Werte sind bezifferte Annahmen, nicht an Zählungen kalibriert. Das Folgemodell ist das veröffentlichte IDM.
* Die Nachfrage im Vergleich liegt unter der Kapazität. Über Überlast sagen die Versuche nichts.
* Die Routenwahl schätzt die Zeit bis Grün aus den letzten fünf Rotzeiten einschließlich Ruhe. Das erzeugt im
  adaptiven Betrieb Umwege (`docs/VERSUCHSPLAN.md` 7.1).
* Untersucht ist eine Vergleichskreuzung (A3) mit fünf Startwerten. Andere Ampeln laufen im selben Modus mit, aber ohne
  Abstimmung untereinander (keine grüne Welle).
* Rettungsgasse auch innerorts (Auftrag), abweichend von § 11 Abs. 2 StVO.

**Offen für das Team:**

| Punkt | Wo |
|---|---|
| JDK-27-Build, Tests und Start auf den eigenen Rechnern; Eintrag in FORTSCHRITT | Abschnitt 1 |
| Entscheidung zur Rotzeit-Schätzung (beibehalten wie vorgegeben oder dokumentiert ändern) | `docs/VERSUCHSPLAN.md` 7.1 |
| Essay schreiben (Gliederung, Belege, Quellen) | `docs/ESSAYGRUNDLAGE.md` |
| eigene Prüfungen, Änderungen, Entscheidungen und Anteile eintragen | `docs/KI_NUTZUNG.md` |
| Arbeitsteilung festlegen | Abschnitt 5 |

## 11 Beiträge von KI und Team und wie sie geprüft wurden

* **KI (Claude Code):** Planung je Segment, Produktivcode, Tests, Dokumentation, Bildschirmfotos, Versuchsläufe und deren
  Auswertung, Quellenrecherche (S17). Jede Zeile in `docs/KI_NUTZUNG.md` nennt Segment, Werkzeug und Ergebnis.
* **Team:** Auftrag mit Interviewregister (Vorgaben 01–100, Katalog A–H) und Anstoß jedes Segments. Eigene Prüfungen,
  Änderungen und Entscheidungen trägt das Team in die dafür vorgesehenen Spalten von `docs/KI_NUTZUNG.md` ein. Im Essay
  muss erkennbar sein, was das Team selbst verstanden, geprüft und formuliert hat.
* **Wie Ergebnisse geprüft wurden:**
  - Nach jedem Segment sauberer Build und alle Tests. Gefundene Fehler und ihre Behebung stehen in
    `docs/FORTSCHRITT.md`.
  - Der Test `dokumentation` vergleicht Doku, Code und Ergebnisdateien mechanisch: bezifferte Vorgaben, Nachweise je
    Anforderung, Zahlen in Versuchsplan und Essaygrundlage, Codeauszüge, Pfade, Teststand.
  - Startwert 42 des Hauptversuchs wird bei jedem Testlauf neu gerechnet und mit der Datei verglichen.
  - Oberflächenszenen wurden als Bild erzeugt und angesehen (`docs/bilder/`).
  - Quellen nur nach Einsicht in die genannte Stelle (`docs/ESSAYGRUNDLAGE.md` Abschnitt 9).
