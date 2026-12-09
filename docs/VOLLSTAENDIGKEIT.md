# Vollständigkeitsabgleich (Stand S17)

Dieses Dokument enthält den Abgleich nach Abschnitt 12.2 des Auftrags in zwei Durchgängen:

1. **Prioritäten und Lieferumfang** gegen alle 100 Interviewpunkte, Frage 101 und den Funktionskatalog A–H
   (Abschnitte 1–3).
2. **Technische Konsistenz** von Implementierung, Dokumentation, Versuchsbedingungen und Nachweisen (Abschnitt 4).

Lücken stehen mit Grund und nächstem Schritt in Abschnitt 5. Den Ablauf der Schlussprüfung nach Abschnitt 12.3 mit
Vorführfolge 1–5 enthält `docs/SCHLUSSPRUEFUNG.md`.

**Wie die Nachweise gelesen werden.** Ein Nachweis `gruppe` › „Stichwort“ verweist auf einen automatischen Test der
Gruppe `gruppe`, dessen Name das Stichwort enthält. Ausführen lässt er sich mit
`java -ea -Djava.awt.headless=true -cp build/main:build/test de.verkehrssimulation.tests.AllTests gruppe`. Ein Pfad
verweist auf eine Datei im Projekt, etwa ein Bild der grafischen Prüfung. Der Test `dokumentation` › „Vollständigkeitsabgleich“
prüft bei jedem Build, dass jede Zeile genau einmal vorkommt, einen erlaubten Stand hat und dass jeder Verweis auf einen
vorhandenen Test oder eine vorhandene Datei zeigt.

Stände: **erfüllt** (umgesetzt und nachgewiesen), **teilweise** (umgesetzt mit benannter Einschränkung),
**bewusst nicht** (laut Auftrag keine Pflicht oder als Abweichung begründet), **laufend** (Arbeitsweise; seit S17 keine
Zeile mehr in diesem Stand).

## 0 Umgebung und Gesamtergebnis

| | |
|---|---|
| Ort | Cloud-Container von Claude Code, Linux x86_64, 2 Kerne |
| JDK | **OpenJDK 27.0.1.1** (Build `27.0.1.1+4-1-26.10.1-Ubuntu`), `javac 27.0.1.1`; Ubuntu-Pakete `openjdk-27-jdk-headless`/`-jre-headless`, ohne Installation entpackt (Download von java.net, adoptium.net und GitHub ist am Ausführungsort gesperrt) |
| Build | `scripts/build.sh` ohne Überschreibung → `javac --release 27 -Xlint:all`: 0 Fehler, 0 Warnungen |
| Tests | **296 bestanden, 0 gescheitert** (Stand S17), ebenso mit `-Duser.language=en -Duser.country=US` und `fr FR` |
| Sauberer Build | aus dem Lieferpaket in einem Pfad mit Umlaut und Leerzeichen, ohne `LANG`, unter JDK 27 (`docs/SCHLUSSPRUEFUNG.md`, Abschnitt 1) |
| Grafische Prüfung | unter Xvfb (virtuelle Anzeige) mit `java.awt.Robot`, JDK 27 (`docs/SCHLUSSPRUEFUNG.md`) |
| Umfang | `cloc --include-lang=Java src/main/java`: **25.371** Codezeilen in 191 Dateien (Ziel ≥ 16.001); Tests 7.628 Zeilen in 46 Dateien (einschließlich Vorführprogramm), nicht mitgezählt |
| Nicht geprüft | Build und Start auf den Rechnern des Teams (Windows/macOS). Nächster Schritt: `scripts/build.sh` bzw. die Befehle aus `README.md` dort ausführen und das Ergebnis in `docs/FORTSCHRITT.md` eintragen (Anleitung: `docs/UEBERGABE.md` Abschnitt 1) |

## 1 Interviewregister 01–100 und Frage 101

