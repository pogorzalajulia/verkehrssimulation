# Essaygrundlage (Stand S17)

Dieses Dokument ist Arbeitsgrundlage für den gemeinsamen Essay, kein Essaytext. Es ordnet jedem Abschnitt ein
Arbeitsprodukt zu, trennt Vorgaben, Annahmen und Messungen und belegt jede Zahl mit Datei, Messregel und Fallzahl.
Die endgültige Wortzahl (mindestens 4.001) und die Eigenanteile ermitteln die beiden Verfassenden am tatsächlichen Text.

Kennzeichnung der Herkunft: **[I]** Interview oder Auftrag, **[A]** bezifferte Modellannahme, **[V]** eigener Versuch mit
diesem Programm, **[Q]** geprüfte Quelle (Abschnitt 9).

## 1 Forschungsfrage

**Vorschlag:** *Unter welchen modellierten Bedingungen verringert eine sensorgesteuerte (adaptive) Ampel an einer
innerstädtischen Kreuzung die Wartezeit gegenüber einer Festzeitsteuerung, und wie verteilt sich die Änderung auf Haupt-
und Nebenrichtung?* [I] (Auftrag 12.2: „Untersuche insbesondere …“)

Teilfragen für den Versuchsteil:

1. Wie stark ändert sich die mittlere Wartezeit je Fahrt bei mittlerer Nachfrage, bei schwacher Nachfrage und unter
   Störungen (Baustelle, Nebel mit Unfall)?
2. Welcher Anteil der eingesparten Wartezeit entfällt auf die Nebenrichtung, gemessen an ihrem Anteil der Durchfahrten?
3. Welche Nebenwirkungen zeigen sich bei Fahrzeit, längster Wartezeit einer Fahrt und Anfahrt der Einsatzfahrzeuge?

Messbare Einflussgrößen: Steuerungsmodus (fest/adaptiv), Nachfrage (Flottengröße 15 oder 30, Anforderungsabstand 60–150 s
oder 10–30 s), Störung (keine, Baustelle, Nebel mit Unfall, Zufallsunfälle) und Startwert (42–46). Konstant bleiben Karte,
Messfenster [06:10, 07:10), Abstände, Wetter (außer im Nebelversuch) und die Gelb- und Räumzeiten.

## 2 Gliederung mit Wortplanung und Arbeitsprodukten

| Abschnitt | Wörter | Inhalt (Kernaussagen) | Arbeitsprodukte | Herkunft |
|---|---:|---|---|---|
| 1 Problem und Forschungsfrage | 350 | Warum Ampelsteuerung, warum Simulation; Frage aus Abschnitt 1 | `docs/PROJEKTUEBERSICHT.md`, `docs/VERSUCHSPLAN.md` Abschnitt 1 | [I] |
| 2 Verkehrsmodell | 650 | Netz aus gerichteten Straßen und Spuren, Fahrbeziehungen; IDM, Spurwechsel, Kreuzungsregeln, Signale, Wetter, Stau 3/30/5; Subschritte 10 je Sekunde | `docs/ARCHITEKTUR.md` 3–4f, `docs/PROJEKTUEBERSICHT.md` 6 (Annahmentabelle) | [I], [A], [Q] IDM/MOBIL |
| 3 Architektur und Verantwortlichkeiten | 750 | MVC mit unabhängigem Modell; Tick, Befehle an der Tickgrenze; Schnittstellen (`TrafficRules`, `SignalController`, `RoutePlanner`); Speicherung durch Nachrechnen; Arbeitsteilung | `docs/ARCHITEKTUR.md` 1, 2, 5, 7; `docs/UEBERGABE.md` 5 | [I], [Q] MVC |
| 4 Zwei erklärte Codebeispiele | 500 | Haltelinie/Gelbentscheidung; Auswahl der adaptiven Phase – Eingang, Zustandswechsel, Grenze | `docs/CODEBEISPIELE.md`, Test `codebeispiele`, Bilder `docs/bilder/s17_*` | [V], [A] |
| 5 Tests und Grenzen der Messung | 450 | Teststarter ohne Framework, 296 Tests in 36 Gruppen, Doku-Prüfung; was Tests nicht zeigen (Realitätsnähe); Messregeln und ihre Grenzen | `docs/FORTSCHRITT.md` (Teststand), `docs/VOLLSTAENDIGKEIT.md`, `docs/SCHLUSSPRUEFUNG.md` | [V] |
| 6 Versuchsaufbau | 500 | gepaarte Läufe mit gleicher Ausgangslage (Fingerabdruck), fünf Versuche, fünf Startwerte, Fenster, Nachfrage 3 : 1, Störquellen | `docs/VERSUCHSPLAN.md` 2–5 | [V], [A] |
| 7 Beobachtete Ergebnisse | 600 | Wartezeit je Fahrt, je Richtung, Verteilung auf die Nebenrichtung, Fälle ohne Verbesserung | Abschnitt 5 dieses Dokuments, `docs/ergebnisse/*.json` | [V] |
| 8 Diskussion | 450 | Ursachen, Gültigkeit, Modellgrenzen (Routenwahl, keine Überlast, eine Kreuzung) | Abschnitt 6 dieses Dokuments, `docs/VERSUCHSPLAN.md` 7 | [V], [A], [Q] StVO |
| 9 Fazit | 200 | Antwort auf die Forschungsfrage, Ausblick | Abschnitt 8 dieses Dokuments | [V] |
| **Summe** | **4.450** | Planungswert (Auftrag 12.3) | | |

