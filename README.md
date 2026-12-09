# Verkehrssimulation (Seminararbeit, JDK 27 · Swing · Java2D)

Mikroskopische 2D-Verkehrssimulation: einzelne Fahrzeuge fahren auf einem gerichteten Straßennetz
zu ihren Zielen, bremsen hinter Vordermännern, warten an Kreuzungen und zeigen jederzeit, **warum**
sie stehen. Nur Java-Standardbibliothek, kein Maven/Gradle.

**Stand: S17 abgeschlossen, alle Meilensteine M1–M7 – Programmstand 1.0.0, gebaut und getestet unter JDK 27 (OpenJDK 27.0.1.1, 296 Tests).**
**Einstieg für das Team: [`docs/UEBERGABE.md`](docs/UEBERGABE.md)** (Start, Tests, Codestellen, Rückverfolgung von
Essay-Aussagen); Essay: [`docs/ESSAYGRUNDLAGE.md`](docs/ESSAYGRUNDLAGE.md) und [`docs/CODEBEISPIELE.md`](docs/CODEBEISPIELE.md).
 Vorfahrt, Stoppschilder, Kreisverkehr, feste
und adaptive Ampeln (40/20 s bzw. 15–50 s nach Sensoren; immer 3 s Gelb, 2 s Alles-Rot), virtuelle Schleifen,
Radar und Kamera, Sensor- und Ampelausfall mit Rückfallbetrieb, Spurwechsel, Stauerkennung (3 Fahrzeuge × 30 s
unter 5 km/h) und Stauumleitung (Standard 45 s Mindestersparnis) sind aktiv. Seit S10: Ereignisse (Unfall aus
Kollision oder Zufall, Panne, Baustelle, Sperrung, Ampelausfall, hohe Nachfrage) mit sich überlagernden Wirkungen,
Warten oder Umleiten bei Sperrung, Wetter (klar, Regen, Schnee, Glätte, Nebel) mit Wirkung auf Tempo, Bremsweg,
Sicht, Sensoren und Fahrzeitschätzung sowie Tageslicht. Seit S11: Polizei, Feuerwehr, Rettungswagen und
Abschleppdienst werden nach Schwere und Eingang disponiert, fahren mit Blaulicht und Martinshorn (Ampelpriorität,
Vorrang am Knoten), andere Fahrzeuge bilden eine Rettungsgasse bzw. weichen an den Rand aus; die Stelle wird nach der
letzten Aufgabe freigegeben, fehlende Hilfe bleibt sichtbar offen. Seit S12: Buslinie und Straßenbahnlinie mit
Fahrplan, Haltestellen, Fahrgastzahlen, Kapazität, Verspätungen und Linienunterbrechung; Radfahrer bevorzugen
Radwege und queren Radweglücken legal auf der Fahrbahn; Fußgänger gehen zu erreichbaren Zielen und queren nur an
Zebrastreifen und Fußgängerampeln. Seit S13: Karteneditor in der Pause (Menü „Karte → Bearbeiten“: Knoten, gerade
und gebogene Straßen, Spuren, Einbahn, Regelung, Ziele, Löschen mit Folgenvorschau und Abbruch), generierte Rasterstadt
und Ringstadt mit Startwert (Menü „Lauf → Karte erzeugen …“) und Laufeinstellungen (Startzeit, Subschritte, Flotte,
Einsatzfahrzeuge, Fußgänger, Hörabstand, Parken). Seit S14: Menü „Datei“ – Stand, Karte und Ergebnis als JSON speichern
und öffnen; ein geladener Stand setzt sich tickgleich fort, beim Speichern wird jede Datei geprüft und die vorherige
gültige Fassung als `*.sicherung.json` aufbewahrt; „Ergebnis anzeigen“ zeigt Kennzahlen mit Einheit, Stichprobe und
Zeitreihe. Format: [`docs/DATEIFORMAT.md`](docs/DATEIFORMAT.md). Seit S15: Menü „Auswertung“ – wiederholbarer
Vergleich feste gegen adaptive Ampelsteuerung an Kreuzung A3, automatisch über mehrere Startwerte oder manuell aus
demselben vorbereiteten Start; Kennzahlen je Richtung (Wartezeit, Rückstau, Durchfahrten, leere Grünzeiten, Ruhe),
Diagramme und Vergleichsansicht mit Differenz adaptiv − fest. Versuchsplan und Ergebnisse:
[`docs/VERSUCHSPLAN.md`](docs/VERSUCHSPLAN.md), Dateien in `docs/ergebnisse/`. Seit S16: modellierte Regelverstöße
als ausdrücklich benannte Fahrprofile „Fehlverhalten: zu schnell“ und „Fehlverhalten: missachtet Rot“ (eigenes
Fehlerszenario, wählbar beim Hinzufügen in der Sandbox, mit Protokoll und Kennzahl), Stand- und Zeitabstand sowie
Wettermodus in den Laufeinstellungen, Vollständigkeitsabgleich aller Interviewpunkte und des Katalogs A–H
([`docs/VOLLSTAENDIGKEIT.md`](docs/VOLLSTAENDIGKEIT.md)) und Schlussprüfung mit Vorführfolge unter JDK 27
([`docs/SCHLUSSPRUEFUNG.md`](docs/SCHLUSSPRUEFUNG.md)). Seit S17: Übergabe, zwei erklärte Codebeispiele
(Haltelinie bei Gelb, adaptive Phasenwahl) als feste, getestete Szenen, Essaygrundlage mit belegten Aussagen und
Summenkennzahlen je Richtung. Details, Prüfbefehle und offene Punkte beim Team: [`docs/FORTSCHRITT.md`](docs/FORTSCHRITT.md).