| Nr. | Vorgabe (kurz) | Komponente | Nachweis | Stand |
|---|---|---|---|---|
| 01 | nur Java-Standardbibliothek, auch für JSON | gesamter Code; `storage/json/*` | `dokumentation` › „Nur Standardbibliothek“; `json` › „Rundlauf“ | erfüllt |
| 02 | Swing und Java2D | `ui/view/*` (`MainWindow`, `SimulationView`, `MapRenderer`) | `ui` › „Zeichnen beider Ansichten“; `docs/bilder/s13_ringstadt.png` | erfüllt |
| 03 | mehr als 16.000 physische Produktivzeilen ohne Kommentare, Leerzeilen, Tests | `src/main/java` | `docs/UMFANGSMESSUNG.md` (cloc: 25.368) | erfüllt |
| 04 | Meilensteine in vereinbarter Reihenfolge, Rücksprache bei wesentlichen Entscheidungen | Segmentplan | `docs/FORTSCHRITT.md` (S01–S17 in Reihenfolge; offene Teamentscheidung zur Rotzeit-Schätzung dort und in `docs/UEBERGABE.md`) | erfüllt (Rotzeit-Entscheidung beim Team) |
| 05 | erste Version: verbundene Straßen, Kreuzung, mehrere Fahrzeuge mit Zielen | `SampleMaps#starterCrossing`, `ScenarioLibrary` | `simulation` › „M3: zwei Fahrzeuge“; `docs/bilder/m3_fenster.png` | erfüllt |
| 06 | automatische und fest vorgebbare Routen | `DijkstraRoutePlanner`, `FixedRouteValidator` | `routing` › „Feste Teststrecke“; `routing` › „berechneter Weg“ | erfüllt |
| 07 | geschätzt schnellste Route aus Länge und Geschwindigkeit | `DijkstraRoutePlanner`, `LiveTravelTimeEstimator` | `routing` › „Fahrzeitbeispiel 5.5“; `routing` › „Schnellerer längerer Weg“ | erfüllt |
| 08 | automatische Fahrten und manuell vergebene Ziele | `TripGenerator`, `SandboxCommands.AssignDestination` | `fahrten` › „Manuelle Zielzuweisung“ | erfüllt |
| 09 | Tagesablauf mit variablen Abfahrten und zusätzlichen Fahrten | `DayProfile`, `TripSchedule` | `fahrten` › „Referenztag“; `fahrten` › „weitere Ziele“ | erfüllt |
| 10 | bei Sperrung warten oder umleiten; ohne Ersatzweg warten | `ClosureStrategy`, `RerouteDecision#forClosure` | `ereignisbetrieb` › „Umleiten“; `ereignisbetrieb` › „Warten“ | erfüllt |
| 11 | virtuelle Sensoren (Schleife, Radar, Kamera), adaptive Grünphase | `traffic/sensor/*`, `AdaptiveSignalController` | `sensoren` › „Standardausstattung“; `adaptiv` › „Mindestgrün 15 s“ | erfüllt |
| 12 | Busse/Straßenbahnen; keine ÖPNV-Ampelpriorität als Pflicht | `transit/*`, `TransitService` | `linienbetrieb` › „S12-Abnahme“ | erfüllt (ohne ÖPNV-Priorität, wie entschieden) |
| 13 | adaptive Prüfung einmal je simulierter Sekunde | `Simulation` (Messung je Sekunde), `SignalPlant` | `adaptiv` › „Zustandsfolge“; `ampelbetrieb` › „Lehrlauf adaptiv“ | erfüllt |
| 14 | adaptives Grün 15 s bis 50 s | `AdaptiveSignalController`, `SignalTiming` | `adaptiv` › „Mindestgrün 15 s“; `adaptiv` › „Höchstgrün 50 s“; `dokumentation` › „Bezifferte Vorgaben“ | erfüllt |
| 15 | 3 s Gelb, danach 2 s Alles-Rot | `SignalTiming`, `FixedSignalController` | `vorfahrt` › „Gelb und Alles-Rot“; `vorfahrt` › „Feste Ampel A3“ | erfüllt |
| 16 | unterschiedliche feste Grünzeiten für Haupt- und Nebenrichtung | `SignalPlans`, `FixedSignalController` | `vorfahrt` › „Feste Ampel A3“ | erfüllt |
| 17 | fest: Hauptstraße 40 s, Nebenstraße 20 s | `SignalTiming.DEFAULT` | `vorfahrt` › „Feste Ampel A3“; `dokumentation` › „Bezifferte Vorgaben“ | erfüllt |
| 18 | Ampelmodus stadtweit, Überschreibung je Kreuzung | `SimulationConfig` (`signalMode`, `signalOverrides`), `SandboxCommands.SetSignalMode` | `ampelbetrieb` › „Stadtweiter Moduswechsel“; `sandbox` › „Ampelmodus stadtweit“ | erfüllt |
| 19 | Folgefahrzeuge passen Tempo an Abstand und Vordermann an | `IntelligentDriverModel`, `DrivingController` | `vehicle` › „IDM“; `verkehrsfluss` › „Schlange aus drei Pkw“ | erfüllt |
| 20 | einstellbarer Standabstand ab 2 m, Zeitabstand ab 2 s | `SimulationConfig`, `RunSettingsDialog` (S16) | `ui` › „Stand- und Zeitabstand“; `common` › „Konfiguration prüft“ | erfüllt (seit S16 im Fenster) |
| 21 | normales Bremsen und Notbremsen, wetterabhängig | `DrivingController`, `Weather#brakeFactor` | `ereignisbetrieb` › „Schnee und Glätte“; `verkehrsfluss` › „Betriebsbremsung genügt“ | erfüllt |
| 22 | Zufallsunfälle und Unfälle aus erkannten Kollisionen | `RandomAccidentModel`, `IncidentEngine` | `ereignisbetrieb` › „S10-Abnahme: Kollision“ | erfüllt |
| 23 | variable Unfallwirkungen, Einsatzfahrzeuge fahren hin | `EventManager`, `TaskPlan`, `EmergencyService` | `ereignisse` › „Aufgaben je Ereignis“; `einsatzbetrieb` › „S11-Abnahme: schwerer Unfall“ | erfüllt |
| 24 | Polizei, Feuerwehr, Rettungswagen, Abschleppfahrzeuge | `VehicleType`, `ServiceRole` | `vehicle` › „Katalog“; `einsatzbetrieb` › „S11-Abnahme: schwerer Unfall“ | erfüllt |
| 25 | Einsatzfahrzeuge nach Art und Schwere automatisch wählen | `DispatchPolicy`, `TaskPlan` | `einsatzbetrieb` › „Disposition“; `ereignisse` › „Aufgaben je Ereignis“ | erfüllt |
| 26 | Ampelpriorität, Ausweichen, Rettungsgassen | `SignalPlant` (Prioritätsanforderung), `EmergencyPassing` | `einsatzprioritaet` › „drei Phasen“; `einsatzbetrieb` › „Geometrie“ | erfüllt |
| 27 | Rettungsgasse, sobald ein nahendes Einsatzfahrzeug erkannt wird | `EmergencyPassing`, `EmergencyGeometry` | `einsatzbetrieb` › „Rettungsgasse“; `docs/bilder/s11_rettungsgasse.png` | erfüllt |
| 28 | Erkennungswert 300 m entlang des Fahrwegs, einstellbar | `SimulationConfig#hearingRangeM`, `RunSettingsDialog` | `einsatzbetrieb` › „bis genau 300 m“ | erfüllt |
| 29 | einspurig: am Rand Platz machen, sonst bis zur Ausweichstelle | `EmergencyPassing` | `einsatzbetrieb` › „Einspurige Wohnstraße“ | erfüllt |
| 30 | Räumung über die Aufgaben der Einsatzarten, Freigabe danach | `TaskPlan`, `IncidentEngine` | `ereignisse` › „Aufgabenplan schwerer Unfall“; `einsatzbetrieb` › „Freigabe nach der letzten Aufgabe“ | erfüllt |
| 31 | fehlende Hilfe: offen lassen, erneut prüfen, Grund zeigen, Sandbox-Eingriff | `EmergencyService`, `SandboxPanel` | `einsatzbetrieb` › „fehlender Rettungswagen“ | erfüllt |
| 32 | begrenzter Einsatzbestand, Anzahl und Standorte einstellbar | `FleetConfig`, `RunSettingsDialog`, Karte (Wachen) | `fahrten` › „Einsatzkontingent“ | erfüllt |
| 33 | wartende Einsätze erst nach Schwere, dann nach Eingang | `DispatchPolicy` | `einsatzbetrieb` › „nach Schwere und Eingang“ | erfüllt |
| 34 | Zufallsunfälle abhängig von Dichte und Wetter | `RandomAccidentModel` | `ereignisse` › „D = 0,5 und Regen“ | erfüllt |
| 35 | klar, Regen, Schnee, Glätte, Nebel | `Weather` | `wetter` › „Wettertabelle“ | erfüllt |
| 36 | manuelle Wetterwahl und automatische Wechsel | `WeatherController`, `SandboxCommands.SetWeather`, `RunSettingsDialog` (S16) | `wetter` › „Manueller Eingriff“; `sandbox` › „Wetter wählen“; `ui` › „Wetter manuell oder mit automatischem Zufallswechsel“ | erfüllt |
| 37 | Nebel wirkt auf Darstellung, Sicht, Tempo und je nach Art auf Sensoren | `EnvironmentOverlay`, `SensorNetwork`, `Weather` | `sensoren` › „Reichweiten“; `ereignisbetrieb` › „Nebel aus dem Wetter“; `ui` › „Wetter und Tageslicht“ | erfüllt |
| 38 | Sicht und Ton getrennt, einer genügt; Hörabstand 300 m einstellbar | `EmergencyPassing` (Wahrnehmung) | `einsatzbetrieb` › „Wahrnehmung“; `einsatzbetrieb` › „Martinshorn aus“ | erfüllt |
| 39 | Regen, Schnee, Glätte mit je eigenem Bremseinfluss | `Weather` | `wetter` › „Wettertabelle“; `ereignisbetrieb` › „Schnee und Glätte“ | erfüllt |
| 40 | Wartezeit, Fahrzeit, Durchfahrten, Stauanzahl/-länge, Unfälle, Einsatzankunft messen | `RunMeasurement`, `MeasurementLog` | `ergebnisdatei` › „Messfenster“; `vergleich` › „Kreuzungsdurchfahrt“; `vergleich` › „Wetter und Einsatz“ | erfüllt |
| 41 | fester Startwert, reproduzierbare Ausgangslage | `RandomStream`, `Scenario#startFingerprint` | `simulation` › „Reproduzierbarkeit“; `vergleich` › „Reproduzierbarkeit“ | erfüllt |
| 42 | Kennzahlen als Zahlen und Diagramme, kein CSV als Pflicht | `StatisticsPanel`, `ResultDialog`, `ChartPanel` | `ui` › „Ergebnisansicht“; `vergleich` › „Diagramm“; `docs/bilder/s15_diagramm.png` | erfüllt |
| 43 | manuelle Einzelläufe und automatischer Vergleich mit demselben vorbereiteten Szenario | `ComparisonRunner`, `FileMenu` | `vergleich` › „manueller Lauf über die Steuerung“; `vergleich` › „Vorbereiteter Start“ | erfüllt |
| 44 | vorgefertigte Karten und Editor für eigene Karten | `SampleMaps`, `ReferenceCityMap`, `editor/*` | `karteneditor` › „S13-Abnahme: in Pause“; `kartendatei` › „Alle eingebauten“ | erfüllt |
| 45 | freie Platzierung und zuschaltbares Raster | `MapDraft#snap`, `EditorPanel` | `ui` › „Editor in der Karte“; `docs/bilder/s13_kurve.png` | erfüllt |
| 46 | gerade und gebogene Abschnitte | `CurveGeometry`, `Polyline` | `karteneditor` › „Länge entlang des Bogens“ | erfüllt |
| 47 | Einbahnstraßen, Gegenverkehr, Spuren je Richtung festlegbar | `MapDraft.Street`, `RoadNetwork` | `routing` › „Einbahnstraße“; `karteneditor` › „Spur entfernen“ | erfüllt |
| 48 | Änderungen an Straßen und Kreuzungen nur in Pause | `SimulationController#applyMapChange`, `Simulation#applyMapChange` | `karteneditor` › „nur in Pause“ | erfüllt |
| 49 | Straße mit Fahrzeugen nur bestätigt löschen; Fahrt nicht als Ankunft | `MapChange`, `EditorPanel` (Löschvorschau) | `karteneditor` › „Löschvorschau“; `docs/bilder/s13_loeschvorschau.png` | erfüllt |
| 50 | Karten, Stände und Ergebnisse speichern und laden | `storage/*`, `FileMenu` | `zustandsdatei` › „S14-Abnahme“; `kartendatei` › „Rundlauf“; `ergebnisdatei` › „Speichern, Laden“ | erfüllt |
| 51 | JSON als Dateiformat | `storage/json/*`, `docs/DATEIFORMAT.md` | `json` › „Schreiber“; `dokumentation` › „Dateiformat nennt jeden Bedienbefehl“ | erfüllt |
| 52 | Karte verschieben, zoomen, Fahrzeuge/Straßen/Ampeln auswählen | `Camera`, `SimulationView`, `DetailPanel` | `ui` › „Zoom um den Mauszeiger“; `ui` › „Klick auf ein Fahrzeug“ | erfüllt |
| 53 | schlichte Analyseansicht und detaillierte 2D-Ansicht desselben Zustands | `ViewMode`, `MapRenderer` | `ui` › „Detail- und Analyseansicht“; `docs/bilder/s13_analyse.png` | erfüllt |
| 54 | Start/Pause, Ablauftempo, Einzelschritt in Pause | `SimulationController`, `MainWindow` | `vergleich` › „Ablauftempo und Wiedergabe“; `simulation` › „Ein Schritt = genau 1 s“ | erfüllt |
| 55 | kleinere interne Rechenschritte, sichtbarer Schritt 1 s | `SimulationClock`, `Simulation#step` | `simulation` › „Ein Schritt = genau 1 s“ | erfüllt |
| 56 | Subschritte einstellbar, Standard 10 je Sekunde | `SimulationConfig`, `RunSettingsDialog` | `simulation` › „Teilung 5 und 20“; `dokumentation` › „Bezifferte Vorgaben“ | erfüllt |
| 57 | Startzeit einstellbar, Standard 06:00 | `SimulationConfig`, `RunSettingsDialog` | `fahrten` › „Spätere Startzeit“; `dokumentation` › „Bezifferte Vorgaben“ | erfüllt |
| 58 | am Ziel bleiben, Spur räumen, später mit demselben Fahrzeug weiter | `ParkingManager`, `Simulation` | `parken` › „Platzbilanz und IDs“; `fahrten` › „weitere Ziele“ | erfüllt |
| 59 | Parken ohne Limit und begrenzte Parkplätze als Profile | `ParkingProfile` | `parken` › „Unbegrenztes Parkprofil“; `parken` › „letzten Platz“ | erfüllt |
| 60 | voller Parkplatz: Alternative in der Nähe, sonst warten | `ParkingManager` | `parken` › „Ersatzparkplatz“; `parken` › „Ohne Ersatz wartet“ | erfüllt |
| 61 | Pkw, Lkw, Motorräder, Busse, Straßenbahnen, Fahrräder, Fußgänger, Einsatzfahrzeuge | `VehicleType`, `walking/Pedestrian` | `vehicle` › „zehn Typen“; `ui` › „Alle zehn Fahrzeugtypen“ | erfüllt |
| 62 | feste Linien und Haltestellen | `TransitLine`, `Stop` | `linienbetrieb` › „bedient alle Halte“ | erfüllt |
| 63 | Fahrpläne und Verspätungsmessung | `Timetable`, `TransitService` | `linienbetrieb` › „Frühe Ankunft“; `linienbetrieb` › „S12-Abnahme“ | erfüllt |
| 64 | Fahrgastzahlen statt Einzelwege, Haltedauer aus Ein-/Aussteigen | `PassengerExchange` | `linienbetrieb` › „Fahrgastwechsel“ | erfüllt |
| 65 | begrenzte Kapazität, übrige Fahrgäste warten | `PassengerExchange` | `linienbetrieb` › „Voller Bus“ | erfüllt |
| 66 | vereinfachte Fußgänger mit zufälliger Wahl erreichbarer Ziele | `walking/*`, `WalkingService` | `rad-und-fussverkehr` › „Grundmenge 12“ | erfüllt |
| 67 | Straßen nur an markierten Übergängen queren | `Crossing`, Kartenprüfung | `rad-und-fussverkehr` › „ohne Markierung wird abgewiesen“ | erfüllt |
| 68 | je Übergang Fußgängerampel oder Zebrastreifen mit Signalen und Vorrang | `CrossingSignal`, `WalkingService` | `rad-und-fussverkehr` › „Zebrastreifen“; `rad-und-fussverkehr` › „Fußgängerampel“ | erfüllt |
| 69 | Fußgänger manuell platzieren und automatisch erzeugen | `SandboxCommands.PlacePedestrian`, `WalkingService` | `sandbox` › „Fußgänger setzen“; `rad-und-fussverkehr` › „Belegter Startplatz“ | erfüllt |
| 70 | Fußgängergrundmenge einstellbar, Tageszeit/Szenario verändern sie | `WalkingSetup`, `RunSettingsDialog` | `rad-und-fussverkehr` › „Grundmenge 12“ | erfüllt |
| 71 | Fahrräder auf Fahrbahn und Radwegen je Abschnitt | `DijkstraRoutePlanner` (Radverkehr), `RoadClass` | `rad-und-fussverkehr` › „Radweglücke“ | erfüllt |
| 72 | Radwege bevorzugen, sonst geeignete Fahrbahn | `DijkstraRoutePlanner` (zweistufig) | `rad-und-fussverkehr` › „Durchgehender Radweg hat Vorrang“ | erfüllt |
| 73 | feste typabhängige Werte (Länge, Höchsttempo, Bremsen) | `VehicleType` | `vehicle` › „Katalog“ | erfüllt |
| 74 | Flotte 15–50 vor dem Start oder Zufallsoption | `FleetConfig`, `RunSettingsDialog` | `fahrten` › „Zufällige Flottengröße“; `common` › „Zufällige Flottengröße“ | erfüllt |
| 75 | alle Fahrzeuge zählen (auch Rad, ÖPNV, Einsatz), Fußgänger getrennt | `FleetComposer`, `SimulationSnapshot.Stats` | `fahrten` › „Mischung für 30“ | erfüllt |
| 76 | feste Standardmischung (Gewichte aus 5.2.1) | `FleetComposer` | `fahrten` › „Mischung für 15 und 50“ | erfüllt |
| 77 | Gesamtflotte inklusive geparkter und stationierter Fahrzeuge | `Simulation`, `FleetComposer` | `simulation` › „Flotte konstant“ | erfüllt |
| 78 | Einhaltung des Straßenlimits zuschaltbar, Fahrzeuglimit bleibt | `SimulationConfig#respectRoadLimits`, `RunSettingsDialog` | `ui` › „Straßenlimit abschaltbar“ | erfüllt |
| 79 | Regen, Schnee, Glätte, Nebel senken die Zielgeschwindigkeit | `Weather#speedFactor`, `DrivingController` | `ereignisbetrieb` › „Regen: Pkw“; `wetter` › „Wettertabelle“ | erfüllt |
| 80 | fester Zustand je Wetterart, ohne Intensitätsstufen | `Weather` | `wetter` › „Wettertabelle“ | erfüllt |
| 81 | automatisch zufällige Wechsel oder fester Wetterplan | `WeatherController`, `WeatherSetup` | `wetter` › „Wetterplan“; `wetter` › „Zufallswechsel“; `ui` › „Wetter manuell oder mit automatischem Zufallswechsel“ | erfüllt |
| 82 | Stau: mindestens 3 Fahrzeuge, mindestens 30 s, unter 5 km/h | `CongestionDetector` | `stauerkennung` › „drei nach genau 30 s“; `stauerkennung` › „Genau 5 km/h“ | erfüllt |
| 83 | bei Stau auf dem Weg Alternativroute berechnen | `RerouteEvaluator` | `verkehrsfluss` › „M5-Szenario: Stau“ | erfüllt |
| 84 | neue Route sofort zuweisen, physisch am passenden Übergang | `RerouteDecision`, `Simulation` | `umleitung` › „Verzweigungspunkt“ | erfüllt |
| 85 | Mindestzeitersparnis für den Wechsel wegen Stau | `RerouteDecision` | `umleitung` › „Schwelle 45 s“ | erfüllt |
| 86 | Mindestzeitersparnis 30–60 s wählbar | `SimulationConfig`, `MainWindow` (Auswahl) | `umleitung` › „ganzzahlig 30–60 s“; `verkehrsfluss` › „Schwelle 60 s“ | erfüllt |
| 87 | Routenzeit mit Straße, Stau, Sperren, Ampelwartezeit, Wetter | `LiveTravelTimeEstimator` | `umleitung` › „Stau 2 s je Fahrzeug“; `ereignisbetrieb` › „Faktor 0,85“; `ereignisbetrieb` › „schließt gesperrte Straßen aus“ | erfüllt |
| 88 | MVC mit unabhängigem Simulationsmodell | Pakete `simulation` … `storage` ohne `ui` | `dokumentation` › „MVC“ | erfüllt |
| 89 | Steuerung veranlasst fortlaufende Darstellung, Simulationszeit unabhängig | `SimulationController`, `MainWindow` (Bildtakt) | `vergleich` › „Ablauftempo und Wiedergabe“; `ui` › „Interpolation“ | erfüllt |
| 90 | Zieltempo der Darstellung 30 Bilder je Sekunde | `MainWindow#FRAME_INTERVAL_MS` | `dokumentation` › „Bildtakt 33 ms“ | erfüllt |
| 91 | Wahl zwischen Genauigkeit und Darstellung unter Last | `LoadMode`, `SimulationController#executableTicks` | `ui` › „Unter Last“ | erfüllt |
| 92 | Genauigkeit als Voreinstellung, keine ausgelassenen Schritte | `LoadMode.ACCURACY` | `ui` › „Unter Last“ | erfüllt |
| 93 | vollständiges Endprodukt in nachvollziehbaren Segmenten | Segmentplan S01–S17 | `docs/FORTSCHRITT.md`; `docs/UEBERGABE.md` | erfüllt |
| 94 | zusammenhängende Segmente, Berichte an Meilensteinen | Segmentberichte | `docs/FORTSCHRITT.md` | erfüllt |
| 95 | Klassen, Zusammenhänge, Entscheidungen fachlich erklären, gezielt kommentieren | Javadoc, `docs/ARCHITEKTUR.md`, `docs/CODEBEISPIELE.md` | `codebeispiele` › „Haltelinie“; `codebeispiele` › „Phasenwahl“; `dokumentation` › „Codebeispiele“; `docs/CODEBEISPIELE.md` | erfüllt |
| 96 | nach jedem Segment kompilieren und testen | `scripts/build.sh`, `tests/AllTests` | `docs/FORTSCHRITT.md` (Teststand je Segment); `dokumentation` › „tatsächlichen Teststand“ | erfüllt |
| 97 | Fehler analysieren, selbst korrigieren, erneut testen | Fehlertabelle | `docs/FORTSCHRITT.md` (Abschnitt „gefundene und behobene Fehler“) | erfüllt |
| 98 | IDE-Projekt ohne Maven oder Gradle | `.project`, `.classpath`, `.idea`, `verkehrssimulation.iml` | `dokumentation` › „ohne Maven/Gradle“ | erfüllt |
| 99 | JDK 27 für Entwicklung, Build, Tests, Abnahme; Installation prüfen und dokumentieren | `scripts/build.sh` (`--release 27`) | `dokumentation` › „--release 27“; `docs/SCHLUSSPRUEFUNG.md` | erfüllt (Container); Teamrechner offen |
| 100 | JSON ausschließlich mit Standardbibliothek lesen und schreiben | `storage/json/JsonParser`, `JsonWriter` | `json` › „Syntaxfehler“; `dokumentation` › „Nur Standardbibliothek“ | erfüllt |
| 101 | Speicherstrategie mit Prüfung, Sicherung und Wiederherstellung (ohne Interviewantwort) | `SafeFileWriter`, `ProjectFiles`, `FileMenu` | `speichersicherheit` › „Ersetzen sichert“; `speichersicherheit` › „Defekte Hauptdatei“ | erfüllt |

