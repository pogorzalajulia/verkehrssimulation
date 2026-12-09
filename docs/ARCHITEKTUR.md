# Architektur (Stand S17)

## 1 Schichten und Paketabhängigkeiten

```
common  ◄── map ◄── routing ◄── vehicle ◄── traffic ◄── simulation ◄── ui.controller ◄── ui.view ◄── app
   ▲         ▲         ▲            ▲            ▲            │  ▲
   │         └─────────┴── events ◄─┼────────────┼────────────┘  │
   └──────────── environment ◄──────┴────────────┴── statistics ◄┘
```

`storage` (JSON-Lesen und -Schreiben, Karten-, Zustands- und Ergebnisdateien, sicheres Ersetzen; ab S14) hängt von
`simulation`, `statistics`, `map` und den Fachdaten ab, nie umgekehrt; der Kern kennt keine Dateien. `storage.json` ist
eine kleine, eigenständige JSON-Schicht ohne Fachbezug. `ui.view` nutzt `storage` über das Menü „Datei“.
`experiment` (Versuche, vorbereitete Vergleichsstarts, automatischer Vergleich; ab S15) hängt von `simulation`,
`statistics` und `map` ab; die Oberfläche (Menü „Auswertung“) und `app.Main --compare` nutzen es.
`editor` (Kartenentwurf, Kurvengeometrie, Bedienzustand des Editors, Stadtgenerator; ab S13) hängt von `map`, `routing`
und `common` ab und kennt die Simulation nicht; die Übernahme prüft und vollzieht `simulation/MapChange` bzw.
`Simulation#applyMapChange`. `transit` (Fahrgastwechsel, Fahrplan, Fahrten; ab S12) hängt von `map` und `routing` ab, `walking` (Personen,
Gehwegsuche, Fußgängerampel) nur von `map`; beide bindet der Kern über `TransitService` bzw. `WalkingService` ein.
`environment` (Wetter, Wettermodi, Tageslicht) hängt nur von `common` ab; `events` (Ereignisse, Wirkungen,
Aufgabenplan, Zufallsunfall) von `map`, `routing` (Schnittstelle `RoadAvailability`) und `environment`. Der
Simulationskern bindet beide über `IncidentEngine` ein.

* **Modell** (`map`, `vehicle`, `routing`, `traffic`, `simulation`, `statistics`) importiert kein
  `javax.swing`/`java.awt` und ist vollständig ohne Fenster testbar.
* `map` kennt keine Fahrzeugtypen, nur Zulassungsklassen (`AccessClass`). `routing` kennt nur ein
  `TravelerProfile` (Zulassung, Typhöchstgeschwindigkeit, Tempolimit-Schalter). So entsteht keine
  zirkuläre Paketabhängigkeit zwischen Karte, Routing und Fahrzeug.
* **Steuerung** (`ui.controller.SimulationController`) besitzt den Simulationsthread und übersetzt
  Bedienung in Befehle (Start, Pause, Einzelschritt, Tempo, Szenario).
* **Ansicht** (`ui.view`) liest ausschließlich unveränderliche `SimulationSnapshot`s.

## 2 Datenfluss und Threads

```
Swing-EDT ──(Befehl / start / pause / stepOnce)──► SimulationController
                                                     │ einziger Schreiber, Thread „simulation“
                                                     ▼
                                       Simulation.step()  ── ein Tick [t, t+1)
                                                     │ veröffentlicht (volatile)
                                                     ▼
Swing-Timer 33 ms ◄──────────── SimulationSnapshot (unveränderlich)
     └► SimulationView.update(snapshot, Interpolationsanteil) → repaint
```

* **Ein Schreibpfad:** Nur `Simulation.step()` verändert Modellzustand. Befehle anderer Threads
  landen in einer thread-sicheren Warteschlange und werden zu Beginn des nächsten Ticks in
  Reihenfolge (Zieltick, Sequenznummer) angewendet → reproduzierbar, in welchem Tick eine Eingabe wirkt.
* **Zwei Takte:** Simulationszeit in ganzen Sekunden mit Subschritten (Standard 10 × 0,1 s);
  Darstellung mit 30 Bildern/s. Der Takt fordert `verstrichene Echtzeit × Tempo` Ticks an.
  „Genauigkeit“ holt alles nach (Lauf darf langsamer werden), „Darstellung bevorzugen“ höchstens
  5 Ticks je Aufruf und zählt verworfene Anforderungen. Pausieren sammelt keine Zeit an.
* **Interpolation:** Jeder Snapshot enthält je Fahrzeug Front- und Heckpunkt zu Tickbeginn und nach
  jedem Subschritt. Die Ansicht interpoliert nur zwischen diesen konsistenten Lagen entlang des
  befahrenen Weges – keine Abkürzung über Kreuzungsecken, kein Einfluss auf das Modell.

## 3 Netzmodell

* **Knoten** (`Intersection`) und **gerichtete Kanten** (`Road`); Gegenverkehr = zwei Kanten mit
  eigener ID (`W-K`, `K-W`). Länge aus der Geometrie (Mittellinie Knotenmitte → Knotenmitte).
* **Spuren** (`Lane`): Index 0 rechts in Fahrtrichtung (Rechtsverkehr, x nach Osten, y nach Süden).
  Spurgeometrie beginnt hinter der Kreuzungsfläche und endet an der Haltelinie.
* **Fahrbeziehungen** (`Movement`): Bézierkurve über die Kreuzungsfläche von Eingangs- zu
  Ausgangsspur. Konflikte werden beim Bau geometrisch bestimmt (Schnitt oder Zusammenführung).
  Kurvengeschwindigkeit aus `v = √(a_quer · r)` mit a_quer = 2 m/s² (Modellannahme).
* Ein Teilnehmer befindet sich mit der Front immer auf genau einem `PathSegment` (Spur oder
  Fahrbeziehung); das Heck kann über den „Trail“ noch frühere Stücke belegen.

## 4 Ablauf eines Ticks (`Simulation.step`)

