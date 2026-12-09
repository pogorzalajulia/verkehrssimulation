# Dateiformat – Formatreferenz Version 1 (Stand S17)

Alle Projektdateien sind JSON nach RFC 8259 in **UTF-8**. Gelesen und geschrieben wird ausschließlich mit der
Java-Standardbibliothek (`storage/json`). Jede Datei beginnt mit

```json
{ "kind": "map" | "state" | "result", "schemaVersion": 1, … }
```

## 1 Allgemeine Regeln

| Regel | Festlegung |
|---|---|
| Kodierung | UTF-8 ohne Byte-Order-Mark (ein vorhandenes BOM wird beim Lesen ignoriert); ungültige Bytefolgen werden mit Byteposition gemeldet |
| Syntax | streng nach RFC 8259: keine Kommentare, keine nachgestellten Kommas, keine führenden Nullen, keine Steuerzeichen in Zeichenketten, kein Inhalt nach dem Dokument; doppelte Feldnamen sind ein Fehler (mit Pfad und Zeile) |
| Prüfreihenfolge | 1. Syntax (Meldung mit Zeile/Spalte) → 2. Dateiart und Version → 3. Format (Pflichtfelder, Typen, Wertebereiche, unbekannte Felder; Meldung mit Pfad wie `$.edges[1].to`) → 4. fachliche Prüfung (Verweise, Geometrie, Kartenregeln) → 5. nur `state`: Nachrechnen und Abgleich |
| Unbekannte Felder | werden in Version 1 **mit Pfad zurückgewiesen** (ein Tippfehler wie `speedLimitKh` erzeugt keine stillschweigend andere Simulation) |
| Optionale Listen | fehlen sie, gelten sie als leer |
| IDs | stabile Zeichenketten aus Buchstaben, Ziffern, `-`, `_`, `.`; eindeutig je Art |
| Zahlen | Einheit im Feldnamen (`xM` Meter, `speedLimitKmh` km/h, `durationS` Sekunden, `…Tick` Ticks seit Laufbeginn); ganze Werte ohne Nachkommastellen, sonst die kürzeste Darstellung, die beim Einlesen denselben `double` ergibt (`-0.0` bleibt erhalten) |
| Fehlende Werte | `null` (z. B. Mittelwert ohne Stichprobe) – nie 0 |
| Unbegrenzte Werte | Zeichenkette `"Infinity"` bzw. `"-Infinity"` (nur im Zustandsabbild) |
| Aufzählungen | Name der Konstante in Großbuchstaben (Liste in Abschnitt 5) |
| Versionen | `schemaVersion` ≠ 1 → Abweisung mit gelieferter und unterstützter Version. Eine spätere Version führt eine Migration an einer Kopie aus und prüft sie mit den Beispieldateien dieser Version (`src/test/resources/de/verkehrssimulation/storage`, `src/main/resources/de/verkehrssimulation/maps`) |

## 2 Karte (`kind: "map"`)