## 2 Funktionskatalog A–H

| ID | Funktion (Priorität laut Abschnitt 10) | Komponente | Nachweis | Stand |
|---|---|---|---|---|
| A1 | verschiedene Fahrzeugtypen (Pflicht, besonders hoch) | `VehicleType`, `VehicleRenderer` | `vehicle` › „zehn Typen“; `ui` › „Alle zehn Fahrzeugtypen“ | erfüllt |
| A2 | unterschiedliche Geschwindigkeiten (Pflicht) | `VehicleType`, `DrivingProfile` | `vehicle` › „Katalog“; `fehlverhalten` › „Profile“ | erfüllt |
| A3 | Beschleunigung und Bremsung (Pflicht) | `MotionModel`, `DrivingController` | `vehicle` › „nach 2 s 41 m“; `verkehrsfluss` › „Betriebsbremsung genügt“ | erfüllt |
| A4 | Sicherheitsabstand (gewünscht) | `IntelligentDriverModel` | `vehicle` › „Gleichgewichtsabstand“ | erfüllt |
| A5 | Überholen (gewünscht) | `LaneChangeController`, `LaneChangeArbiter` | `verkehrsfluss` › „Überholen eines Fahrrads“ | erfüllt |
| A6 | unterschiedliches Fahrverhalten (gewünscht) | `DrivingProfile` (regeltreu, vorausschauend, unaufmerksam, Fehlverhalten) | `fehlverhalten` › „vorausschauendem“ | erfüllt |
| A7 | Pannen (gewünscht) | `IncidentEngine`, `TaskPlan` | `ereignisbetrieb` › „Panne auf zweispuriger Strecke“; `sandbox` › „Panne manuell“ | erfüllt |
| A8 | sinnvolle Ziele (Pflicht) | `TripGenerator`, `DayProfile` | `fahrten` › „Referenztag“ | erfüllt |
| A9 | Routenwahl (Pflicht) | `DijkstraRoutePlanner` | `routing` › „Schnellerer längerer Weg“ | erfüllt |
| A10 | Umleitung bei Stau und bei Sperrung | `RerouteEvaluator`, `RerouteDecision` | `verkehrsfluss` › „Umleitung erst ab 45 s“; `ereignisbetrieb` › „Umleiten“ | erfüllt |
| B1 | mehrere Straßentypen (Pflicht) | `RoadClass` | `vorfahrt` › „Vorfahrtsachse: Hauptstraße“ | erfüllt |
| B2 | mehrere Spuren (Pflicht) | `Road`, `Lane`, `LaneChangeController` | `map` › „Mehrspurige Straße“; `verkehrsfluss` › „Spurwechselkonflikt“ | erfüllt |
| B3 | Einbahnstraßen (gewünscht, im Editor bestätigt) | `RoadNetwork`, `MapDraft` | `routing` › „Einbahnstraße“ | erfüllt |
| B4 | Kreuzungen (Pflicht) | `IntersectionLayout`, `PriorityTrafficRules` | `knoten` › „konfliktfrei“; `map` › „Konflikte“ | erfüllt |
| B5 | T-Kreuzungen (gewünscht) | `IntersectionLayout` | `vorfahrt` › „T-Kreuzung A2“ | erfüllt |
| B6 | Kreisverkehre (Pflicht) | `PriorityTrafficRules` (Kreisverkehr) | `vorfahrt` › „Kreisverkehr“ | erfüllt |
| B7 | Abbiegespuren (Pflicht) | Fahrbeziehungen aus Kartendaten, `LaneChangeController` | `map` › „Abbiegearten“; `routing` › „Abbiegeverbot“ | teilweise (ausdrückliche Fahrbeziehungen aus Kartendaten; automatisch erzeugte erlauben Abbiegen aus jeder Spur) |
| B8 | Tempolimits (Pflicht) | `Road#speedLimitMps`, `LaneRestriction` | `ereignisbetrieb` › „50-km/h-Straße“; `ereignisse` › „Geschwindigkeitsauflagen“ | erfüllt |
| B9 | Sperrungen (Pflicht) | `EventManager`, `RoadAvailability` | `ereignisbetrieb` › „Manuelle Sperre“; `sandbox` › „Straße sperren“ | erfüllt |
| B10 | wachsende/erweiterbare Stadt (Pflicht) | `editor/*`, `MapChange` | `karteneditor` › „Kurve bauen und übernehmen“ | erfüllt |
| C1 | Ampeln (Pflicht) | `FixedSignalController`, `SignalPlant` | `vorfahrt` › „Feste Ampel A3“ | erfüllt |
| C2 | mehrere Phasen (Pflicht) | `SignalPhase`, `SignalPlans` | `einsatzprioritaet` › „drei Phasen“; `adaptiv` › „Fairness“ | erfüllt |
| C3 | Vorfahrt (Pflicht) | `PriorityTrafficRules` | `vorfahrt` › „Rechts vor links“; `vorfahrt` › „T-Kreuzung A2“ | erfüllt |
| C4 | Stoppschilder (Pflicht) | `PriorityTrafficRules` | `vorfahrt` › „Stoppschild an B2“; `knoten` › „Stoppschild B2“ | erfüllt |
| C5 | intelligente Ampeln (Pflicht) | `AdaptiveSignalController`, `traffic/sensor/*` | `ampelbetrieb` › „Lehrlauf adaptiv“; `adaptiv` › „Höchstgrün mit konkurrierender Anforderung“ | erfüllt |
| C6 | unmittelbare Benutzersteuerung der Signale (keine Pflicht) | Moduswahl statt Handschaltung | `ampelbetrieb` › „Stadtweiter Moduswechsel“ | bewusst nicht (Konfiguration von Modus, Überschreibung, Sensor- und Ampelausfall vorhanden) |
| C7 | Verkehrsüberwachung (gewünscht) | `DetailPanel`, `StatisticsPanel`, `EventListPanel` | `ui` › „S09: Kreuzungsdetails“; `ui` › „M5: Stau“ | erfüllt |
| D1 | Unfall (Pflicht) | `IncidentEngine`, `RandomAccidentModel` | `ereignisbetrieb` › „S10-Abnahme: Kollision“; `sandbox` › „Unfall und Panne manuell“ | erfüllt |
| D2 | Panne (Pflicht) | `IncidentEngine` | `ereignisbetrieb` › „Panne auf zweispuriger Strecke“ | erfüllt |
| D3 | Baustelle (Pflicht) | `PlannedEvent.Construction`, `LaneRestriction` | `ereignisbetrieb` › „Ende der Baustelle“; `vergleich` › „Baustelle“ | erfüllt |
| D4 | spontane Sperrung (Pflicht) | `SandboxCommands.CloseRoad` | `ereignisbetrieb` › „Manuelle Sperre“ | erfüllt |
| D5 | ungewöhnlich hohes Verkehrsaufkommen (Pflicht) | `PlannedEvent.HighDemand` | `ereignisbetrieb` › „Hohe Nachfrage“ | erfüllt |
| D6 | Ampelausfall (Pflicht) | `SignalPlant` (Ausfall, Wiederanlauf) | `ereignisbetrieb` › „Ampelausfall als Ereignis“; `ampelbetrieb` › „Ampelausfall an A3“ | erfüllt |
| D7 | Wetterereignisse (Pflicht) | `WeatherController`, `WeatherSetup` | `wetter` › „Wetterplan“ | erfüllt |
| D8 | Großveranstaltung (niedrige Priorität) | `PlannedEvent.HighDemand` zu einem Veranstaltungsort | `ereignisbetrieb` › „Hohe Nachfrage“ | teilweise (als Nachfragefenster zu einem Ort, ohne eigene Besucherlogik) |
| D9 | Polizei, Feuerwehr, Rettungsdienst (Pflicht) | `EmergencyService`, `DispatchPolicy` | `einsatzbetrieb` › „S11-Abnahme: schwerer Unfall“ | erfüllt |
| D10 | Wechselwirkung mehrerer Ereignisse (Pflicht) | `EventManager` (überlagerte Sperren) | `ereignisse` › „überlagerte Unfallsperre“; `vergleich` › „Wetter und Einsatz“ | erfüllt |
| E1 | pausieren (Pflicht) | `SimulationController#pause` | `vergleich` › „Ablauftempo und Wiedergabe“; `docs/bilder/m4_fenster.png` | erfüllt |
| E2 | Ablauftempo ändern (Pflicht) | `SimulationController#setSpeed` | `vergleich` › „Ablauftempo und Wiedergabe“ | erfüllt |
| E3 | Fahrzeuge hinzufügen/entfernen (Pflicht) | `SandboxCommands.AddVehicle`, `RemoveVehicle` | `parken` › „Hinzufügen prüft“; `parken` › „Entfernen während der Fahrt“ | erfüllt |
| E4 | Straßen sperren/freigeben (gewünscht) | `SandboxCommands.CloseRoad`, `ReleaseClosure` | `sandbox` › „Freigabe hebt genau diese Sperrung auf“ | erfüllt |
| E5 | Ampelschaltung konfigurieren (niedrig) | `SandboxCommands.SetSignalMode`, Überschreibung | `ampelbetrieb` › „Stadtweiter Moduswechsel“ | erfüllt |
| E6 | Unfall manuell auslösen (niedrig) | `SandboxCommands.TriggerAccident` | `sandbox` › „Unfall und Panne manuell“ | erfüllt |
| E7 | Baustelle erzeugen (niedrig) | `SandboxCommands.StartConstruction` | `sandbox` › „Baustelle einrichten“ | erfüllt |
| E8 | Verkehrsmenge ändern (niedrig) | `RunSettingsDialog` (Flotte, Fußgänger), `PlannedEvent.HighDemand` | `fahrten` › „Mischung für 15 und 50“; `ereignisbetrieb` › „Hohe Nachfrage“ | erfüllt |
| E9 | Fahrzeuge anklicken und beobachten (gewünscht) | `SimulationView`, `DetailPanel` | `ui` › „Klick auf ein Fahrzeug“; `ui` › „Detailtext nennt ID“ | erfüllt |
| E10 | Statistik ein-/ausblenden (gewünscht) | `MainWindow` (Schalter „Kennzahlen“), `StatisticsPanel` | `docs/bilder/s15_kreuzungen.png`; `ui` › „Ergebnisansicht“ | erfüllt |
| E11 | Stadt verändern (gewünscht) | `editor/*` | `karteneditor` › „Spur entfernen“ | erfüllt |
| E12 | neue Straßen bauen (gewünscht) | `MapDraft#addStreet`, `EditorPanel` | `karteneditor` › „Kurve bauen und übernehmen“ | erfüllt |
| F1 | Fahrzeugzahl | `SimulationSnapshot.Stats`, `RunMeasurement` | `ergebnisdatei` › „Messfenster“; `fahrten` › „Mischung für 30“ | erfüllt |
| F2 | Durchschnittsgeschwindigkeit | `RunMeasurement` (streckengewichtet) | `vergleich` › „Geschwindigkeitskennzahl daraus nachrechenbar“ | erfüllt |
| F3 | Stauanzahl | `CongestionDetector` | `stauerkennung` › „zählen je einmal“ | erfüllt |
| F4 | Staulänge | `CongestionDetector` | `stauerkennung` › „17,5 m Staulänge“ | erfüllt |
| F5 | durchschnittliche Fahrzeit | `TripStatistics`, `RunMeasurement` | `ergebnisdatei` › „Hauptstichprobe“ | erfüllt |
| F6 | Unfallanzahl | `SimulationSnapshot.Stats`, `RunMeasurement` | `ereignisbetrieb` › „S10-Abnahme: Kollision“ | erfüllt |
| F7 | Verkehr je Straße | `MeasurementLog` (Straßeneinfahrten) | `vergleich` › „Einfahrten je gerichteter Straße“ | erfüllt |
| F8 | meistbefahrene Straße | `RunMeasurement` (`mostUsedRoad`, `mostUsedRoads`) | `vergleich` › „Einfahrten je gerichteter Straße“ | erfüllt |
| F9 | Entwicklung über Zeit | `TimeSeries`, `ChartPanel` | `vergleich` › „Zeitreihen“; `vergleich` › „Blockmittel“ | erfüllt |
| F10 | Ergebnisse speichern | `ResultCodec`, `FileMenu` | `ergebnisdatei` › „Speichern, Laden“ | erfüllt |
| F11 | Läufe vergleichen | `Comparison`, `ComparisonRunner`, `ComparisonDialog` | `vergleich` › „S15-Abnahme: Paarvergleich“; `vergleich` › „Vergleichsansicht“ | erfüllt |
| G1 | Gebäude | `SimulationView` (Gebäude aus Orten) | `docs/bilder/s13_ringstadt.png`; `ui` › „Zeichnen beider Ansichten“ | erfüllt |
| G4 | Parkplätze | `ParkingManager`, `PlaceKind.PARKING` | `parken` › „Stellplatzverwaltung“ | erfüllt |
| G5 | Tankstellen | `PlaceKind.FUEL`, Referenzstadt | `ui` › „Ortsbeschriftung“; `docs/bilder/m4_referenzstadt.png` | erfüllt |
| G6 | Bushaltestellen | `Stop`, `TransitService` | `linienbetrieb` › „bedient alle Halte“ | erfüllt |
| G7 | Tag-/Nacht-Zyklus | `Daylight`, `EnvironmentOverlay` | `wetter` › „Tageslicht“ | erfüllt |
| G8 | Wetter | `Weather`, `WeatherController` | `wetter` › „Wettertabelle“ | erfüllt |
| G9 | unterschiedliche Stadtbereiche | `PlaceKind` (Wohnen, Arbeit, Einkauf, Gewerbe …), `ReferenceCityMap` | `fahrten` › „Standardflotte an passenden Standorten“ | erfüllt |
| G10 | zufällige Stadtgenerierung | `CityGenerator` | `kartengenerator` › „gleicher Startwert“ | erfüllt |
| G11 | mehrere generierbare Karten | `CityGenerator.Variant` (Raster, Ring) | `kartengenerator` › „Ringstadt mit Kurven“ | erfüllt |
| G12 | Karteneditor | `editor/*`, `EditorPanel`, `EditorOverlay` | `karteneditor` › „S13-Abnahme: in Pause“ | erfüllt |
| H1 | Busse | `VehicleType.BUS`, `TransitService` | `linienbetrieb` › „S12-Abnahme“ | erfüllt |
| H2 | Buslinien | `TransitLine`, `Timetable` | `linienbetrieb` › „bedient alle Halte“ | erfüllt |
| H3 | Lkw | `VehicleType.TRUCK`, `DayProfile` | `fahrten` › „Lkw ab 06:00“ | erfüllt |
| H4 | Polizei | `ServiceRole.POLICE`, `TaskPlan` | `einsatzbetrieb` › „Polizei zuerst“ | erfüllt |
| H5 | Krankenwagen | `ServiceRole.AMBULANCE` | `einsatzbetrieb` › „fehlender Rettungswagen“ | teilweise (Versorgen an der Stelle, kein Transport ins Krankenhaus) |
| H6 | Feuerwehr | `ServiceRole.FIRE` | `ereignisse` › „beendet die Feuerwehr ihre Aufgabe“ | erfüllt |
| H7 | Vorrang | `SignalPlant` (Priorität), `PriorityTrafficRules` | `einsatzprioritaet` › „Gleichzeitige Anforderungen“ | erfüllt |
| H8 | Reaktion auf Einsatzsignale | `EmergencyPassing` | `einsatzbetrieb` › „Wahrnehmung“ | erfüllt |
| H9 | vollständige Anfahrt zum Unfall | `EmergencyService`, `DijkstraRoutePlanner#planToRoad` | `einsatzbetrieb` › „Freigabe nach der letzten Aufgabe“ | erfüllt |