Reflexion und KI-Kennzeichnung gehören je nach Kursvorgabe in die Diskussion oder einen eigenen Anhang (Abschnitt 7).

## 3 Bestätigte Vorgaben, bezifferte Annahmen, offene Nachweise

### 3.1 Bestätigte Projektvorgaben (Interview, Auftrag) [I]

| Vorgabe | Interviewpunkt | Im Programm |
|---|---|---|
| fest: Hauptrichtung 40 s, Nebenrichtung 20 s; immer 3 s Gelb, 2 s Alles-Rot | 15, 16, 17 | `traffic/SignalTiming` |
| adaptiv: Grün 15–50 s, Auswertung einmal je Modellsekunde | 13, 14 | `traffic/AdaptiveSignalController` |
| Stau: mindestens 3 Fahrzeuge, mindestens 30 s, unter 5 km/h | 82 | `traffic/CongestionDetector` |
| Standabstand ab 2 m, Zeitabstand 2 s | 20 | `simulation/SimulationConfig` |
| Umleitung ab 30–60 s Ersparnis (Standard 45 s) | 85, 86 | `routing/RerouteDecision` |
| Hörabstand Martinshorn 300 m | 28, 38 | `simulation/SimulationConfig` |
| 10 Subschritte je Sekunde, Start 06:00, Flotte 15–50 | 56, 57, 74 | `simulation/SimulationConfig`, `simulation/FleetConfig` |
| nur Standardbibliothek, Swing/Java2D, JSON, JDK 27, MVC | 01, 02, 51, 88, 99, 100 | Test `dokumentation` |

Die Zahlenwerte prüft der Test `dokumentation` › „Bezifferte Vorgaben“ gegen den Code, die übrigen Punkte die in
`docs/VOLLSTAENDIGKEIT.md` je Interviewpunkt genannten Tests.

### 3.2 Bezifferte Modellannahmen [A]

Die vollständige Tabelle mit Einheit, Bereich und Ort steht in `docs/PROJEKTUEBERSICHT.md` Abschnitt 6. Für den Essay
wichtig:

| Annahme | Wert | Wirkung auf die Ergebnisse |
|---|---|---|
| Reaktionszeit für Gelb- und Bremsentscheidungen | 1 s, einheitlich | scharfe Grenze der Gelbentscheidung (`docs/CODEBEISPIELE.md` 1.3) |
| Rang der adaptiven Steuerung | 2·Q + A + min(W, 120)/15, Fairness 90 s | Nebenrichtung kommt schnell an die Reihe (2.3) |
| Rotzeit-Schätzung der Routenwahl | Mittel der letzten fünf Rotzeiten einschließlich Ruhe | Umwege im adaptiven Betrieb (`docs/VERSUCHSPLAN.md` 7.1) |
| Nachfrage im Vergleich | 3 Haupt- : 1 Nebenanforderung alle 10–30 s, schwach abwechselnd alle 60–150 s | unter der Kapazität, keine Staus |
| Sensoren | Schleife an jeder Spur, Radar Hauptachse 80 m, Kamera Nebenrichtung 100 m | Messbereich endet am Spuranfang |
| Fahrzeugwerte | Pkw 3,0 m/s² Betriebsbremse, 7,0 m/s² Notbremse u. a. | Anhalteweg 46,0 m bei 50 km/h |
| Wetterfaktoren | z. B. Nebel: Tempo × 0,65, Sicht 35 m | längere Fahrzeiten im Nebelversuch |