| Feld | Typ | Pflicht | Bedeutung / Standard |
|---|---|---|---|
| `id` | ID | ja | Karten-ID |
| `name` | Text | nein | Anzeigename; Standard = `id` |
| `revision` | Zahl ≥ 1 | nein | Kartenrevision; Standard 1 |
| `autoMovements` | bool | nein | `true`: Fahrbeziehungen an Knoten werden nach den Modellregeln erzeugt (zusätzlich zu `movements`); Standard `false` |
| `junctions[]` | Liste | ja | `id`, `xM`, `yM`; optional `name`, `control` (Standard `NONE`), `radiusM` (Standard automatisch) |
| `edges[]` | Liste | ja | gerichtete Kante: `id`, `kind`, `from`, `to`; optional `roadClass` (Standard nach `kind`: `ROAD` → `RESIDENTIAL`), `name`, `polylineM` (Stützpunkte `[x, y]` in Fahrtrichtung, erster/letzter = Knoten; Standard gerade), `speedLimitKmh` (Standard des Straßentyps) |
| `lanes[]` | Liste | ja | `id` = `<edgeId>-<index>`, `edgeId`, `index` (0 = rechte Spur, lückenlos ab 0), `widthM` (0,5–10), `allowedTypes` (Zulassungsklassen, mindestens eine) |
| `movements[]` | Liste | ja (darf leer sein) | `id`, `fromLane`, `toLane`; beide Spuren müssen sich am gemeinsamen Knoten treffen |
| `destinations[]` | Liste | ja | `id`, `accessJunction`; optional `name`, `kind` (Standard `DESTINATION`), `xM`/`yM` (nur gemeinsam; Standard Zugangsknoten), `capacity` (0 = unbegrenzt) |
| `stops[]` | Liste | nein | `id`, `name`, `roadId`, `positionM`, `mode` (`BUS`/`TRAM`) |
| `lines[]` | Liste | nein | `id`, `name`, `mode`, `terminusPlaceId`, `roadIds`, `stops[]` (`stopId`, `alightShare` 0–1, `arrivalIntervalS`), `headwayS`, `firstDepartureS`, `terminusIntervalS` |
| `crossings[]` | Liste | nein | markierter Übergang: `id`, `name`, `type` (`ZEBRA`/`SIGNAL`), `footRoadId` (Gehwegkante; die gekreuzten Spuren bestimmt der Kartenbau) |
| `bikeConnections[]` | Liste | nein | Knoten, an denen Radweg und Fahrbahn für Fahrräder verbunden sind |

**Signale und Sensoren** sind in Version 1 keine eigenen Listen: Signalprogramme (Phasen, Gelb 3 s, Alles-Rot 2 s,
Grünzeiten) und Messstellen (Schleife je Zufahrtsspur, Radar Hauptachse, Kamera Nebenrichtung) folgen eindeutig aus
`control: "TRAFFIC_LIGHT"` und der Knotengeometrie (Abschnitte 6.2/6.3, `traffic/SignalPlans`, `SensorNetwork.standard`).
Der Ampelmodus je Knoten (fest/adaptiv) gehört zum Szenario (`config.signalMode`, `config.signalOverrides`).

Fachliche Prüfung: Die Datei wird in die Bauangaben (`RoadNetwork.Source`) gelesen und über denselben Weg gebaut wie
im Editor und im Generator (`RoadNetwork.Builder.from`). Befunde tragen den Pfad in der Datei, z. B.
`$.edges[1].to: Wert 'Z': Knoten existiert nicht (fehlende Referenz)`.

Beispiele: `src/test/resources/de/verkehrssimulation/storage/test-gerade.json` (Testkarte aus dem Auftrag, Abschnitt 8.5),
`umlaute-escapes.json`, die Fehlerfälle `test-gerade-*.json` und die eingebauten Karten in
`src/main/resources/de/verkehrssimulation/maps/` (ein Test hält sie mit dem Code gleich).

## 3 Simulationsstand (`kind: "state"`)

| Feld | Inhalt |
|---|---|
| `program` | Programmname und -version der Erstellung (z. B. `Verkehrssimulation 1.0.0`) |
| `savedAt` | Erstellungszeit (ISO 8601) – gehört nicht zum fachlichen Vergleich |
| `summary` | `scenarioId`, `scenarioName`, `mapId`, `mapRevision`, `tick`, `timeOfDay`, `day`, `fleetSize` – zur Auswahl und für das Sicherungsangebot, ohne Nachrechnen lesbar |
| `scenario` | Startaufstellung: `id`, `name`, `description`, `map` (eingebettete Kartendatei der Ausgangsrevision), `config` (alle Laufparameter, seit S15 mit `accidentDraws`: `STREAM` = Ereignisstrom, `PREPARED` = vorbereitete Versuchswerte je Zeit und Straße), `dayProfile`, `fleet` (oder `null`), `spawns`, `weather` (Startwetter, Modus, Plan), `events` (vorgegebene Ereignisse, Variante im Feld `event`), `preparedAccidentValues`, `walking`; seit S15 optional `trips` (vorbereiteter Fahrtenplan: `vehicleId`, `destinationPlaceId`, `departureSecond`, `stayAfterArrivalS`, `purpose`) und `window` (`fromTick`, `toTick`; fehlt in älteren Dateien) |
| `journal[]` | angewendete Eingaben in Reihenfolge: `{tick, sequence, command}` (Befehl, Variante im Feld `command`) bzw. `{tick, map, accepted}` (Kartenänderung mit vollständiger Karte der neuen Revision) |
| `pendingCommands[]` | `{targetTick (−1 = nächster Tick), sequence, command}` |
| `nextCommandSequence` | nächste Befehlsnummer |
| `state` | vollständiges Abbild des Standes an der Tickgrenze (siehe unten) |