1. fällige Befehle anwenden, 1a. **Ereignisse und Wetter** (`IncidentEngine.beginTick`, ab S10): Wetter auswerten →
   geplante Ereignisse aktivieren → Endtermine → Aufgaben fortschreiben, erledigte Stellen räumen → zusätzliche
   Nachfrage → bei t = 60, 120, … Zufallsversuche je Straßenrichtung → Routen mit Sperrung prüfen,
   1a'. **Einsatzbetrieb** (`EmergencyService.beginTick`, ab S11): Disposition → Ausrücken → Rückfahrt von freigegebenen
   Stellen → Anfahrten bei Sperrlage prüfen → Ampelanforderungen setzen → Platzmachen planen (Horn/Sicht),
   1a''. **Linienbetrieb** (`TransitService.beginTick`, ab S12): Fahrten bis 30 min im Voraus anlegen → Zulauf an den
   Haltestellen → je Linienfahrzeug Abfahrt vom Halt, Linienunterbrechung, Einstieg und Abfahrt am Endpunkt;
   **Fußverkehr** (`WalkingService.beginTick`): wartende Starts, neue Wege nach dem Aufenthalt, Fußgängerampeln,
   1b. Signale auswerten, 2. fällige Abfahrten einfädeln (nur bei freier Einfahrt),
3. für jeden Subschritt: Belegung aus dem Vorzustand → Spurwechsel entscheiden (`LaneChangeController`,
   Schiedsrichter) und begonnene Wechsel in die Belegung übernehmen → Einfahrten in Kreuzungen freigeben →
   Absichten aller Fahrzeuge (`DrivingController`) → Bewegung übernehmen inkl. Kantenwechsel mit
   Restbewegung → zum Stehen gekommene Unfall-/Pannenfahrzeuge außer Betrieb setzen → **Ankunft von
   Einsatzfahrzeugen** am Anfahrtspunkt → **Halt an der Haltestelle** erkennen und Fahrgastwechsel (S12) →
   Ankünfte, Freigaben lösen, **Querlagen** fortschreiben
   (Gasse, Rand, Rückkehr; ab S11) → **Personen bewegen** und Übergänge betreten (mit der Belegung nach der
   Fahrzeugbewegung, S12) → **Kontakterkennung** (Überlappung = Kollision, ab S10) → Langsamfahrzeiten fortschreiben
   (`CongestionDetector.accumulate`) → Lagen für die Ansicht merken,
4. Uhr auf t + 1, Staus je Straße auswerten (`evaluate`), betroffene Routen prüfen (`RerouteEvaluator`),
   Snapshot veröffentlichen.

## 4a Fahrten, Flotte und Parken (M4)

```
FleetConfig ─► FleetComposer (Mischung 5.2.1, Standorte, Strom 1)
                       │ Fahrzeuge mit Heimat/Arbeit
                       ▼
DayProfile ─► TripGenerator (Strom 2, Erreichbarkeit geprüft) ─► TripSchedule
                                                    manuelle Ziele ─┘ (getrennte Warteschlange)
TripSchedule.next(v) ─► Simulation.prepare: Route + ParkingManager.tryReserve
                         └─ voll → Ersatzparkplatz ≤ 300 m (Restfahrzeit, ID) oder Warten vor dem Ziel
                       ─► tryDepart (Einfahrt frei?) ─► Fahrt ─► checkArrival: Einparken (belegt) oder Warten
```

* `TripSchedule.Entry` trägt Planung (Ziel, Planzeit, Mindestaufenthalt, manuell) und Fortschritt
  (Anforderung, Abfahrt, Ankunft, tatsächlicher Parkplatz). Abgeschlossene, nicht angetretene und
  abgebrochene Fahrten sind getrennte Status.
* `ParkingManager` führt je begrenztem Ort die Nutzer als *reserviert* oder *belegt*; die Bilanz
  `frei + reserviert + belegt = Kapazität` wird in den Tests in jedem Tick geprüft.
* `SandboxCommands` (Records als `SimulationCommand`) prüfen ihre Vorbedingungen erst im Simulationsthread.

## 4b Kreuzungen und Signale (S07)

* `SignalController` wird je Ampelknoten **einmal je Sekunde** an der Tickgrenze ausgewertet
  (`Simulation.updateSignals`). `FixedSignalController` berechnet die Stufe aus der ganzzahligen Zeit im
  Umlauf (Grün → Gelb 3 s → Alles-Rot 2 s → nächste Phase).
* Endet Grün, nimmt der Kern Freigaben zurück, deren Fahrzeuge noch vor der Linie stehen und mit Reaktionsweg
  und Betriebsbremse anhalten können. Alle übrigen räumen die Kreuzung; die belegte Konfliktfläche sperrt
  widersprüchliche Einfahrten, bis sie geräumt ist.
* `PriorityTrafficRules.evaluate` prüft nacheinander Signal → Stoppschild → Konfliktfläche → Vorfahrt →
  Anschlussraum. Für die Vorfahrt liefert der Kern über `SpaceProbe.firstApproacher` das vorderste Fahrzeug
  jeder Zufahrtsspur aus dem gemeinsamen Vorzustand.
* `IntersectionLayout` bestimmt Vorfahrtsachse, „von rechts“ und „Gegenverkehr“ aus den Fahrtrichtungen.
* Ein vollständiger Wartezyklus wird in `Simulation.resolveWaitingCycles` nach ältester Anforderung aufgelöst.

## 4c Stau, Fahrzeitschätzung, Umleitung und Spurwechsel (S08)

```
Subschritt:  Belegung ─► CongestionDetector.accumulate (je Fahrzeug: ununterbrochen < 5 km/h auf derselben Straße)
Tickende:    CongestionDetector.evaluate ─► Gruppen (Lücke ≤ 12 m) ─► Stau ab 3 × 30 s ─► Protokoll, Snapshot
                     │ aktiver Stau
                     ▼
             je Fahrzeug, dessen Route hinter dem Verzweigungspunkt durch die Staustraße führt
             (beim Eintritt einmal, danach nur bei Warteschlange +3):
             RerouteEvaluator.evaluate(Route ab Verzweigungsstraße, gemeinsamer Rest)
                 ├─ alter Rest  = Σ Übergang + Straße   (LiveTravelTimeEstimator)
                 ├─ neuer Rest  = Dijkstra planFromRoad − Verzweigungsstraße
                 └─ RerouteDecision.decide(alt, neu, Schwelle) ─► Vehicle.replaceRoute + RerouteRecord
```