**Ergänzungen aus dem Interview und Abschnitt 10.**

| Ergänzung | Komponente | Nachweis | Stand |
|---|---|---|---|
| simulierte Regelverstöße (Katalog A) | `DrivingProfile.SPEEDING`/`RED_LIGHT`, Fehlerszenario S16, Sandbox | `fehlverhalten` (6 Tests); Kollision durch Unaufmerksamkeit: `ereignisbetrieb` (S10-Abnahme) | teilweise: „zu schnell“, „missachtet Rot“, „unaufmerksam“; kein riskantes Überholen (Abschnitt 5) |
| Abschleppfahrzeuge | `ServiceRole.TOW`, `IncidentEngine` | `ereignisbetrieb` (Panne, Räumen ab Ankunft des Abschleppers) | erfüllt |
| Straßenbahnen, Fahrräder, Motorräder, Fußgänger | `VehicleType`, `walking/*` | `linienbetrieb`, `rad-und-fussverkehr`, `fahrten` (Mischung) | erfüllt |
| Wartezeiten, Kreuzungsdurchfahrten, Einsatzankünfte (Ergänzung zu F) | `MeasurementLog`, `RunMeasurement` | `vergleich` (Kreuzungsdurchfahrt, Wetter und Einsatz) | erfüllt |