### 3.3 Offene Nachweise

| Nachweis | Stand | Wer |
|---|---|---|
| Build, Start und Tests auf den Rechnern des Teams mit JDK 27 | nur im Linux-Container belegt (`docs/SCHLUSSPRUEFUNG.md`) | Team |
| Realitätsnähe der Werte (Kalibrierung an Zählungen) | nicht Gegenstand des Projekts | – (als Grenze nennen) |
| Wirkung unter Überlast | kein Versuch mit Staus | optional Team (`docs/VERSUCHSPLAN.md` 7) |
| Entscheidung zur Rotzeit-Schätzung | offen seit S15 | Team |
| Inhalt der Quellen über die geprüften Angaben hinaus | Abschnitt 9: geprüft sind bibliografische Angaben und zitierte Kernsätze | Team beim Zitieren |

## 4 Versuchsaufbau in Kürze [V]

* **Paarung:** Jeder Startwert ergibt eine vorbereitete Aufstellung: Referenzstadt 06:00, 30 Fahrzeuge (schwach: 15) und
  ein fester Fahrtenplan. Daraus entstehen zwei unabhängige Läufe, einer mit fester und einer mit adaptiver Steuerung aller
  Ampeln. Die Gleichheit der Ausgangslage zeigt der Fingerabdruck `startFingerprint` in jeder Datei (Startwert 42:
  `9eb49193…`).
* **Messfenster:** [06:10, 07:10) nach 600 s Aufwärmzeit. Die Hauptstichprobe umfasst die Fahrten mit Beginn und Ankunft im
  Fenster.
* **Messregeln:** Der Wortlaut steht im Feld `definition` jeder Kennzahl der Ergebnisdatei:
  - **Wartezeit je Fahrt:** „Subschritte unter 0,5 m/s mit Verkehrsgrund (Rot, Vordermann, Vorfahrt, Rückstau, Sperrung,
    Stellplatzsuche), ohne Parken, Aufenthalte und Haltestellenhalt; Mittel über die Hauptstichprobe“.
  - **Wartezeit je Richtung:** „verkehrsbedingte Wartezeit auf der Zufahrt je Durchfahrt (seit Einfahrt in die
    Zufahrtsstraße)“.
  - **Summe je Richtung:** „Summe der verkehrsbedingten Wartezeiten aller Durchfahrten im Fenster (= Mittel × Durchfahrten)“.
  - **Differenz:** immer adaptiv − fest. Negativ heißt: adaptiv kürzer.
* **Fünf Versuche:** schwach, Hauptachse, Baustelle (A2-A3 06:25–06:40 gesperrt), Wetter und Einsatz (Nebel, Unfall auf
  A4-A3 ab 06:30), Hauptachse mit Zufallsunfällen. Alle mit Startwerten 42–46, also 50 Läufe. Bedingungen und Begründung:
  `docs/VERSUCHSPLAN.md` 2–4.
* **Wiederholen:** `java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42-46 --save-result x.json`
  (rund 70 s je Versuch). Die Datei ist bis auf Zeitstempel identisch mit `docs/ergebnisse/vergleich-hauptachse-42-46.json`.

## 5 Tatsächlich beobachtete Ergebnisse [V]

### 5.1 Belegte Aussagen

Jede Zeile nennt Datei, Kennzahl, Differenz und Fallzahl je Lauf. Der Test `dokumentation` › „Essaygrundlage“ rechnet jede
Zeile aus der Datei nach: Mittel, kleinste und größte Paardifferenz (±0,005) sowie die Spannweite der Fallzahlen.