`state` enthält: `tick`, `secondOfDay`, `day`, `subStepCounter`, `map` (`id`, `revision`), `ids` (nächste Fahrzeug-ID,
Befehlsnummer, Protokollnummer), `random` (je Strom: Nummer 1–5, Algorithmusversion, Basiswert, Zahl der Entnahmen),
`vehicles` (Typ, Zustand, Stück, Spur, Frontposition, Geschwindigkeit, Beschleunigung, Route mit Index, Ziel, Wartegrund,
Fahrt- und Wartezeit, Standort, Plan, Einsatz- und Linientexte, Körperlagen je Subschritt), `occupancy` (Heckbelegung je
Stück und Spurwechsel-Ausgangsspur), `trips` (alle Planeinträge mit Status und Zeiten), `parking`, `reservations`,
`signals` (Phase, Stufe, Restzeit, Modus, Anforderungen, Sensorwerte), `jams` (mit Beginn), `environment`, `events`
(einschließlich Einsatzzeilen mit Aufgabenstand), `transit` (Linien, Fahrgäste, Fahrplanfortschritt), `pedestrians`,
`crossings`, `stats`, `reroutes`, `tripRecords`, `cancelRecords`, `timeSeries` (spaltenweise, `firstTick`), seit S15
`measurements` (Zahl und letzter Zeitpunkt der Durchfahrten, Straßeneinfahrten, abgeschlossenen Signalstufen und
Zufallsversuche, Zahl der Platzmachen-Vorgänge und Rückstau-Messungen, offene Signalstufen, Einsatzankünfte,
Linienfahrten, seit S16 Zahl der Regelverstöße `violations`), `log`. Seit S16 enthält `stats` zusätzlich
`speedingViolations`, `redLightViolations` und `redLightIntentions` (Fehlverhaltensprofile, Abschnitt 5.2 des Auftrags).
Zustandsdateien aus S14 enthalten `measurements` und die Zeitreihenspalten `DISTANCE`/`ACTIVE_TIME` noch nicht, Dateien
aus S14/S15 auch nicht die S16-Felder. Solche Teile werden beim Laden dann nicht verglichen (sie ändern den Ablauf
nicht), alles Übrige unverändert (`StateCodec.ADDED_LATER`).

**Laden und Wiederanlauf.** Nach Format- und Verweisprüfung (jede eingebettete Karte besteht die Kartenprüfung,
Revisionen steigen, Kopf, Journal und Abbild passen zueinander, ausstehende Befehle liegen nicht in der Vergangenheit)
rechnet ein frischer Lauf das Journal bis zum gespeicherten Tick nach (`simulation/Journal#replay`). Danach muss sein
Abbild Feld für Feld dem gespeicherten entsprechen; eine Abweichung wird mit Pfad gemeldet
(`$.state.vehicles[3].frontPositionM: gespeichert …, nachgerechnet …`). Erst dann ersetzt der Lauf den aktiven.
Gespeichert werden nur Läufe aus einem Szenario und nur Bedienbefehle der Sandbox (keine programminternen Befehle).

## 4 Ergebnis (`kind: "result"`)