## 3 Prüfszenarien der Schlussabnahme (Abschnitt 12.1)

| Bereich | Nachweis | Stand |
|---|---|---|
| Programmstart und Verkehr | Start aus frischem JDK-27-Build (`docs/SCHLUSSPRUEFUNG.md` 1); `simulation` (M3), `routing` (Teststrecke), `fahrten` (Referenzstadt-Mischung) | erfüllt |
| Bewegung, Zeit und Signale | `vehicle` (25 m + 8 m/s → 41 m, unbewegtes Fahrzeug), `simulation` (ein Schritt = 1 s, 10 Subschritte), `vorfahrt`/`adaptiv` (Zeitgrenzen), `traffic` (konfligierende Einfahrten) | erfüllt |
| Stau und Umleitung | `stauerkennung` (2/3 Fahrzeuge, 29/30 s, genau/unter 5 km/h), `umleitung` (Restfahrzeit, Verzweigungspunkt, Schwelle) | erfüllt |
| Wetter und Ereignisse | `wetter`, `ereignisbetrieb` (Panne, Baustelle, Unfall, überlagerte Sperre) | erfüllt |
| Einsatz und Priorität | `einsatzbetrieb` (Schwere/Eingang, Nichtverfügbarkeit, 300 m / Nebel, Rettungsgasse, einspurig, Freigabe nach allen Aufgaben), `einsatzprioritaet` | erfüllt |
| Stadt und Teilnehmer | `parken`, `linienbetrieb` (Kapazität, Verspätung), `rad-und-fussverkehr` (Radweg, markierte Querung) | erfüllt |
| Bedienung und Daten | `ui`, `karteneditor` (nur in Pause, Abbruch schützt), `zustandsdatei` (120 s tickgleich), `speichersicherheit`, `kartendatei`; Vorführfolge 4 in `docs/SCHLUSSPRUEFUNG.md` | erfüllt |
| Auswertung und Umfang | `vergleich`, `docs/VERSUCHSPLAN.md`, `docs/UMFANGSMESSUNG.md`, Teststand in Abschnitt 0 | erfüllt |