| Nr. | Aussage | Datei | Kennzahl | Differenz adaptiv − fest: Mittel (kleinste … größte) | Fälle je Lauf | Messregel |
|---|---|---|---|---|---|---|
| E1 | Bei mittlerer Nachfrage sinkt die mittlere Wartezeit je Fahrt in allen fünf Paaren | `vergleich-hauptachse-42-46.json` | `averageWaitingTime` | −7,79 s (−10,12 … −6,69) | fest 187–197 / adaptiv 188–199 | Wartezeit je Fahrt |
| E2 | … am stärksten in der Nebenrichtung an A3 | `vergleich-hauptachse-42-46.json` | `sideWait` | −12,76 s (−14,90 … −9,74) | fest 42–48 / adaptiv 28–40 | je Durchfahrt |
| E3 | … in der Hauptrichtung deutlich weniger | `vergleich-hauptachse-42-46.json` | `mainWait` | −2,61 s (−3,75 … −1,83) | fest 127–134 / adaptiv 141–156 | je Durchfahrt |
| E4 | Summe der Wartezeiten Nebenrichtung je Lauf | `vergleich-hauptachse-42-46.json` | `sideWaitTotal` | −608,78 s (−735,00 … −420,30) | fest 42–48 / adaptiv 28–40 | Summe je Richtung |
| E5 | Summe der Wartezeiten Hauptrichtung je Lauf | `vergleich-hauptachse-42-46.json` | `mainWaitTotal` | −318,24 s (−457,00 … −222,20) | fest 127–134 / adaptiv 141–156 | Summe je Richtung |
| E6 | Die Fahrzeit sinkt ebenfalls | `vergleich-hauptachse-42-46.json` | `averageTravelTime` | −10,32 s (−14,53 … −6,66) | fest 187–197 / adaptiv 188–199 | Fahrtbeginn bis Ankunft |
| E7 | Der Durchsatz bleibt praktisch gleich (Nachfrage unter der Kapazität) | `vergleich-hauptachse-42-46.json` | `throughput` | +1,00 (−1,00 … +3,00) | fest 194–203 / adaptiv 194–205 | Ankünfte im Fenster |
| E8 | Die längste Wartezeit einer Fahrt steigt im Mittel, in drei von fünf Paaren | `vergleich-hauptachse-42-46.json` | `maxWaitingTime` | +14,82 s (−32,30 … +56,50) | fest 187–197 / adaptiv 188–199 | Maximum der Hauptstichprobe |
| E9 | Bei schwacher Nachfrage sinkt die Wartezeit je Fahrt ähnlich stark | `vergleich-schwach-42-46.json` | `averageWaitingTime` | −6,82 s (−9,52 … −4,34) | fest 38–42 / adaptiv 37–42 | Wartezeit je Fahrt |
| E10 | … die Fahrzeit steigt dagegen im Mittel | `vergleich-schwach-42-46.json` | `averageTravelTime` | +4,22 s (−0,88 … +11,41) | fest 38–42 / adaptiv 37–42 | Fahrtbeginn bis Ankunft |
| E11 | … weil weniger Fahrten über A3 führen (Umwege) | `vergleich-schwach-42-46.json` | `focusPassages` | −10,00 (−15,00 … −8,00) | fest 38–42 / adaptiv 27–32 | Durchfahrten an A3 |
| E12 | Mit Baustelle bleibt die Verbesserung erhalten | `vergleich-baustelle-42-46.json` | `averageWaitingTime` | −7,13 s (−9,65 … −2,74) | fest 187–197 / adaptiv 188–199 | Wartezeit je Fahrt |
| E13 | Bei Nebel mit Unfall ebenso | `vergleich-wetter-einsatz-42-46.json` | `averageWaitingTime` | −7,10 s (−8,30 … −5,87) | fest 184–195 / adaptiv 185–197 | Wartezeit je Fahrt |
| E14 | Die Anfahrt der Einsatzfahrzeuge wird im Mittel länger, getrieben von einem Startwert | `vergleich-wetter-einsatz-42-46.json` | `emergencyResponse` | +15,27 s (−15,67 … +97,00) | fest 3 / adaptiv 3 | Alarmierung bis Anfahrtspunkt |
| E15 | Leere Grünzeiten entfallen adaptiv | `vergleich-hauptachse-42-46.json` | `emptyGreen` | −14,60 (−21,00 … −12,00) | fest 104 / adaptiv 110–121 | Grünzeiten ohne Einfahrt |