* `LiveTravelTimeEstimator` = Freifahrt + 2 s je wartendem Fahrzeug (Straße) + Zeit bis Grün (Übergang).
  Die Verkehrslage liefert der Kern über das Interface `TrafficState` (eingefroren für eine Suche);
  Tests geben sie frei vor. Derselbe Schätzer plant auch bei der Abfahrt.
* `SignalController.secondsUntilGreen` ist der Signalanteil: die feste Steuerung rechnet aus dem Umlauf,
  die Voreinstellung liefert 20 s (adaptive Steuerung ab S09 mit dem Mittel der letzten Rotzeiten).
* Spurwechsel: Absichten aller Fahrzeuge aus demselben Vorzustand, je eine Lückenprüfung, dann
  `LaneChangeArbiter` (notwendig vor freiwillig, ältere Anforderung, kleinere ID). Während der 2 s gehört
  die Front zur Zielspur, auf der Ausgangsspur steht ein zusätzliches Belegungsintervall
  (`OccupancyIndex.Occupant.laneChangeGhost`) – Folgen, Einfahrten und Stauerkennung sehen es ohne Sonderfall.

## 4d Sensoren, adaptive Ampeln und Anlagenbetrieb (S09)

```
Subschritt:   SensorNetwork.observeSubStep  (Schleife: Front überquert die vordere Feldkante → Impuls)
Tickbeginn:   Simulation.approachObservations ─► SensorNetwork.measure ─► MeasurementSet (je Knoten, unveränderlich)
                                                     │  Readings je Sensor (gesund/„unbekannt“), PhaseDemand Q/A je Phase
                                                     ▼
              SignalPlant.observe(Messsatz, Fläche frei?) ─► SignalPlant.update(t)
                  ├─ Betrieb NORMAL: aktives Programm  FixedSignalController | AdaptiveSignalController
                  │     Moduswechsel/Ersatzprogramm nur an phaseBoundaryAt(t) (Gelb 3 s + Alles-Rot 2 s abgelaufen)
                  ├─ FAILED_CLEARING → FAILED (dunkel, Vorfahrtsschilder) → RESTARTING (3 s Gelb, Alles-Rot bis frei)
                  └─ Ereignisse (Moduswechsel, Sensorausfall, Ampelausfall …) ─► Protokoll, Kennzahlen
```

* `SignalPlant` ist nach außen ein gewöhnlicher `SignalController`; Regeln, Fahrzeitschätzung und Anzeige
  bleiben unverändert. Neu ist nur `holdsEntries()`: während des Räumens nach einem Ausfall wartet jede Einfahrt.
* `AdaptiveSignalController` bewertet je Phase `2·Q + A + min(W,120)/15`; beim Grünende wird die nächste Phase
  vorgemerkt. Während fest geschaltet wird, führt er die Anforderungen weiter (`trackRequests`).
* `Diagnostics` (Modus, Betrieb, Begründung, Nachfrage, Sensorwerte, Einschränkung) gelangt über den Snapshot
  in Detailansicht und Karte.

## 4e Ereignisse, Wetter, Kollisionen und Sperrungen (S10)

```
PlannedEvent (Szenario) ─┐   Sandbox-Befehl ─┐   RandomAccidentModel (Strom 5) ─┐   Kontakt (Belegung) ─┐
                         ▼                   ▼                                  ▼                       ▼
                    IncidentEngine ── open/restrict/end ──► EventManager ── je Spur: LaneRestriction[] (Sperre | Limit)
                         │                                      │  implements RoadAvailability
                         │ Unfall/Panne: requestStop → Stillstand → außer Betrieb → Sperrfläche → TaskPlan
                         ▼                                      ▼
     OccupancyIndex (Sperrflächen, Auflagen)        DijkstraRoutePlanner (gesperrte Straßen/Übergänge ausgeschlossen)
     DrivingController (Hindernis, Limit, Sicht)    LiveTravelTimeEstimator (Wetterfaktor, Auflagenzuschlag)
     LaneChangeController (Vorbeifahrt)             IncidentEngine.checkClosures (Umleiten | Warten, 15 s)
```

* **Ereignis** (`TrafficEvent`): stabile ID `E1, E2, …`, Typ, Ursache (Szenario, manuell, Zufallsereignis,
  Kollision), Schwere, Ort, Start, geplantes Ende, Ende-Bedingung, Zustand, Fahrzeuge, Wirkungen, Aufgabenplan.
* **Kombination** im `EventManager`: gesperrt, solange irgendein Grund sperrt (Vereinigung); kleinstes Limit gilt
  (Minimum); das Ende eines Ereignisses entfernt genau dessen Intervalle. Beides ist kommutativ – das Ergebnis
  hängt nicht von der Einfügereihenfolge ab (Tests mit vertauschter Reihenfolge).
* **Befahrbarkeit** (`RoadAvailability`): Straße gesperrt, wenn an einer Stelle jede zugelassene Spur gesperrt ist
  (geprüft an den Anfängen der Sperrintervalle); Fahrbeziehung gesperrt, wenn ihre Ausgangsspur vor der Linie
  oder ihre Zielspur hinter dem Knoten (je 30 m) gesperrt ist.
* **Unfall/Panne:** Haltewunsch → Bremsen bis zum Stillstand → `VehicleState.OUT_OF_SERVICE` (belegt weiter seine
  Fläche) → Sperrfläche je nach Schwere → `TaskPlan` (Absichern 45 s → Versorgen 90 s ∥ Bergen 120 s → Räumen 60 s);
  nach der letzten Aufgabe Überführung an einen Stellplatz und Ende genau dieser Sperrgründe.