## Schnellstart

```sh
scripts/build.sh     # sauberer Build + alle Tests  (Windows: .\scripts\build.ps1)
scripts/run.sh       # Anwendung starten           (Windows: .\scripts\run.ps1)
```

Ohne JDK 27 (nur zur vorläufigen Prüfung): `JAVA_RELEASE=21 scripts/build.sh`
bzw. in PowerShell `$env:JAVA_RELEASE = "21"; .\scripts\build.ps1`.

### Einzelbefehle (Vertrag aus Abschnitt 1.3)

POSIX-Shell:

```sh
rm -rf build/main build/test && mkdir -p build/main build/test
find src/main/java -name '*.java' | LC_ALL=C sort | sed 's/.*/"&"/' > build/main-sources.txt
find src/test/java -name '*.java' | LC_ALL=C sort | sed 's/.*/"&"/' > build/test-sources.txt
javac --release 27 -encoding UTF-8 -d build/main @build/main-sources.txt
javac --release 27 -encoding UTF-8 -cp build/main -d build/test @build/test-sources.txt
cp -R src/main/resources/. build/main/
java -ea -Djava.awt.headless=true -cp "build/main:build/test" de.verkehrssimulation.tests.AllTests
java -cp build/main de.verkehrssimulation.app.Main
```

PowerShell: Argumentdateien als `'@build/main-sources.txt'` übergeben, Klassenpfad mit Semikolon
`"build/main;build/test"` – das Skript `scripts\build.ps1` erledigt beides.

Der Teststarter meldet jeden gescheiterten Fall mit Ursache und endet dann mit Status 1.
Ein Filter grenzt die Tests ein: `… AllTests routing`.

### Zusatzmodi der Anwendung

```sh
java -cp build/main de.verkehrssimulation.app.Main --headless 300        # 300 s ohne Fenster, Kennzahlen ausgeben
java -Djava.awt.headless=true -cp build/main de.verkehrssimulation.app.Main \
     --render bild.png --seconds 20 --select 1 [--analysis]               # Ansicht als PNG (für Doku/Essay)
     [--scenario stau-umleitung-m5] [--focus K --scale 3.2]               # anderes Szenario, Ausschnitt um Knoten K
java -cp build/main de.verkehrssimulation.app.Main --scenario referenzstadt-einsatz --headless 900 \
     --save-state stand.json --save-result ergebnis.json --save-map karte.json  # Dateien schreiben (S14)
java -cp build/main de.verkehrssimulation.app.Main --check-state stand.json --headless 120   # laden, prüfen, fortsetzen
java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42-46 \
     --save-result vergleich.json                                        # Vergleich fest/adaptiv (S15)
java -cp build/main:build/test de.verkehrssimulation.ui.view.Vorfuehrung vorfuehrung-ausgabe   # Vorführfolge 1–5 mit Bildern (S16, braucht eine Anzeige)
java -cp build/main:build/test de.verkehrssimulation.ui.view.Vorfuehrung ausgabe codebeispiele  # nur die Szenen der Codebeispiele (S17)
```