### 5.2 Verteilung der Änderung auf die Richtungen

Summen über alle fünf Startwerte. „Anteil an der Abnahme“ = Abnahme der Nebenrichtung ÷ Abnahme beider Richtungen (aus
`mainWaitTotal`/`sideWaitTotal`). „Bei fester Fallzahl“ nimmt die adaptive mittlere Wartezeit je Richtung (Summe ÷ Durchfahrten
über alle fünf Läufe) mal der Durchfahrtenzahl der festen Läufe. So bleibt der Effekt der Routenwahl außen vor, die adaptiv Fahrten von der
Neben- auf die Hauptrichtung verlagert. Auch diese Zeilen rechnet der Test `dokumentation` nach.

| Nr. | Versuch | Anteil der Nebenrichtung an der Abnahme | bei fester Fallzahl | Anteil der Nebenrichtung an den Durchfahrten (fest) |
|---|---|---|---|---|
| R1 | `vergleich-hauptachse-42-46.json` | 65,7 % | 63,7 % | 26,2 % (231 von 880) |
| R2 | `vergleich-schwach-42-46.json` | 85,5 % | 86,1 % | 54,5 % (110 von 202) |
| R3 | `vergleich-baustelle-42-46.json` | 71,2 % | 70,0 % | 33,3 % (287 von 861) |
| R4 | `vergleich-wetter-einsatz-42-46.json` | 60,2 % | 56,8 % | 27,2 % (253 von 930) |

**Lesart:** Bei mittlerer Nachfrage stellt die Nebenrichtung rund ein Viertel der Durchfahrten an A3, erhält aber knapp
zwei Drittel der eingesparten Wartezeit. Je Durchfahrt wartet sie fest im Mittel 13,9 s, adaptiv 1,1 s. Die Hauptrichtung
wartet fest 3,6 s, adaptiv 1,0 s, gewinnt also ebenfalls. Verlierer im Mittel gibt es keine; die Nachteile zeigen sich bei
einzelnen Fahrten (5.3).

### 5.3 Fälle ohne Verbesserung und ihre Erklärung

| Beobachtung | Beleg | Erklärung |
|---|---|---|
| Schwache Nachfrage: Fahrzeit +4,22 s, obwohl die Wartezeit −6,82 s | E10, E11 | Routenwahl schätzt die Zeit bis Grün aus den letzten fünf Rotzeiten einschließlich der Alles-Rot-Ruhe. Adaptive Knoten ruhen bei schwacher Nachfrage rund 83 % des Fensters und gelten deshalb als „lange rot“. Fahrten weichen über andere Knoten aus und brauchen länger (`docs/VERSUCHSPLAN.md` 6.2, 7.1) |
| Längste Wartezeit einer Fahrt steigt (E8) | E8; Beispiel Startwert 42 adaptiv: V17 wartet 97,6 s | Umweg über B3–A4 und C2-Z, davon 33 s hinter einem Linienbus und 61 s am Zebrastreifen Markt; nicht an A3 (`docs/VERSUCHSPLAN.md` 7.1) |
| Einsatzanfahrt +15,27 s im Mittel (E14) | Startwert 44: Polizei 200 s statt 56 s, Rettungswagen 210 s statt 63 s; übrige Startwerte höchstens 3 s länger oder kürzer | gleiche Ursache, Umweg B3–B2–A3–A4 und zurück; Einsatzfahrzeuge planen mit derselben Fahrzeitschätzung |
| Baustelle: einzelne Fahrt wartet 868–893 s | `docs/VERSUCHSPLAN.md` 6.3 | V19 wählte vor Sperrbeginn eine Route durch A2-A3 und findet von B1 aus keinen legalen Ersatzweg ohne Wenden; unabhängig von der Steuerung (tritt fest und adaptiv auf) |

## 6 Diskussion – Ansatzpunkte