Eine Ergebnisdatei enthält **entweder** einen Einzellauf (Felder unten auf oberster Ebene) **oder** einen Vergleich
(`comparison`, Abschnitt 4.1). Die Datei wird beim Speichern mit dem Projektleser geprüft; Laden zeigt sie ohne erneute
Simulation an. Beispiele: `docs/ergebnisse/vergleich-*.json` (siehe `docs/VERSUCHSPLAN.md`).

| Feld | Inhalt |
|---|---|
| `run` | `scenarioId`, `scenarioName`, `description` (Versuch, Startwert, Steuerung, Startzustand, Fahrtenplan, Störungsmodus), `startFingerprint` (SHA-256 der Ausgangslage ohne Ampelsteuerung, siehe unten), `mapId`, `mapRevision`, `seed`, `startTimeOfDay`, `subStepsPerSecond`, `dayProfile`, `parkingProfile`, `rerouteThresholdS`, `fleetSize`, `signalModes` (Knoten → `FIXED`/`ADAPTIVE`), `weather` (am Messende), `weatherMode`, `randomAccidents`, `accidentDraws`, `focusIntersection` (Vergleichskreuzung, sonst `null`), `program`, `savedAt` |
| `window` | `fromTick`, `toTick` (halboffen), `from`, `to` (Uhrzeit), `rule` (Zuordnungsregel im Klartext) |
| `metrics[]` | `id`, `label`, `unit`, `value` (`null` = keine Daten), `sampleSize`, `definition` |
| `samples` | `completed` (Hauptstichprobe: Einzelfahrten mit Beginn, Ankunft, Fahr- und Wartezeit), `warmup` (Anzahl), `open` (am Messende laufend), `cancelled` (im Fenster abgebrochen) |
| `details` | Einzelwerte des Fensters (S15): `intersections[]` (je Knoten `passages`, `main`/`side` mit `passages`, `meanWaitS`, `maxWaitS`, `maxQueueM` – größte stehende Reihe ab der Haltelinie, je Sekunde gemessen –, dazu `greenPhases`, `emptyGreenPhases`, `restSeconds`), `roads[]` (`roadId`, `entries`, absteigend), `mostUsedRoads` (alle bei Gleichstand), `accidents[]` (`eventId`, `type`, `cause`, `severity`, `location`, `startTick`), `emergencyArrivals[]` (`eventId`, `role`, `vehicleId`, `alarmTick`, `arrivalTick`, `hindered`), `openEmergencyRoles`, `transitTrips[]` (`lineId`, `trip`, `vehicleId`, Soll-/Ist-Abfahrt, Ende, Abweichungen), `jams[]` (`id`, `roadId`, `startTick`, `endTick` oder −1, `peakLengthM`), `reroutes[]` (`tick`, `vehicleId`, `trigger`, `switchNodeId`, `closure`), `yields[]` (`tick`, `vehicleId`, `emergencyVehicleId`, `cause`) |
| `series[]` | `id`, `label`, `unit`, `firstTick`, `values` (je vollendeter Sekunde; Wert i beschreibt [firstTick + i − 1, firstTick + i)) |
| `note` | freier Hinweis oder `null` |