Versuche für `--compare` (S15): `schwach`, `hauptachse`, `baustelle`, `wetter-einsatz`, `zufallsunfaelle`;
`--seeds` als Bereich `42-46` oder Liste `42,44`.

Szenario-IDs für `--scenario` (S10–S16): `referenzstadt-ereignisse`, `ereignisstrecke-s10`, `kollision-fehlerszenario`,
`einsatzstrecke-s11`, `referenzstadt-einsatz`, `referenzstadt-linien`, `radweg-bruecke-s12`, `generiert-raster`,
`generiert-ring`, `fehlverhalten-s16`.

## IDE

* **IntelliJ IDEA:** Ordner öffnen. Modul `verkehrssimulation.iml` und die Startkonfigurationen
  „Main“ und „AllTests“ (mit `-ea -Djava.awt.headless=true`) liegen bei. Unter *Project Structure →
  Project SDK* ein **JDK 27** wählen, Sprachniveau 27.
* **Eclipse:** *Import → Existing Projects into Workspace*; `.project`/`.classpath` liegen bei.
  Ausführungsumgebung *JavaSE-27* zuordnen.
* Quellen `src/main/java`, Ressourcen `src/main/resources`, Tests `src/test/java`, Testressourcen
  `src/test/resources`. Startklasse `de.verkehrssimulation.app.Main`, Teststarter
  `de.verkehrssimulation.tests.AllTests`. IDE und Kommandozeile benutzen dieselben Einstiegspunkte.
* Bitte prüfen, dass IDE (Project SDK) und Kommandozeile (`java -version`, `javac -version`)
  **dasselbe** JDK 27 verwenden, und das Ergebnis in `docs/FORTSCHRITT.md` eintragen.

## Bedienung

| Aktion | Bedienelement | Taste/Maus |
|---|---|---|
| Start / Pause | Schaltfläche „Start“/„Pause“ | Leertaste |
| genau eine Modellsekunde weiter (nur in Pause) | „+1 s“ | Punkt |
| Ablauftempo 0,5× … 10× | Auswahl „Tempo“ | – |
| Detail- / Analyseansicht | Auswahl rechts in der Leiste | – |
| Lastmodus Genauigkeit / Darstellung bevorzugen | Auswahl in der Leiste | – |
| Mindestersparnis der Stauumleitung (30–60 s, vor dem Lauf) | „Umleitung ab … s“ (Pfeile; startet das Szenario pausiert neu) | – |
| Ampeln stadtweit fest / adaptiv (im Lauf, an der nächsten sicheren Phasengrenze) | Auswahl „Ampeln …“ in der Leiste | – |
| Ampel einer Kreuzung: Modus, Sensorausfall, Ampelausfall | Kreuzung anklicken, Sandbox-Bereich „Ampel …“ | – |
| Zoomen | – | Mausrad (um den Mauszeiger) |
| Verschieben | – | mittlere oder rechte Maustaste ziehen, oder Umschalt + links |
| Auswählen | – | Linksklick auf Fahrzeug, Kreuzung oder Straße; erneuter Klick wechselt zwischen übereinanderliegenden Fahrzeugen; Klick ins Leere hebt die Auswahl auf |
| Kennzahlen / Ereignisse ein- und ausblenden | Kontrollkästchen | – |
| Stand, Karte, Ergebnis speichern und öffnen | Menü „Datei“ | – |
| Vergleichslauf vorbereiten, bis Messende rechnen, Ergebnisse vergleichen, automatischer Vergleich | Menü „Auswertung“ | – |
| Straßenlimits ein/aus, Startzeit, Flotte, Stand- und Zeitabstand, Wetter (manuell oder automatisch) u. a. (vor dem Lauf) | Menü „Lauf → Laufeinstellungen …“ | – |