* **Warum die Nebenrichtung profitiert [V]/[A]:** Fest wartet sie auf den Umlauf von 70 s mit nur 20 s Grün. Adaptiv
  erhält sie Grün auf Anforderung, und die Rangformel bevorzugt Wartende (2·Q). Leere Grünzeiten entfallen (E15). Bei
  Nachfrage unter der Kapazität kostet das die Hauptrichtung kaum etwas.
* **Gültigkeitsbereich:** Die Nachfrage liegt unter der Kapazität, es entstehen keine Staus nach der 3/30/5-Regel. Über
  Überlast sagt der Versuch nichts. Untersucht ist eine einzelne Vergleichskreuzung mit fünf Startwerten. Die Spannweiten
  in 5.1 zeigen, wie stark ein Startwert das Ergebnis verschiebt, ersetzen aber keine Statistik über viele Läufe.
* **Modellartefakt Routenwahl [A]:** Die Fälle ohne Verbesserung (5.3) folgen aus der Rotzeit-Schätzung, nicht aus der
  Signalsteuerung selbst. Das ist ein Ergebnis über das Zusammenspiel von Routenwahl und adaptiver Steuerung und zugleich
  eine dokumentierte offene Entscheidung.
* **Realitätsbezug [Q]:** Das Folgemodell ist das veröffentlichte Intelligent Driver Model (Treiber/Hennecke/Helbing 2000),
  der Spurwechsel lehnt sich an MOBIL an (Kesting/Treiber/Helbing 2007). Die übrigen Werte sind bezifferte Annahmen und
  nicht kalibriert.
* **Abweichung von der StVO als Modellannahme [Q]/[A]:** Nach § 11 Abs. 2 StVO gilt die Rettungsgasse auf Autobahnen und
  Außerortsstraßen mit mindestens zwei Fahrstreifen je Richtung. Das Modell bildet sie auch innerorts, weil der Auftrag
  Rettungsgassen in der Stadt verlangt. Die Gelbregel (§ 37 StVO) ist als „halten, wenn mit Betriebsbremse möglich“
  beziffert.
* **Messgrenzen:** Gemessen wird Wartezeit unter 0,5 m/s. Langsames Kriechen zählt nicht, Bremsen vor Rot nur teilweise.
  Durchfahrten zählen beim vollständigen Räumen. Fahrten über das Fensterende hinaus fehlen in der Hauptstichprobe
  (Versuch Hauptachse: 4–9 offene Fahrten je Lauf, Kennzahl `openTrips`).

## 7 Reflexion – Ansatzpunkte für das Team

* Arbeitsweise in 17 Segmenten mit Build und Tests nach jedem Segment. Gefundene und behobene Fehler stehen in
  `docs/FORTSCHRITT.md`, z. B. in S16 zwei Modellfehler, die erst lange Läufe und die neue Verstoßerkennung zeigten.
* KI-Einsatz: Claude Code hat Code, Tests und Dokumente erstellt (`docs/KI_NUTZUNG.md`). Das Team trägt dort ein, was es
  selbst geprüft, geändert oder entschieden hat, und beschreibt im Essay, wie es Ergebnisse nachvollzogen hat.
  Abschnitt 9 der Übergabe zeigt den Weg von einer Aussage bis zur Messregel.
* Nachvollziehbarkeit: Der Test `dokumentation` hält Doku, Code und Ergebnisdateien zusammen. Für den Essay heißt das: Jede
  Zahl aus Abschnitt 5 lässt sich nachrechnen.

## 8 Fazit – Ansatzpunkte

* Im Modell verringert die adaptive Steuerung die mittlere Wartezeit je Fahrt bei jeder untersuchten Bedingung um rund
  7 s (E1, E9, E12, E13). Am stärksten profitiert die Nebenrichtung: rund zwei Drittel der Einsparung bei einem Viertel der
  Durchfahrten (R1).
* Die Fahrzeit sinkt nur, solange die Routenwahl keine Umwege erzeugt. Bei schwacher Nachfrage steigt sie (E10).
* Ausblick: Überlastversuch, andere Rotzeit-Schätzung, mehrere Kreuzungen mit Abstimmung, Kalibrierung an Zählungen.

## 9 Quellen (an Originalen geprüft am 22.11.2026)

Aufgenommen sind nur Angaben, die an der genannten Stelle tatsächlich nachgeschlagen wurden. Inhalte über die genannten
Kernsätze hinaus sind nicht geprüft. Vor einem Zitat bitte die Originalstelle lesen.