## 4 Zweiter Durchgang: technische Konsistenz

Automatisch bei jedem Build (Gruppe `dokumentation`, 11 Tests):

| Prüfung | Was verglichen wird | Ergebnis S17 |
|---|---|---|
| Standardbibliothek | jeder `import` in `src/main/java` beginnt mit `java.`, `javax.` oder `de.verkehrssimulation.` | bestanden |
| MVC | Pakete außer `ui` und `app` enthalten weder `javax.swing`, `java.awt` noch `de.verkehrssimulation.ui` | bestanden |
| Build | keine Maven-/Gradle-Dateien; `build.sh` kompiliert ohne Überschreibung mit `--release 27`; IDE-Projektdateien vorhanden | bestanden |
| Bezifferte Vorgaben | Interviewwerte (Subschritte, Start, Abstände, Hörweite, Grünzeiten, Gelb, Alles-Rot, adaptive Grenzen, Stauregel, Flotte, Bildtakt) stehen so im Code | bestanden |
| Vollständigkeitstabelle | jede Zeile 01–101 und A1–H9 genau einmal, erlaubter Stand, jeder Verweis gültig | bestanden |
| Dateiformat | jeder speicherbare Bedienbefehl (`SandboxCommands`) steht in `docs/DATEIFORMAT.md` | bestanden, nachdem `AddVehicleWithProfile` ergänzt wurde |
| Versuchsplan ↔ Ergebnisdateien ↔ Code | für jeden Versuch: Datei vorhanden, Programmstand = `ProgramInfo` (seit S17 `Verkehrssimulation 1.0.0`), Ausgangslage je Startwert gleich dem heute aus dem Code erzeugten Fingerabdruck, Differenzspalten „Ø Wartezeit je Fahrt“ und „Ø Fahrzeit“ gleich der Zusammenfassung der Datei (±0,005); Hauptachse Startwert 42 neu gerechnet = Datei | bestanden, nachdem eine Rundung (−0,875 → −0,88 statt −0,87) und die S16-Werte nachgetragen waren |
| Codebeispiele (S17) | jeder Auszug in `docs/CODEBEISPIELE.md` (Marke `auszug: Datei a-b`) ist Zeile für Zeile gleich der Quelldatei | bestanden |
| Essaygrundlage (S17) | jede Aussage E1–E15: Differenz (Mittel, kleinste, größte; ±0,005) und Fallzahlspanne je Lauf aus der Ergebnisdatei; jede Richtungszeile R1–R4 aus den Summenkennzahlen nachgerechnet (±0,05 Prozentpunkte, Durchfahrten exakt) | bestanden |
| Pfade (S17) | jeder Pfad unter `src/`, `docs/`, `scripts/` in `UEBERGABE.md`, `ESSAYGRUNDLAGE.md`, `CODEBEISPIELE.md` und `README.md` existiert | bestanden |
| Teststand | `docs/FORTSCHRITT.md` nennt „296 bestanden, 0 gescheitert“ = Zahl der registrierten Tests | bestanden |