* **Kollision:** Überlappung zweier Belegungsintervalle auf demselben Stück nach einem Subschritt; Schlüssel
  `CollisionKey` (kleinere ID, größere ID, Kontaktbeginn), Paar ohne Zeit für wiederholte Erkennungen;
  Schwere aus |Δv| der Geschwindigkeitsvektoren zu Beginn des Subschritts.
* **Wetter** (`WeatherController`): manuell, Zufall (alle 900 s, p = 0,30, Strom 4) oder Plan; wirkt über
  `DrivingController` (Zieltempo, Bremsen, Sicht), die Sensoren (Nebel), den Fahrzeitschätzer und den
  Zufallsunfall. `Daylight` liefert die Helligkeit nur für die Darstellung (`EnvironmentOverlay`).

## 4f Einsätze, Ampelpriorität und Rettungsgasse (S11)

```
IncidentEngine ── Sperrfläche eingerichtet ──► EmergencyService.alarm ──► Mission (Chronik, Zuteilungen, offene Gründe)
                                                    │ DispatchPolicy (Schwere, Eingang, ID │ kürzeste Anfahrt, ID)
                                                    ▼ DijkstraRoutePlanner.planToRoad (Zielstraße trotz Sperrung)
 Wache (PARKED, FREE) ─ ASSIGNED ─ Ausrücken ─► EN_ROUTE (Blaulicht/Horn) ─ ≤ 15 m bzw. behindert ─► ON_SCENE
        ▲                                         │ SignalPlant.setPriorityRequests (Radar/Kamera/Schleife)     │ TaskPlan.markPresent
        └── FREE ◄── an der Wache ◄── RETURNING ◄─┘ (Rückweg, ggf. Wendepunkt)  ◄── Freigabe nach letzter Aufgabe
                                                                       Abschlepper: Fahrzeuge TOWED → Betriebshof
Platzmachen: planYielding (Weg des Einsatzfahrzeugs, Horn ≤ 300 m | Sicht) → Vehicle.yieldTo(Querlage)
             DrivingController (Betriebsbremse, Gasse) · EmergencyPassing (Lücke, Hindernis, Seitwärtsbewegung)
```

* **Querlage** (`Vehicle.lateralOffsetM`): Abstand zur Spurmitte, positiv nach rechts; wirkt nur auf Darstellung,
  Lückenwahl und Kontaktprüfung, die Längsbewegung bleibt spurgebunden. `EmergencyGeometry` legt die Ausweichlagen
  fest (linke Spur nach links, übrige nach rechts, rechte Spur bis in den Seitenraum der Straßenklasse),
  `EmergencyPassing` rechnet in Straßenkoordinaten über alle Spuren einer Richtung.
* **Vorrang am Knoten:** Anfrage des Einsatzfahrzeugs mit `ignoreYield` und erfülltem Stoppschild-Halt; Rot,
  Konfliktfläche und Platz hinter dem Knoten gelten weiter. `EmergencyService.junctionBlock` hält andere
  Fahrzeuge aus kreuzenden Fahrbeziehungen heraus.
* **Ampelpriorität:** eigener Eingang `SignalPlant.setPriorityRequests`; Festzeit zieht an der nächsten
  Auswahlstelle vor (`FixedSignalController.startingAt`), adaptiv nach Mindestgrün (`setPriority`). Anforderung
  (`PRIORITY_REQUEST`) und Entscheidung (`PRIORITY`) sind eigene Signalereignisse.

## 4g Linienbetrieb, Rad- und Fußverkehr (S12)

```
Karte: Stop (Straße, Position) · TransitLine (Endpunkt, Straßenfolge, Halte, Takt) · Crossing (Gehweg × Spuren) · Radanschluss
          │ TransitValidation (Reihenfolge, Verbindung, Zulassung; Gehweg über Fahrbahn nur markiert)
          ▼
TransitService ── Timetable.plan (Fahrzeit × 1,3 + 12 s/Knoten + Sollhaltezeit) ── TransitTrip (Soll/Ist je Halt)
   │ Umlauf k mod n, Einstieg am Endpunkt, Simulation.departDirect(feste Linie)
   │ StopPoints.next → Haltepunkt im DrivingController (wie eine Haltelinie)
   └ afterSubStep: Halt erkannt → PassengerExchange (aus, ein bis Kapazität, Haltezeit) → Abfahrt ≥ Sollzeit
WalkingService ── FootRouter (Dijkstra nur Gehwege) ── Pedestrian (1,4 m/s) ── CrossingSignal je Fußgängerampel
   └ StopPoints.next → Haltelinie 1 m vor dem Übergang (Zebrastreifen: Vorrang; Ampel: Gelb/Rot/Räumen)
DijkstraRoutePlanner (Fahrrad): Stufe 1 nur Radwege → Stufe 2 Mischnetz, Fahrbahn × 1,15, Route.note + physische Zeit
```

* **Haltepunkte** (`StopPoints`): ortsfeste Halte auf einer Spur, die nicht aus der Belegung stammen. Der
  `DrivingController` fragt sie im Hindernisdurchlauf ab (vor Sperrflächen und Vordermann, wenn näher) und hält
  wie an einer Haltelinie. `StopPoints.both` verbindet Linien- und Fußverkehr.
* **Zählen statt Einzelwege:** Fahrgäste sind Zahlen je Linie und Halt; die Summenbedingungen (Zulauf = Wartende +
  Eingestiegene, Eingestiegene = Ausgestiegene + an Bord) prüft `LineView.balanced`.
* **Fußgänger** belegen keine Fahrspur; die Querungsfläche wird über die gekreuzten Spurpositionen ± halbe
  Gehwegbreite mit der Fahrzeugbelegung abgeglichen. Gehwegknoten haben Radius 0 und erzeugen keine Kreuzungsfläche.

## 4h Karteneditor, Kartenänderung und Stadtgenerator (S13)