Kennzahlen (IDs): `completedTrips`, `averageTravelTime`, `averageWaitingTime`, `maxWaitingTime`, `throughput`,
`warmupTrips`, `openTrips`, `cancelledTrips`, `averageSpeed` (streckengewichtet: 3,6 × Σ Meter ÷ Σ aktive
Fahrzeugsekunden; Fallzahl = aktive Fahrzeugsekunden), `distance` (km), `averageDriving`, `averageWaitingVehicles`,
`waitingAtEnd`, `peakJamLength`, `peakActiveJams`, `jamsStarted`, `intersectionPassages`, `mostUsedRoad`, `focusPassages`,
`mainWait`, `mainWaitTotal` (S17), `mainMaxWait`, `mainQueue`, `sideWait`, `sideWaitTotal` (S17), `sideMaxWait`, `sideQueue`, `emptyGreen`, `restSeconds`, `accidents`,
`randomAttempts`, `expectedRandomAccidents`, `breakdowns`, `emergencyResponse`, `hinderedArrivals`, `emergencyYields`,
`reroutes`, `closureReroutes`, `openEmergencyRoles`, `transitDelay`, seit S16 `violations` (im Fenster ausgeführte
Regelverstöße aus Fehlverhaltensprofilen). Die Richtungs- und Grünzeitwerte (`main…`, `side…`,
`focusPassages`, `emptyGreen`, `restSeconds`) beziehen sich auf `focusIntersection`; ohne Vergleichskreuzung entfallen sie.
Zeitreihen (IDs): `DRIVING`, `AVERAGE_SPEED`, `WAITING`, `ACTIVE_JAMS`, `JAM_LENGTH`, `COMPLETED_TRIPS`, `PEDESTRIANS`,
seit S15 `DISTANCE` (zurückgelegte Meter je Sekunde) und `ACTIVE_TIME` (aktive Fahrzeugsekunden ohne Halt an
Haltestellen) – aus beiden lässt sich `averageSpeed` nachrechnen.

**Ausgangslage (`startFingerprint`).** SHA-256 über Karte (ID, Revision, Bauangaben), Laufparameter mit neutralisierter
Ampelsteuerung, Tagesprofil, Flotte, Aufstellung, Wetter, vorgegebene Ereignisse, vorbereitete Werte, Fußverkehr,
Fahrtenplan und Messfenster. Beide Läufe eines Paares haben denselben Wert; ein anderer Startwert oder eine zusätzliche
Sperrung ergeben einen anderen.

### 4.1 Vergleich (`comparison`)

| Feld | Inhalt |
|---|---|
| `experiment`, `experimentLabel` | Versuchsschlüssel (`schwach`, `hauptachse`, `baustelle`, `wetter-einsatz`, `zufallsunfaelle`; bei manuellem Vergleich die Szenario-ID) und Bezeichnung |
| `question` | Forschungsfrage (Abschnitt 9.3) |
| `pairs[]` | je Startwert: `seed`, `startFingerprint`, `fixed` und `adaptive` (je ein vollständiges Einzelergebnis wie oben), `differences[]` |
| `differences[]` | `metricId`, `label`, `unit`, `fixed`, `adaptive`, `difference` (= adaptiv − fest, Einheit der Kennzahl), `percent` (100 × Differenz ÷ fest, `null` bei festem Wert 0), `samplesFixed`, `samplesAdaptive`, `note` (Grund bei fehlender Stichprobe oder nicht definiertem Nenner; Fallzahlen bei unterschiedlicher Stichprobe) |
| `summary[]` | je Kennzahl über alle Paare: `pairs` (Paare mit Differenz), `meanDifference`, `minDifference`, `maxDifference` |
| `note` | Erzeugung (automatisch/manuell, Startwerte) |

Ein Paar entsteht nur aus zwei Einzelergebnissen mit gleicher Ausgangslage, gleichem Startwert und gleichem Messfenster,
von denen eines durchgehend fest und eines durchgehend adaptiv gesteuert war; sonst meldet die Anwendung „Nicht
vergleichbar: …“ mit allen Gründen. Jede Differenz lässt sich aus den beiden gespeicherten Einzelergebnissen nachrechnen.

## 5 Aufzählungswerte