Zusätzlich in S16 von Hand geprüft:

| Prüfung | Vorgehen | Ergebnis |
|---|---|---|
| Lange Läufe aller 15 Bibliotheksszenarien | Referenztag 10 h, alle übrigen 1 h; Überlappungen, Notbremsungen, Kollisionen, Regelverstöße je Lauf gezählt (Prüfprogramm `Regress16` außerhalb des Projekts, Ergebnis in Abschnitt 4.1) | 0 Überlappungen außer im Kollisions-Fehlerszenario (beabsichtigt); Notbremsungen nur bei Einsätzen, Unfällen und Glätte/Regen (4.1) |
| Versionsangaben | `version.properties`, `ProgramInfo`, Ergebnisdateien, `DATEIFORMAT.md`, `README.md` | S16 einheitlich `0.16.0-S16`; S17 einheitlich `1.0.0` (Ergebnisdateien neu gespeichert, Werte unverändert) |
| Versuchsbedingungen in der Doku | `VERSUCHSPLAN.md` Abschnitte 2–4 gegen `Experiment`, `ExperimentPlan`, `ComparisonScenarios` | Flottengrößen, Abstände, Muster 3 : 1, Fenster [600, 4200), Sperrung A2-A3 06:25–06:40, Unfall A4-A3 ab 06:30 stimmen |
| Bedienwege | Vorführfolge 1–5 unter JDK 27 und Xvfb (`docs/SCHLUSSPRUEFUNG.md`) | siehe dort |