Beim Start öffnet sich die Einstiegskarte **pausiert**. „Start“ lässt die 15 Pkw gestaffelt losfahren.

**Szenarien** (Auswahl oben, lädt pausiert neu):

| Szenario | Inhalt |
|---|---|
| Einstiegskarte (M3) | eine Kreuzung, 15 Pkw mit festen und berechneten Routen, Parken ohne Kapazitätsgrenze |
| Referenzstadt – Referenztag ab 06:00 | 26 Knoten, Kreisverkehr, zweispuriger Abschnitt, 30 Fahrzeuge (Standardmischung, Startwert 42), Pendeln 06:00–08:00 und 15:00–18:00, begrenzte Stellplätze |
| Referenzstadt – Lehrlauf (verkürzte Zeiten) | dieselbe Stadt mit ausdrücklich verkürzten Zeiten: Abfahrt in den ersten 5 min, Arbeit 5–10 min – zum Vorführen bei 5× oder 10× |
| Referenzstadt – Lehrlauf, Ampeln adaptiv (A4 fest) | wie der Lehrlauf; A3 steuert adaptiv nach Sensoren, A4 behält den festen Umlauf (Stadtvorgabe und Überschreibung) |
| Fehlerszenario – zu schnell und Rotlichtverstoß (S16) | Referenzstadt 10:00 mit regeltreuem Durchgangsverkehr, einem Pkw und einem Motorrad „zu schnell“ (Straßenlimit × 1,2) und acht Pkw „missachtet Rot“ an A3; Verstöße erscheinen mit Absicht und Ausführung im Protokoll und in den Kennzahlen |
| Stau und Umleitung (M5) | lange Zufahrt, Abzweig B, Ampel K mit zweispuriger Aufstellstrecke: Nach Veranstaltungsende staut sich der Verkehr vor K; Pendler auf der Zufahrt prüfen ihre Restfahrzeit und biegen ab 45 s Ersparnis über U/V ab (bei 10× nach etwa 15 s zu sehen) |

**Sandbox** (rechts unten): Fahrzeug in der Karte anklicken, dann *Ziel* wählen und „Ziel zuweisen“
(manuelle Fahrt, steht getrennt im Fahrtenplan und startet sofort) oder „Auswahl entfernen“ (mit
Bestätigungsdialog, der die Folgen nennt). „Neu … an … hinzufügen“ stellt ein Fahrzeug an einem
geeigneten Ort ab (höchstens 50 Fahrzeuge); daneben wählt man das Fahrprofil (regeltreu, vorausschauend oder ein
ausdrücklich bezeichnetes Fehlverhalten). Alle Eingriffe wirken am nächsten Tick und stehen im
Ereignisprotokoll.
Die Detailansicht rechts zeigt für ein gewähltes Fahrzeug u. a. Tempo, Route (feste Teststrecke oder
berechnet) und den konkreten Grund für Bremsen oder Warten. Orange markierte Fahrbeziehungen auf
der Kreuzung sind gerade freigegeben bzw. belegt. Ampeln erscheinen rechts neben jeder Haltelinie mit
Farbe und Buchstabe (G grün, Y gelb, R rot); ein Klick auf die Kreuzung zeigt Phase und Restzeit.
Ein erkannter Stau wird rot schraffiert hervorgehoben und beschriftet („Stau J1 · 109 m · 17 Fz.“); die
Kennzahlen nennen aktive und erkannte Staus, die Spitzenlänge, Umleitungen und Spurwechsel. Ein Klick auf
ein Fahrzeug zeigt einen laufenden Spurwechsel bzw. warum ein nötiger Wechsel wartet und die letzte
Stauprüfung mit beiden Restfahrzeiten; ein Klick auf eine Straße zeigt ihren Stau.
Ein Klick auf eine Ampelkreuzung zeigt Betriebsart (fest, adaptiv, Ersatzprogramm, aus), die Begründung der
letzten Phasenwahl, Q/A/W und Rang je Phase sowie jeden Sensor mit Messwert oder „unbekannt“. Die
Kreuzungsbeschriftung nennt den Betrieb („A3 · adaptiv“, „Ersatz“, „AUS“); die Analyseansicht zeichnet
Schleifen (Rechteck im Messfeld) und Radar/Kamera (Linie bis zur Reichweite, ausgefallen grau gestrichelt).