```
RoadNetwork.Source ──► MapDraft (Revision r) ── jede Bearbeitung ──► Builder.from(…, r+1).build()   (Prüfpfad wie Laden)
   ▲                     │ Knoten · Gerade/Kurve (CurveGeometry) · Spuren · Regelung · Ziel · Löschen (+ abhängige)
   │                     ▼
CityGenerator ──► Source ──► Builder.from ──► Erreichbarkeitsprüfung (Pkw, Rad, Einsatz) ──► ggf. nächster Versuch
                         │
EditSession (Werkzeug, angefangene Verbindung) ◄── Klicks aus SimulationView / EditorPanel
                         ▼
SimulationController.previewMapChange ──► MapChange.analyze  (nur lesen: entfernte Fahrzeuge, neue Routen, Linien,
                                                              Einsätze, Ereignisse, Ampeln, Hindernisse)
SimulationController.applyMapChange   ──► Simulation.applyMapChange (Simulationsthread, nur in Pause):
   Fahrzeuge auf entfallender Geometrie entfernen → Netz tauschen → Ampeln/Messstellen, Regeln, Wegweiser,
   Parken, Ereignisse, Einsätze, Linien, Fußverkehr umstellen → Positionen übertragen, Routen ersetzen → Schnappschuss
```

* **Ein Prüfpfad:** Das Netz merkt sich seine Bauangaben (`RoadNetwork.Source`). Editor, Generator und das Laden in S14
  bauen über `Builder.from`; ein Entwurf ist deshalb genau dann gültig, wenn er auch geladen werden könnte.
* **Vorschau ohne Wirkung:** `MapChange.analyze` verändert nichts; „Abbrechen“ im Dialog lässt Karte, Fahrzeuge und
  Reservierungen unverändert (Test mit Zustands-Fingerabdruck).
* **Transaktion an der Schrittgrenze:** Die Übernahme läuft auf dem Simulationsthread zwischen zwei Ticks; während eines
  Laufs weist die Steuerung sie zurück. Ein Entwurf für eine ältere Revision wird abgewiesen.

## 4i Speicherung, Wiederanlauf und Ergebnisse (S14)

```
Speichern (Simulationsthread, an der nächsten Tickgrenze)          Laden (Hintergrund, aktiver Lauf unberührt)
  StateCodec.capture(sim)                                            Datei ─► JsonParser (UTF-8, Syntax, Position)
    ├─ summary, scenario (Szenario + eingebettete Karte)                    ─► FileKind.check (kind, schemaVersion)
    ├─ journal (Befehle mit Tick/Nummer, Kartenänderungen)                  ─► StateCodec.read (Format, Verweise, Karten)
    ├─ pendingCommands, nextCommandSequence                                 ─► Journal.replay (frischer Lauf bis Tick t)
    └─ state = StateCapture (Abbild)                                        ─► Abbild vergleichen (erste Abweichung mit Pfad)
  ─► JsonWriter ─► SafeFileWriter                                           ─► SimulationController.adopt (pausiert)
       temporäre Datei ─► erneut lesen und prüfen (Stand: nachrechnen)
       ─► gültiges Original ─► *.sicherung.json ─► atomarer Austausch (sonst Abbruch)
```

* **Ein Lauf ist durch Szenario + Eingaben bestimmt.** Der Kern ist deterministisch (fünf Zufallsströme mit Zähler,
  stabile Gleichstände, sortierte Zuordnungen). `Simulation` führt deshalb ein Journal der angewendeten Befehle und
  Kartenänderungen; `Journal.replay` erzeugt daraus bitgenau denselben Zustand – einschließlich aller inneren Zähler,
  die keine Datei beschreiben müsste. Das gespeicherte Abbild (`StateCapture`) ist die Gegenprobe.
* **Lesen in drei Stufen:** Syntax (Zeile/Spalte), Format (Pfad, unbekannte Felder, Typen, Bereiche), Inhalt
  (Verweise, Kartenprüfung über `RoadNetwork.Builder.from`). Fachdaten (Records) werden über `RecordMapper` gelesen,
  sodass ihre Konstruktoren dieselben Prüfungen ausführen wie im Programm.
* **Ergebnisse:** `Simulation` zeichnet je Sekunde eine `TimeSeries` und je Fahrt einen `TripRecord` auf;
  `RunMeasurement` bildet daraus für ein Fenster ein `RunResult` (Kennzahlen mit Einheit, Definition und Stichprobe);
  `ResultDialog` zeigt es an, ohne zu simulieren.

## 4j Messung, Vergleich und Versuche (S15)

```
Simulation (je Subschritt/Sekunde)              RunMeasurement (Fenster [from, to))          Comparison
  MeasurementLog                                  Kennzahlen mit Einheit, Fallzahl,           Pair(fest, adaptiv)
    Durchfahrten beim Räumen (Zufahrt, Wartezeit)   Definition                                  geprüft: Fingerabdruck,
    Straßeneinfahrten (Front erreicht Straße)     Details je Knoten/Straße, Unfälle,             Startwert, Fenster,
    Grün-/Ruhestufen je Anlage                      Einsätze, Linien, Staus, Umleitungen,        Steuerung
    Rückstau je Zufahrt (Sekundenende)              Platzmachen                                Differenz adaptiv − fest,
    Zufallsversuche, Platzmachen                  Stichproben (Einzelfahrten)                  Prozent, Hinweis
  TimeSeries (+ Strecke, aktive Zeit)             Zeitreihen des Fensters                     Summary über Startwerte
  EmergencyService / TransitService
    Ankünfte, Linienfahrten

experiment: Experiment ─► ComparisonScenarios.build(versuch, startwert, modus) ─► Scenario (Fahrtenplan, Fenster)
            ComparisonRunner.pair/compare ─► zwei unabhängige Läufe ─► RunMeasurement ─► Comparison ─► ResultCodec
```

* **Messen im Kern, Auswerten danach:** Der Kern protokolliert nur Rohereignisse mit Zeitstempel. Jede Kennzahl
  entsteht erst in `RunMeasurement` für ein frei wählbares Fenster. Dieselben Rohdaten liefern so laufende Anzeige,
  Ergebnisdatei und Vergleich, und eine Regel lässt sich ändern, ohne den Ablauf anzufassen.