### 4.1 Lange Läufe (S16, JDK 27)

| Szenario | Dauer | Fahrten | Überlappungen | Notbremsungen (Sekunden) | Kollisionsunfälle | Regelverstöße |
|---|---|---|---|---|---|---|
| Einstiegskarte | 1 h | 15 | 0 | 0 | 0 | 0 |
| Referenzstadt, Referenztag | **10 h** | 38 | 0 | **0** (vor der S16-Korrektur 1, S15: 2) | 0 | 0 |
| Lehrlauf fest / adaptiv | 1 h | 56 / 56 | 0 | 0 | 0 | 0 |
| Stau und Umleitung (M5) | 1 h | 50 | 0 | 0 | 0 | 0 |
| Referenzstadt-Ereignisse | 1 h | 71 | 0 | 5 (Straßenbahn bei Regen am Halt 0,90–0,91 m/s² bei 0,90 m/s² Betriebsbremse; Pkw bei Glätte vor Gelb) | 0 | 0 |
| Ereignisstrecke | 1 h | 15 | 0 | 0 | 0 | 0 |
| Kollisions-Fehlerszenario | 1 h | 8 | 1 (beabsichtigt) | 1 (beabsichtigt) | 1 | 0 |
| Fehlverhalten (S16) | 1 h | 34 | 0 | 0 | 0 | 8 × zu schnell, 4 × Rot (beabsichtigt) |
| Einsatzstrecke | 1 h | 21 | 0 | 8 (Unfallfahrzeug kommt zum Stehen; spätes Platzmachen bei Martinshorn aus kurzer Entfernung) | 0 | 0 |
| Referenzstadt-Einsatz | 1 h | 54 | 0 | 3 (Unfallbeteiligte; Platzmachen) | 0 | 0 |
| Linienbetrieb, Radbrücke, Rasterstadt, Ringstadt | 1 h | 56 / 4 / 56 / 54 | 0 | 0 | 0 | 0 |

„Notbremsung“ bedeutet hier eine Verzögerung über der wetterabhängigen Betriebsbremse in mindestens einem Subschritt.

## 5 Lücken, Gründe und nächste Schritte

| Lücke | Grund | Nächster Schritt |
|---|---|---|
| Build und Start auf den Teamrechnern unter JDK 27 nicht geprüft | am Ausführungsort nur Linux-Container; Windows/macOS nicht verfügbar | Team führt `scripts/build.sh` (bzw. die Windows-Befehle aus `README.md`) mit JDK 27 aus und trägt `java -version`, `javac -version` und den Teststand in `docs/FORTSCHRITT.md` ein |
| Rotzeit-Schätzung der Routenwahl bei adaptiver Steuerung führt zu Umwegen | Regel aus Auftrag 5.4.1 (Mittel der letzten fünf Rotzeiten einschließlich Ruhe) umgesetzt; Teamentscheidung seit S15 offen | Team entscheidet: beibehalten oder dokumentiert ändern (z. B. nur Rotzeiten mit Anforderung); bei Änderung Versuche neu rechnen (`VERSUCHSPLAN.md` 7.1) |
| Regelverstoß „riskantes Überholen“ fehlt | verlangt das Umgehen der Lückenprüfung beim Spurwechsel; ohne Kollisionsfolge wenig aussagekräftig, mit Kollisionsfolge großer Eingriff in `LaneChangeArbiter` | bei Bedarf als eigenes Profil mit verkleinerter Mindestlücke und Kollisionsprüfung ergänzen; sonst als Grenze im Essay nennen |
| Notbremskennzeichnung bei Regen/Glätte (IDM-Überschwingen 1–8 % über der stark verminderten Betriebsbremse) | Folgemodell darf kurz stärker verzögern als die Betriebsbremse; physikalisch weit unter der Notbremse | Kennzeichnung erst ab einer Schwelle (z. B. Betriebsbremse + 10 %) oder Vorausschau auf Haltepunkte mit verminderter Bremse; danach Versuche neu rechnen |
| Kein Überlastversuch | Nachfrage der Versuche liegt unter der Kapazität (keine Staus nach 3/30/5) | optional fünf Startwerte mit höherer Nachfrage ergänzen (`Experiment`) |
| Krankentransport ins Krankenhaus | Versorgen endet an der Einsatzstelle (Vereinfachung seit S11) | als Grenze dokumentiert; Erweiterung über eine Zielfahrt des Rettungswagens möglich |
| Editor legt Gehwege, Übergänge, Haltestellen und Linien nicht neu an | Umfang S13: diese werden nur als abhängige Ressourcen mit entfernt | als Grenze dokumentiert |
| Fußgänger begegnen sich auf dem Gehweg nicht | Vereinfachung S12 | als Grenze dokumentiert |
| Kein Editor für Wetterpläne | Wettermodus je Szenario, im Fenster manuell oder automatisch (S16) | als Grenze dokumentiert |
| Essay, Quellen, Kennzeichnung der Eigenanteile | Aufgabe des Teams; KI-Beiträge stehen in `docs/KI_NUTZUNG.md` | Essaygrundlage mit belegten Aussagen und geprüften Quellen (`docs/ESSAYGRUNDLAGE.md`) und Codebeispiele (`docs/CODEBEISPIELE.md`) liegen seit S17 vor; Essaytext und Eigenanteile schreibt das Team, dazu die Teamspalten in `docs/KI_NUTZUNG.md` |