## Tests und Umfang

* Übergabe (Befehle, Bedienwege, Codestellen, offene Punkte): `docs/UEBERGABE.md`.
* Teststand und Ergebnisse: `docs/FORTSCHRITT.md`.
* Umfangsmessung (Zählregel, Werkzeug, aktueller Wert): `docs/UMFANGSMESSUNG.md`.
* Architektur und Datenfluss: `docs/ARCHITEKTUR.md`; erklärte Codebeispiele: `docs/CODEBEISPIELE.md`.
* Essaygrundlage (Gliederung, belegte Aussagen, Quellen): `docs/ESSAYGRUNDLAGE.md`.
* Kennzeichnung der KI-Beiträge: `docs/KI_NUTZUNG.md`.

## Projektbaum

```
src/main/java/de/verkehrssimulation/
  app/          Main, Verdrahtung, Kommandozeilenmodi
  common/       Einheiten, Eingabeprüfung, reproduzierbare Zufallsströme
  map/          RoadNetwork, Intersection, Road, Lane, Movement, Geometrie, Orte, Beispielkarten
  vehicle/      VehicleType (Katalog), Vehicle, Bewegungsmodell, Folgemodell (IDM), Fahrprofile
  routing/      Destination, Trip, Route, RoutePlanner, DijkstraRoutePlanner, Fahrzeitschätzer (frei und mit
                Verkehrslage), Umleitungsregel und -bewertung
  traffic/      Vorfahrtsregeln (PriorityTrafficRules), Zufahrtsgeometrie, Ampelsteuerung (Phasen, feste
                Zustandsmaschine, adaptive Steuerung, Anlage mit Ersatzprogramm und Ausfall), Freigaben der
                Kreuzungsflächen, Stauerkennung, Spurwechsel-Schiedsrichter; traffic/sensor: Schleife, Radar, Kamera
  simulation/   Simulation (Kern), Uhr, Konfiguration, Snapshots, Szenarien, Flottenmischung,
                Tagesprofile/Fahrtengenerator, Fahrtenplan, Stellplätze, Sandbox-Befehle, Spurwechsel,
                Umleitungsnachweise
  statistics/   Fahrtkennzahlen, Messprotokoll, Zeitreihen, Ergebnis, Paarvergleich
  storage/      JSON-Schicht, Karten-, Zustands- und Ergebnisdateien, sicheres Schreiben
  experiment/   Versuche, vorbereitete Vergleichsstarts, automatischer Vergleich
  events/, environment/, transit/, walking/, editor/   Ereignisse, Wetter, Linien, Fußverkehr, Karteneditor
  ui/controller Echtzeit-Takt, Befehle an die Simulation
  ui/view       Hauptfenster, Kartenansicht, Fahrzeugzeichnung, Detail-, Kennzahl-, Ereignis- und Sandboxbereich
src/test/java/  Tests in passender Paketstruktur + Teststarter de.verkehrssimulation.tests.AllTests
docs/           Übergabe, Essaygrundlage, Codebeispiele, Projektübersicht, Fortschritt, Vollständigkeitsabgleich,
                Schlussprüfung, Architektur, Dateiformat, Versuchsplan, Umfangsmessung, KI-Nutzung, Bilder,
                ergebnisse/ (gespeicherte Vergleiche),
                nachweise/ (Build- und Vorführprotokoll unter JDK 27)
scripts/        build/run für POSIX-Shell und PowerShell
```