| Typ | Werte |
|---|---|
| Kantenart `kind` | `ROAD`, `BIKE_PATH`, `FOOT_PATH`, `TRACK` |
| Straßentyp `roadClass` | `MAIN`, `COLLECTOR`, `RESIDENTIAL` (zu `ROAD`), `BIKE_PATH`, `FOOT_PATH`, `TRACK` |
| Zulassung `allowedTypes` | `CAR` (Pkw, Motorrad, Polizei, Rettungswagen), `TRUCK` (Lkw, Feuerwehr, Abschleppfahrzeug), `BUS`, `TRAM`, `BICYCLE`, `PEDESTRIAN` |
| Knotenregelung `control` | `NONE`, `RIGHT_BEFORE_LEFT`, `PRIORITY_SIGNS`, `STOP_SIGNS`, `TRAFFIC_LIGHT`, `ROUNDABOUT` |
| Ortsart `kind` (Ziel) | `DESTINATION`, `HOME`, `WORK`, `SHOP`, `FUEL`, `PARKING`, `DEPOT`, `POLICE_STATION`, `FIRE_STATION`, `RESCUE_STATION`, `EVENT`, `TERMINUS` |
| Übergang `type` | `ZEBRA`, `SIGNAL` |
| Fahrzeugtyp | `CAR`, `TRUCK`, `MOTORCYCLE`, `BUS`, `TRAM`, `BICYCLE`, `POLICE`, `FIRE_ENGINE`, `AMBULANCE`, `TOW_TRUCK` |
| Wetter / Modus | `CLEAR`, `RAIN`, `SNOW`, `ICE`, `FOG` / `MANUAL`, `RANDOM`, `PLAN` |
| Zufallsversuche `accidentDraws` | `STREAM` (Ereignisstrom), `PREPARED` (vorbereiteter Wert je Startwert, Zeitpunkt und Straße – gleich in beiden Läufen eines Paares) |
| Ampelmodus | `FIXED`, `ADAPTIVE` |
| Parken / Sperrung | `UNLIMITED`, `LIMITED` / `DETOUR`, `WAIT` |
| Schwere | `LIGHT`, `MEDIUM`, `SEVERE` |
| Fahrprofil (`spawns[].profile` als Objekt `id`, `label`, `freeSpeedFactor`, `timeGapFactor`, `deliberateError`; Kennung `id`) | `REGULAR` (regeltreu), `ANTICIPATING` (vorausschauend), `INATTENTIVE` (unaufmerksam, Fehlerszenario S10), seit S16 `SPEEDING` (Fehlverhalten „zu schnell“: Straßenlimit × 1,2, höchstens Typgrenze) und `RED_LIGHT` (Fehlverhalten „missachtet Rot“: überspringt nur die Signalprüfung) |
| Befehle (`command`) | `AddVehicle`, `AddVehicleWithProfile` (S16: zusätzlich `profileId`), `AssignDestination`, `CloseRoad`, `PlacePedestrian`, `ReleaseClosure`, `RemoveVehicle`, `SetHorn`, `SetSensorFailure`, `SetSignalFailure`, `SetSignalMode`, `SetWeather`, `StartConstruction`, `StartSignalFailureEvent`, `TriggerAccident`, `TriggerBreakdown` |
| Vorgegebene Ereignisse (`event`) | `Construction`, `Closure`, `SignalFailure`, `HighDemand`, `Breakdown`, `Accident`, `AccidentOnRoad` |

## 6 Sicheres Schreiben (Frage 101)

1. Jeder Auftrag schreibt in eine eigene temporäre Datei im Zielordner (`.<name>.<zufall>.tmp`), Aufträge für dasselbe
   Ziel laufen nacheinander.
2. Die Datei wird geschlossen (auf den Datenträger erzwungen), mit dem Projektleser erneut gelesen und geprüft; ein
   Stand wird dabei vollständig nachgerechnet.
3. Ist die vorhandene Datei gültig, wird sie als `<name>.sicherung.json` gesichert (ebenfalls über eine temporäre Datei
   und atomaren Austausch). Eine ungültige Altdatei ersetzt nie eine gültige Sicherung.
4. Atomarer Austausch der neuen Datei. Unterstützt das Dateisystem ihn nicht, wird abgebrochen; die gültige Fassung bleibt.
5. Jeder Fehler entfernt die temporäre Datei und erscheint als Fehlermeldung, nie als Erfolg.

Ist eine Hauptdatei beim Öffnen defekt, bietet die Oberfläche die geprüfte Sicherung an und nennt, welcher Stand
wiederhergestellt wird (Szenario, Kartenrevision, Uhrzeit, Tick, Speicherzeit).