* **Vorbereiteter Start statt Zustandskopie:** Ein Vergleichsstart ist ein `Scenario` mit Fahrtenplan und
  Messfenster. Zwei Läufe daraus sind unabhängige, gleiche Kopien; `Scenario.startFingerprint()` macht die Gleichheit in
  jeder Datei sichtbar. Zufallsunfälle nutzen vorbereitete Versuchswerte (`AccidentDraws.PREPARED`), damit ein
  anderer Verkehrsverlauf die Werte nicht verschiebt.
* **Manuell = automatisch:** Der manuelle Weg (Menü „Auswertung“) lädt dasselbe Szenario in den Controller und rechnet
  mit `fastForwardTo` bis zum Messende; `captureScenarioResult` misst mit demselben Fenster. Ein Test belegt, dass
  beide Wege dieselbe Datei ergeben.

## 4k Fehlverhalten, Haltentscheidungen und Selbstprüfung der Doku (S16)

```
DrivingProfile (id) ─► violation(): NONE | FOLLOWING | SPEEDING | RED_LIGHT
  SPEEDING:  DrivingController.segmentSpeedCap × 1,2 (höchstens Typgrenze)
             Simulation.detectSpeeding ─► SpeedTrack je Fahrzeug/Straße ─► beim Verlassen: Höchstwert protokollieren
  RED_LIGHT: Simulation.request ─► EntryRequest(ignoreRed = true)
             noteRedIntent (Warnung, einmal je Fahrbeziehung) ─► PriorityTrafficRules: nur die Signalprüfung entfällt
             ─► Freigabe ─► settleRedIntent: „fährt bei Rot ein“ (Verstoß) oder „ohne Verstoß, erst bei Grün“
             Gelb-Rücknahme überspringt Rotfahrer
MeasurementLog.Violation ─► Stats (speedingViolations, redLightViolations, redLightIntentions), RunMeasurement „violations“
```

* **Verstoß nur, wo er keine Kollision erzwingt:** „missachtet Rot“ übergeht ausschließlich die Signalfarbe. Konflikt-,
  Vorfahrts- und Ausfahrtsprüfung bleiben, ebenso `holdsEntries` beim Ampelausfall. Ein Rotfahrer wartet deshalb,
  solange die Konfliktfläche belegt ist (Grund im Detail „Kreuzung A3: V…“).
* **Verbindliche Limitvorausschau:** `DrivingController` berechnet für jedes kommende Stück mit niedrigerem Limit die
  nötige Verzögerung `(v² − v_lim²) / (2 · Abstand)` und begrenzt die Beschleunigung darauf (höchstens Betriebsbremse).
  Vorher war das Limit nur ein Zielwert des Folgemodells.
* **Haltentscheidung am Übergang:** `WalkingService.decidesToStop` hält beim ersten Mal nur, wer mit Betriebsbremse
  samt einem Subschritt Weg vor der Linie steht. Wer schon für denselben Übergang bremst, bleibt bei der milderen Regel,
  damit ein fast stehendes Fahrzeug nicht wieder anfährt. Fußgänger betreten den Übergang nach derselben Regel.
* **Lastmodus als reine Funktion:** `SimulationController.executableTicks(due, mode)` entscheidet, wie viele fällige
  Ticks gerechnet werden. „Genauigkeit“ rechnet alle, „Darstellung bevorzugen“ höchstens fünf je Aufruf.
* **Doku als Prüfling:** Die Testgruppe `dokumentation` (`tests/DocumentationTest`) liest `docs/` über dem Build-Ordner
  und vergleicht mechanisch:
  - Importe (nur Standardbibliothek) und MVC-Grenzen;
  - Interviewwerte im Code;
  - die Vollständigkeitstabelle (jeder Verweis zeigt auf einen vorhandenen Test oder eine Datei);
  - das Dateiformat (jeder Befehl genannt);
  - Versuchsplan, Ergebnisdateien und Code (Fingerabdruck je Startwert, Hauptachse 42 neu gerechnet);
  - den Teststand in `FORTSCHRITT.md`.
* **Vorführung im Testordner:** `ui/view/Vorfuehrung` bedient das echte Fenster (Robot, Bildschirmfotos) für die
  Schlussprüfung. Das Programm gehört nicht zu `AllTests`, weil es eine Anzeige braucht.

## 5 Austauschbare Verhaltensweisen (Interfaces)

| Schnittstelle | Implementierung(en) | warum austauschbar |
|---|---|---|
| `CarFollowingModel` | `IntelligentDriverModel` | Fahrzeugfolge als Strategie; weitere Modelle (z. B. Gipps) passen an dieselbe Situation |
| `RoutePlanner` | `DijkstraRoutePlanner` | Suche unabhängig von Kostenmodell und Simulation |
| `TravelTimeEstimator` | `FreeFlowTravelTimeEstimator`, `LiveTravelTimeEstimator` (S08) | Suche und Umleitungsbewertung kennen nur Straßen- und Übergangszeiten; Sperren/Wetter ergänzen ab S10 |
| `LiveTravelTimeEstimator.TrafficState` | Verkehrslage des Kerns, `FREE_FLOW`, Prüfstände in Tests | Datenerfassung vom Kostenmodell entkoppelt |
| `TrafficRules` | `BasicTrafficRules` (Konfliktfläche + Anschlussraum), `PriorityTrafficRules` (S07) | weitere Regelwerke (z. B. Einsatzpriorität) an derselben Schnittstelle |
| `SignalController` | `FixedSignalController` (S07), `AdaptiveSignalController`, `SignalPlant` (S09) | Kern, Regeln und Fahrzeitschätzung fragen nur `colorOf`, `status`, `secondsUntilGreen` und `holdsEntries` |
| `SimulationCommand` | `SandboxCommands` (u. a. `AssignDestination`, `AddVehicle`, `AddVehicleWithProfile`, `RemoveVehicle`, Ereignis- und Wetterbefehle), Lambdas | jede Bedienung wirkt einheitlich an der Tickgrenze |
| `TripGenerator.Reachability` | Routenprüfung des Kerns | Generator plant nur erreichbare Fahrten, ohne das Routing zu kennen |
| `PathSegment` (sealed) | `Lane`, `Movement` | Bewegung, Belegung und Zeichnung behandeln beide gleich |
| `StopPoints` (S12) | `TransitService` (Haltestellen), `WalkingService` (Übergänge), `StopPoints.both`, `NONE` | weitere ortsfeste Halte (z. B. Schranken) ohne Änderung am Fahrverhalten |