| Quelle | Geprüft an | Geprüft wurde | Wofür |
|---|---|---|---|
| Treiber, M.; Hennecke, A.; Helbing, D. (2000): Congested traffic states in empirical observations and microscopic simulations. *Physical Review E* 62, 1805–1824. DOI 10.1103/PhysRevE.62.1805 | arXiv:cond-mat/0002177 (Titel, Autoren, DOI, Abstract: führt das „intelligent driver model (IDM)“ ein); Seitenzahlen aus dem Literaturverzeichnis von arXiv:0805.0300 | Angaben, Kernaussage des Abstracts | Folgemodell (IDM) |
| Treiber, M.; Kesting, A. (2013): *Traffic Flow Dynamics. Data, Models and Simulation.* Berlin, Heidelberg: Springer. DOI 10.1007/978-3-642-32460-4 | Verlagsseite link.springer.com | Titel, Autoren, Verlag, Jahr, DOI, eBook-ISBN 978-3-642-32460-4 | Lehrbuch zu IDM und Varianten; die im Code genannte „Improved IDM“-Form ist **nicht** am Buchkapitel geprüft |
| Kesting, A.; Treiber, M.; Helbing, D. (2007): General Lane-Changing Model MOBIL for Car-Following Models. *Transportation Research Record* 1999(1), 86–94. DOI 10.3141/1999-10 | scilit.net (Zeitschrift, Band, Heft, Seiten, DOI); Autoren aus dem Literaturverzeichnis von arXiv:0805.0300 | Angaben; Volltext nicht eingesehen | Spurwechselregel (MOBIL-ähnlich) |
| Kesting, A.; Treiber, M.; Helbing, D. (2008): Agents for Traffic Simulation. arXiv:0805.0300 | arxiv.org | Autoren, Titel, Überblick über IDM, Spurwechsel und Simulatorentwurf | zugänglicher Überblick |
| Dijkstra, E. W. (1959): A note on two problems in connexion with graphs. *Numerische Mathematik* 1, 269–271. DOI 10.1007/BF01386390 | link.springer.com | Titel, Autor, Zeitschrift, Band, Seiten, Datum, DOI | Routensuche |
| Krasner, G. E.; Pope, S. T. (1988): A Cookbook for Using the Model-View-Controller User Interface Paradigm in Smalltalk-80. *JOOP*, August/September 1988, 26–49 | PDF über ics.uci.edu | Titel, Autoren, Seiten, Ausgabe; Kernsatz zur Dreiteilung Modell/Darstellung/Interaktion; **Band und Heft nicht ersichtlich** | MVC |
| Straßenverkehrs-Ordnung (StVO) § 37 Wechsellichtzeichen, Dauerlichtzeichen und Grünpfeil | gesetze-im-internet.de, abgerufen 22.11.2026 | Gelb: „Vor der Kreuzung auf das nächste Zeichen warten“; Rot: „Halt vor der Kreuzung“ | Gelbregel (Codebeispiel 1) |
| Straßenverkehrs-Ordnung (StVO) § 11 Abs. 2 (Rettungsgasse) | gesetze-im-internet.de, abgerufen 22.11.2026 | Geltung auf Autobahnen und Außerortsstraßen mit mindestens zwei Fahrstreifen je Richtung; Gasse zwischen äußerst linkem und rechts daneben liegendem Fahrstreifen | Rettungsgasse, Abweichung innerorts |
| Oracle (2026): JDK 27 Release Notes. Veröffentlicht 15.09.2026 | oracle.com | Veröffentlichungsdatum, Versionszeichen „build 27+35“ | Zielplattform JDK 27 |
| Oracle Java Blog (15.09.2026): The Arrival of Java 27 | blogs.oracle.com | Verfügbarkeit von JDK 27; Updates bis März 2027 (keine Langzeitversion) | Zielplattform |

Projektinterne Grundlage: Auftrag „Masterprompt Verkehrssimulation JDK 27“ mit Interviewregister 01–100 [I]. Ein älterer
Entwurf mit Quellenverweisen lag nicht vor; es wurde daher nichts daraus übernommen.