## 6 Codebeispiele für den Essay (Vorschlag)

**Ausgearbeitet in S17:** Die beiden vom Auftrag verlangten Beispiele 1 und 2 stehen mit Codeauszügen, festen Szenen
aus dem Hauptversuch (Startwert 42), Eingangsdaten, Zustandswechsel und Modellgrenzen in `docs/CODEBEISPIELE.md`. Der Test
`codebeispiele` prüft die Szenen, der Test `dokumentation` die Auszüge. Die Liste unten bleibt als Auswahl für weitere
Beispiele.

1. **Entscheidung eines Pkw vor einer Haltelinie:**
   `src/main/java/de/verkehrssimulation/simulation/DrivingController.java` – Methode `decide`
   (Hindernissuche entlang des Weges, Haltelinie ohne Freigabe, IDM, harte Sicherheitsgrenze).
   Test: `SimulationTest` „Ohne Freigabe hält das Fahrzeug an der Haltelinie …“.
   Szene: Einstiegskarte, Fahrzeug an Kreuzung K anklicken, Grund „Kreuzungsfläche belegt“.
2. **Auswahl der nächsten adaptiven Signalphase:** `traffic/AdaptiveSignalController.java` – Methoden
   `decideDuringGreen`, `chooseNext`, `rank`, `oldestOverdue`; Tests `AdaptiveSignalTest` „Fairness … (drei Phasen)“
   und `AdaptiveSimulationTest` „Nebenrichtung erhält unter anhaltender Hauptnachfrage …“. Szene: Szenario
   „Lehrlauf, Ampeln adaptiv (A4 fest)“, Kreuzung A3 anklicken (Begründung, Q/A/W, Rang, Sensoren).
3. **Stauumleitung:** `routing/RerouteEvaluator.java` (Restfahrzeit ab demselben Verzweigungspunkt) mit
   `routing/RerouteDecision.java`; Test `RerouteTest` „Prüfszenario …“ (189/190 s gegen 145 s), Szene:
   Szenario „Stau und Umleitung (M5)“, bei 10× nach etwa 15 s einen Pendler auf der Zufahrt anklicken.
4. **Spurwechselkonflikt:** `simulation/LaneChangeController.java` (`decide`, `check`) und
   `traffic/LaneChangeArbiter.java`; Test `TrafficFlowTest` „Spurwechselkonflikt …“.
5. **Überlagerte Sperren:** `events/EventManager.java` (`restrict`, `end`, `blockedAt`, `speedLimitAt`, `roadUsable`);
   Tests `EventSystemTest` „Ende einer Baustelle hebt die überlagerte Unfallsperre nicht auf – in beiden
   Einfügereihenfolgen“ und `IncidentSimulationTest` „S10-Abnahme: Ende der Baustelle …“.
6. **Von der Überlappung zum Unfall:** `simulation/Simulation.java` `detectOverlaps` und
   `simulation/IncidentEngine.java` `contact`, `establishIfReady`, `progressIncidents`; Szene: Szenario
   „Fehlerszenario – Kollision und Zufallsunfall (S10)“, nach etwa 30 s V2 anklicken.
7. **Disposition und Rettungsgasse:** `simulation/EmergencyService.java` (`dispatch`, `afterSubStep`, `release`,
   `planYielding`) mit `events/DispatchPolicy.java` und `simulation/EmergencyPassing.java` (`laneTarget`,
   `currentObstacle`); Tests `EmergencySimulationTest` „S11-Abnahme: schwerer Unfall …“ und „… fehlender
   Rettungswagen …“. Szene: Szenario „Einsatzstrecke … (S11)“, bei t ≈ 110 s V23 anklicken.
8. **Fahrgastwechsel und Fahrplan:** `transit/PassengerExchange.java` (`exchange`, `dwellSeconds`),
   `transit/Timetable.java` (`plan`) und `simulation/TransitService.java` (`operate`, `afterSubStep`, `next`); Tests
   `TransitTest` „Fahrgastwechsel: 56/60 …“ und „Voller Bus lässt Fahrgäste … zurück“. Szene: Szenario „Referenzstadt –
   Bus, Straßenbahn, Rad- und Fußverkehr (S12)“, bei t ≈ 710 s den Bus an der Haltestelle Zentrum anklicken.
9. **Vorrang am Zebrastreifen:** `simulation/WalkingService.java` (`next`, `entryBlocker`, `closedReason`); Test
   `ActiveModesTest` „S12-Abnahme: Zebrastreifen …“.
10. **Kartenänderung als Transaktion:** `simulation/MapChange.java` (`analyze`, `onGeometry`) und
   `Simulation#applyMapChange`; Test `MapEditTest` „S13-Abnahme: Löschvorschau … – Abbrechen lässt alles gleich“.
   Szene: Menü „Karte → Bearbeiten“, Werkzeug „Löschen“, Straße C2-Z anklicken, „Übernehmen …“.
11. **Kurven und reproduzierbare Generierung:** `editor/CurveGeometry.java` (`quadratic`) und
   `editor/CityGenerator.java` (`raster`, `ring`, `checkReachability`); Tests `MapEditTest` „Kurve: …“ und
   `GeneratorTest` „S13-Abnahme: gleiche Variante und gleicher Startwert …“.
12. **Wiederanlauf durch Nachrechnen:** `simulation/Journal.java` (`replay`) und `storage/StateCodec.java` (`restore`);
   Test `StateFileTest` „S14-Abnahme: gespeicherter Lauf … setzt sich 120 s tickgleich fort“.
13. **Sicheres Ersetzen einer Datei:** `storage/SafeFileWriter.java` (`writeSerial`); Test `SafeWriteTest`
   „S14-Abnahme: erzwungener Schreibfehler erhält die letzte gültige Datei …“.
14. **Strenger JSON-Leser:** `storage/json/JsonParser.java` (`object`, `string`, `number`) und `storage/Fields.java` (`done`);
   Tests `JsonTest` und `MapFileTest` „Fehlender Knoten Z: Pfad $.edges[1].to …“.
15. **Durchfahrt zählen und Paarvergleich:** `simulation/Simulation.java` (`releaseClearedReservations`, `recordQueues`),
   `simulation/RunMeasurement.java` (`details`, `direction`) und `statistics/Comparison.java` (`pair`, `difference`);
   Tests `ComparisonTest` „S15-Abnahme: Paarvergleich Hauptachse …“ und „S15-Abnahme: manueller Lauf … = automatischer
   Lauf“. Szene: Menü „Auswertung → Vergleichslauf vorbereiten …“, „Bis Messende rechnen“, „Ergebnis anzeigen“ →
   Reiter „Kreuzungen“.

## 7 Wichtige Entscheidungen

| Entscheidung | Begründung |
|---|---|
| Rohereignisse im Kern, Kennzahlen erst für ein Fenster | eine Regel (z. B. Rückstau) lässt sich ändern oder ergänzen, ohne den Ablauf zu ändern; gespeicherte Stichproben machen jeden Wert nachrechenbar |
| Vergleichsstart als vorbereitetes Szenario mit Fingerabdruck | Gleichheit beider Läufe ist prüfbar und steht in der Datei; keine Abhängigkeit von einer zuvor gespeicherten Zustandsdatei |
| Zufallsunfälle im Vergleich aus vorbereiteten Werten je Zeit und Straße | gleiche Versuchswerte in beiden Läufen, auch wenn sich der Verkehr vorher unterscheidet; kein Leseindex zu speichern |
| Wiederanlauf über Journal und Nachrechnen, Abbild als Gegenprobe | bitgenaue Fortsetzung auch aller inneren Zwischenstände; Veränderungen und fremde Programmversionen werden mit Pfad erkannt; Ladezeit wächst mit der Laufzeit |
| Eigene kleine JSON-Schicht, Fachdaten über Records | nur Standardbibliothek; Prüfungen der Konstruktoren gelten beim Laden genauso |
| Schreiben über temporäre Datei, Prüfung, Sicherung, atomaren Austausch | eine misslungene Speicherung lässt die letzte gültige Datei stehen und erscheint nie als Erfolg |
| Kartenänderung über Bauangaben und neuen Bau statt Änderung am lebenden Netz | unveränderliche Netzobjekte bleiben für Schnappschüsse sicher; dieselbe Prüfung wie beim Laden |
| Abhängige Ressourcen ausdrücklich im selben Vorgang löschen | keine verwaisten Linien, Haltestellen oder Ziele; der Dialog nennt alles, was wegfällt |
| Feste Zeitschritte statt variabler Physikschritte | Ergebnisse unabhängig von Rechnerlast; Ereignisse dennoch per Termin/Sequenz |
| Front als Positionsreferenz | Haltelinie und Vordermann beziehen sich auf die Front; Heck aus Länge + Trail |
| Kantenbasierter Dijkstra | Abbiegeverbote je Eingangskante und parallele Straßen ohne Sonderfälle |
| Konfliktfreigabe mit „Ausfahrt frei“ | verhindert Kreuzungsblockade; Grundlage für Ampeln/Vorfahrt in S07 |
| IDM + harte Bremsgrenze | IDM liefert flüssiges Folgeverhalten; die Grenze garantiert, dass mit Notbremsung vor dem Hindernis angehalten werden kann, auch wenn der Vordermann voll bremst |
| Spurwahl mit Vorausschau, seit S08 ergänzt um Spurwechsel | bei der Einfahrt wird die Spur gewählt, von der die übernächste Straße erreichbar ist (bei der Abfahrt die freieste gleichwertige); passt die Spur später nicht, wechselt das Fahrzeug notwendig |
| Stau- und Umleitungslogik am Tickende | Eintritt und Ende eines Staus sowie jede Routenentscheidung beziehen sich auf denselben vollständigen Stand |
| Feste deutsche Zahlendarstellung (`Units.format`) | Protokoll, Anzeige und Tests liefern auf jedem Rechner denselben Text |
| Ereignisse als Spurintervalle mit eigenem Grund | Überlagerungen bleiben auflösbar; Vereinigung/Minimum machen das Ergebnis reihenfolgeunabhängig |
| Sperren aus der Suche ausschließen statt verteuern | Abschnitt 5.4: gesperrte Übergänge sind keine Kandidaten; Warten bleibt eine bewusste Entscheidung im Kern |
| Unfallfahrzeug bleibt als Fahrzeug auf der Fahrbahn (Zustand „außer Betrieb“) | Folgefahrzeuge, Kreuzungsfreigaben und Stauerkennung sehen dieselbe Belegung; keine Sonderfälle |
| Rettungsgasse über Querlage statt Spurwechsel | Fahrzeuge bleiben ihrer Spur zugeordnet; Kontaktprüfung und Lückenwahl berücksichtigen den seitlichen Versatz, die Freigabelogik bleibt unverändert |
| Einsatzfahrten ohne Stau- und Sperrungsumleitung | ihr Ziel ist die gesperrte Stelle selbst; die Anfahrt prüft der Einsatzbetrieb |
| Haltestellen und Übergänge als ortsfeste Haltepunkte | dieselbe Brems- und Anfahrlogik wie an Haltelinien; kein zweites Fahrverhalten für Linienfahrzeuge |
| Fahrplan aus mittlerer Nachfrage | Soll- und Istzeiten sind vergleichbar; Verspätungen entstehen aus Verkehr und Störungen, nicht aus zu knappen Pauschalen |
| Zweistufige Radwegwahl statt reiner Gewichtung | ein durchgehender Radweg gewinnt immer (Abschnitt 5.4.1); der Zuschlag wirkt nur, wenn eine Lücke befahren werden muss |
| Improved-IDM-Term oberhalb v₀ | klassischer IDM-Term bremst vor engen Kurven stärker als die Betriebsbremse (beobachtet: 7 Notbremsungen im M3-Lauf, danach 0) |
