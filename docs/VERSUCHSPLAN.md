# Versuchsplan: feste gegen adaptive Ampelsteuerung (Stand S17)

Dieses Dokument beschreibt die wiederholbaren Vergleiche aus Abschnitt 9.3 des Auftrags. Alle Werte stammen aus den
gespeicherten Auswertungen in `docs/ergebnisse/` und lassen sich dort nachprüfen. Jede Datei enthält je Startwert beide
vollständigen Einzelläufe mit Stichproben, Messfenster, Kennzahlen, Einzelwerten und Zeitreihen. Die Ergebnisse
gelten für dieses Modell und diese Referenzstadt. **Sie beweisen keine allgemeine Überlegenheit einer Steuerungsart.**

## 1 Forschungsfrage

> Wie verändert sich die verkehrsbedingte Wartezeit je abgeschlossener Fahrt, wenn unter identischer vorbereiteter
> Nachfrage die Ampelsteuerung von fest auf adaptiv wechselt? Haupt- und Nebenrichtung an A3 getrennt.

Die Hauptkennzahl ist die durchschnittliche Wartezeit je Fahrt der Hauptstichprobe. Die Nebenkennzahlen sind
Fahrzeit, Wartezeit und Rückstau je Richtung an A3, Durchsatz, streckengewichtete Geschwindigkeit sowie Grün- und
Ruhezeiten. Je nach Versuch kommen Umleitungen, Anfahrtszeiten und Platzmachen hinzu.

## 2 Gemeinsamer Aufbau

| Merkmal | Festlegung |
|---|---|
| Karte | Referenzstadt (eingebaute Karte), Vergleichskreuzung **A3**: Hauptachse A2–A3–A4, Nebenrichtung B2–A3–C1 |
| Zeit | Start 06:00 Uhr, Aufwärmen 600 s, Messfenster **[06:10, 07:10)** = Tick [600, 4200), Lauf endet bei Tick 4200 |
| Flotte | 30 Fahrzeuge der Referenzmischung, alle zu Beginn abgestellt; vier Einsatzfahrzeuge, Busse und Straßenbahn an ihren Endpunkten, Fahrräder an Wohnorten; 12 Personen zu Fuß (schwacher Verkehr: 4) |
| Nachfrage | vorbereiteter Fahrtenplan statt Tagesprofil-Zufall (eigener Zufallsstrom `Startwert + 7 000 019`): Anforderungen alle 10–30 s im Muster 3 × Hauptrichtung : 1 × Nebenrichtung, 30 s Aufenthalt, jedes Fahrzeug pendelt zwischen zwei Zielen; schwacher Verkehr 60–150 s, abwechselnd |
| Fahrweise | alle Fahrzeuge regelkonform; Straßenlimits eingehalten |
| Startwerte | 42 (Referenz) sowie 43–46 als Wiederholungen |
| Einziger Unterschied | `config.signalMode` = `FIXED` bzw. `ADAPTIVE` für alle Anlagen, keine Überschreibung je Knoten |

**Gleicher Start.** Beide Läufe eines Paares entstehen aus derselben vorbereiteten Aufstellung (`Scenario`) über zwei
unabhängige Kopien. Der Fingerabdruck `startFingerprint` ist ein SHA-256 über Karte, Laufparameter ohne
Ampelsteuerung, Flotte, Aufstellung, Wetter, Ereignisse, vorbereitete Werte, Fußverkehr, Fahrtenplan und Messfenster.
Er steht in jedem Ergebnis und ist für beide Läufe gleich. `Comparison.pair` verweigert ein Paar mit
unterschiedlichem Fingerabdruck, Startwert, Fenster oder gemischter Steuerung („Nicht vergleichbar: …“). Beide Läufe
wärmen gleich lange unter ihrer eigenen Steuerung auf.

**Gleiche Zufallsversuche.** Für die Versuche mit Zufallsunfällen gilt `accidentDraws = PREPARED`: Der Versuchswert
für (Startwert, Zeitpunkt, Straße) ist eine feste Funktion und nicht die nächste Zahl eines Stroms. Beide Läufe sehen
an derselben Stelle zur selben Zeit denselben Wert, auch wenn sich der Verkehr vorher unterscheidet. Eine Liste mit
Leseindex ist daher nicht nötig.

## 3 Messvertrag

| Regel | Festlegung |
|---|---|
| Zeitstempel | Ereignisse tragen das Ende ihrer Sekunde (Tick + 1); zugeordnet wird halboffen `from ≤ t < to` |
| Hauptstichprobe | Fahrten mit Beginn **und** Ankunft im Fenster. Fahrten aus der Aufwärmphase, am Ende laufende und abgebrochene Fahrten werden getrennt gezählt |
| Wartezeit | verkehrsbedingt: Zeit unter 0,5 m/s ohne Halt am Ziel und an Haltestellen |
| Durchfahrt | gezählt, wenn das Fahrzeug die Fahrbeziehung vollständig geräumt hat (einmal je Fahrzeug und Knoten); Richtung nach der Zufahrtsstraße (Hauptachse aus der Knotengeometrie) |
| Wartezeit je Richtung | Wartezeit auf der Zufahrt seit Einfahrt in die Zufahrtsstraße, je Durchfahrt |
| Rückstau | am Ende jeder Sekunde je Zufahrt die lückenlose Reihe stehender Fahrzeuge ab der Haltelinie (erstes Fahrzeug höchstens 15 m vor der Linie, Lücken höchstens 8 m). Länge von der Linie bis zum Heck des letzten Fahrzeugs; Kennzahl ist der Höchstwert im Fenster |
| Straßeneinfahrt | wenn die Front eine neue gerichtete Straße erreicht |
| Geschwindigkeit | streckengewichtet: 3,6 × Σ gefahrene Meter ÷ Σ aktive Fahrzeugsekunden (Halt an Haltestellen zählt nicht als aktiv). Beide Summen stehen als Zeitreihen `DISTANCE` und `ACTIVE_TIME` in der Datei |
| Grünzeiten | je Grünstufe einer Anlage: leer, wenn in der Stufe kein Fahrzeug einfuhr. Ruhe = Sekunden der adaptiven Alles-Rot-Ruhe ohne Anforderung |
| Differenz | `adaptiv − fest` in der Einheit der Kennzahl. Prozent = 100 × Differenz ÷ fest, nur bei festem Wert ≠ 0. Der Hinweis nennt den Grund bei fehlender Stichprobe und bei unterschiedlichen Fallzahlen, worüber gemittelt wurde (z. B. „Mittel über 191 (fest) bzw. 192 (adaptiv) Fahrten der Hauptstichprobe“) |
| Zusammenfassung | je Kennzahl Mittelwert, kleinste und größte Paardifferenz über die Startwerte; jedes Paar bleibt einzeln sichtbar |

## 4 Versuche

| Schlüssel | Versuch | Fahrzeuge | Störung |
|---|---|---|---|
| `schwach` | Schwacher Verkehr | 15, Anforderungen alle 60–150 s | keine |
| `hauptachse` | Hauptachse und Nebenstraße | 30, alle 10–30 s, 3 : 1 | keine |
| `baustelle` | Baustelle und Umleitung | wie Hauptachse | Sperrung A2-A3 von 06:25 bis 06:40 (Tick 1500, 900 s); legale Alternative über A2 → B1 → B2 → A3 |
| `wetter-einsatz` | Wetter und Einsatz | wie Hauptachse | Nebel ab 06:20 (Wetterplan), vorgeplanter Unfall auf A4-A3 bei 60 m ab 06:30 (Schwere mittel), Zufallsunfälle an |
| `zufallsunfaelle` | Hauptachse mit Zufallsunfällen | wie Hauptachse | Zufallsunfallmodell an, vorbereitete Versuchswerte |

## 5 Durchführung

**Automatisch.** Menü „Auswertung → Automatischer Vergleich …“ (Versuch und Startwerte wählen) oder über die
Kommandozeile:

```sh
java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42-46 --save-result docs/ergebnisse/vergleich-hauptachse-42-46.json
```

Rechenzeit im Container: etwa 6–14 s je Paar, wenn die Versuche einzeln laufen.

**Manuell.** „Auswertung → Vergleichslauf vorbereiten …“ lädt denselben vorbereiteten Start (Versuch, Startwert,
Steuerung). „Bis Messende rechnen“ rechnet ohne Wiedergabetakt bis Tick 4200. Danach „Datei → Ergebnis speichern …“,
dasselbe mit der anderen Steuerung, dann „Auswertung → Ergebnisse vergleichen (fest/adaptiv) …“ mit beiden Dateien.
Während des Laufs darf man Tempo, Fenstergröße und Ansicht ändern.

**Nachweis der Gleichheit.** Der Test „manueller Lauf über die Steuerung = automatischer Lauf“ rechnet über den
Controller mit Wiedergabetempo und Vorspulen. Sein Ergebnis gleicht dem automatischen Lauf Byte für Byte (ohne
`savedAt`/`program`). Ein Kontrolltest vergleicht nach Tempowechsel und Einzelschritten den vollständigen Zustand mit
einem Lauf ohne Darstellung. Ein zweiter Durchlauf desselben Vergleichs ergibt identische Dateien.

## 6 Ergebnisse (Startwerte 42–46)

Spalten „fest“ und „adaptiv“: Spannweite der Einzelwerte über die fünf Startwerte. „Differenz“: Mittel der
Paardifferenzen `adaptiv − fest`, in Klammern kleinste und größte Paardifferenz.

**Neu berechnet in S16.** Alle fünf Dateien wurden mit Programmstand `0.16.0-S16` unter JDK 27 neu erzeugt. Grund sind
zwei Modellkorrekturen (Abschnitt 7.2). Erstens bremst die Vorausschau auf niedrigere Kurven- und Knotenlimits jetzt
verbindlich. Zweitens entscheidet ein Fahrzeug vor einem geschlossenen Fußgängerübergang nur dann zu halten, wenn es mit
der Betriebsbremse anhalten kann. Vorher lagen 22,5 %
der Kreuzungssekunden über dem Kurven- oder Knotenlimit, mit bis zu +20,8 km/h; jetzt 0 % (Abschnitt 7.2). Dadurch
verschieben sich alle Werte leicht. Die Vorzeichen der Hauptaussagen bleiben gleich (S15 → S16: Ø Wartezeit
Hauptachse −7,75 s → −7,79 s). Die S15-Dateien sind nicht mehr im Projekt; ihre Werte stehen in der Fortschrittsdoku.
Neu ist die Kennzahl `violations` (Regelverstöße aus Fehlverhaltensprofilen). Sie ist in allen 50 Läufen 0, weil alle
Fahrzeuge regelkonform fahren.

**Neu gespeichert in S17.** Die fünf Dateien tragen jetzt den Programmstand `Verkehrssimulation 1.0.0`. Das Modell ist
unverändert, alle Werte dieses Abschnitts sind gleich wie in S16. Neu sind die Kennzahlen `mainWaitTotal` und
`sideWaitTotal`: Summe der Wartezeiten aller Durchfahrten je Richtung im Fenster (Mittel × Durchfahrten). Daraus folgt,
wie sich die eingesparte Wartezeit auf die Richtungen verteilt. Im Versuch Hauptachse stellt die Nebenrichtung 26,2 % der
festen Durchfahrten (231 von 880) und erhält 65,7 % der Abnahme. Bei schwachem Verkehr sind es 54,5 % und 85,5 %.
Alle Versuche, die Rechenregel und die Lesart stehen in `docs/ESSAYGRUNDLAGE.md` Abschnitt 5.2. Der Test `dokumentation`
rechnet sie aus den Dateien nach.

### 6.1 Hauptachse und Nebenstraße (`vergleich-hauptachse-42-46.json`)

| Kennzahl | fest | adaptiv | Differenz |
|---|---|---|---|
| Ø Wartezeit je Fahrt (Hauptkennzahl) | 9,4–11,9 s | 1,8–3,1 s | **−7,79 s** (−10,12 … −6,69) |
| Ø Fahrzeit | 109,2–115,0 s | 99,9–103,0 s | −10,32 s (−14,53 … −6,66) |
| Ø Wartezeit Hauptrichtung A3 | 3,0–4,4 s | 0,7–1,2 s | −2,61 s (−3,75 … −1,83) |
| Ø Wartezeit Nebenrichtung A3 | 10,5–16,0 s | 0,8–1,4 s | −12,76 s (−14,90 … −9,74) |
| Längste Wartezeit Hauptrichtung A3 | 20,1–24,8 s | 13,1–16,2 s | −8,10 s (−11,60 … −6,10) |
| Längste Wartezeit Nebenrichtung A3 | 40,3–41,4 s | 6,4–16,2 s | −30,42 s (−35,00 … −24,10) |
| Rückstau Hauptrichtung A3 | 26,5–26,6 m | 26,5–33,3 m | +1,35 m (−0,03 … +6,78) |
| Rückstau Nebenrichtung A3 | 26,3–40,5 m | 26,2–26,3 m | −7,04 m (−14,32 … 0,00) |
| Längste Wartezeit einer Fahrt | 43,0–47,1 s | 14,8–99,6 s | +14,82 s (−32,30 … +56,50) |
| Abgeschlossene Fahrten | 187–197 | 188–199 | +1,4 (0 … +3) |
| Durchsatz (Ankünfte im Fenster) | 194–203 | 194–205 | +1,0 (−1 … +3) |
| Wartende am Messende | 0–3 | 0 | −2,0 |
| Geschwindigkeit (streckengewichtet) | 28,0–29,0 km/h | 31,8–32,3 km/h | +3,41 km/h (+2,82 … +4,25) |
| Grünzeiten ohne Einfahrt an A3 | 12–21 von 104 | 0 | −14,6 |
| Alles-Rot-Ruhe an A3 | 0 s | 1 128–1 287 s | +1 193 s |
| Regelverstöße | 0 | 0 | 0 |

Bei dieser Nachfrage verkürzt die adaptive Steuerung die mittlere Wartezeit in allen fünf Paaren. Am stärksten
profitiert die Nebenrichtung. Grün gibt es nur auf Anforderung, also entfallen leere Grünzeiten, und die Nebenrichtung
wartet nicht mehr auf den festen Umlauf von 70 s. Der Durchsatz bleibt praktisch gleich, weil die Nachfrage unter der
Kapazität liegt. Die **längste** Wartezeit einer Fahrt ist dagegen in drei von fünf Paaren adaptiv länger. Das liegt
an der Routenwahl (Abschnitt 7.1), nicht an der Kreuzung A3.

### 6.2 Schwacher Verkehr (`vergleich-schwach-42-46.json`)

| Kennzahl | fest | adaptiv | Differenz |
|---|---|---|---|
| Ø Wartezeit je Fahrt | 8,2–11,0 s | 1,4–4,1 s | −6,82 s (−9,52 … −4,34) |
| Ø Fahrzeit | 99,1–105,1 s | 100,5–111,7 s | **+4,22 s** (−0,88 … +11,41) |
| Ø Wartezeit Neben / Haupt A3 | 10,6–14,9 / 1,7–4,4 s | 0,0 / 0,0–0,9 s | −12,76 / −2,56 s |
| Rückstau Neben / Haupt A3 | 26,3–33,2 / 16,8–19,3 m | 0 / 0 m | −27,72 / −18,78 m |
| Durchfahrten an A3 | 38–42 | 27–32 | −10,0 |
| Grünzeiten ohne Einfahrt an A3 | 67–70 von 104 | 0 | −68,2 |
| Alles-Rot-Ruhe an A3 | 0 s | 2 960–3 060 s | +2 999 s |

Bei fester Steuerung bleiben rund zwei Drittel der Grünzeiten leer. Adaptiv werden Phasen ohne Anforderung
übersprungen: Die Anlage ruht rund 83 % des Fensters in Alles-Rot und schaltet erst, wenn jemand kommt. An A3 wartet
adaptiv praktisch niemand. Trotzdem ist die mittlere Fahrzeit adaptiv in drei von fünf Paaren deutlich länger, und an
A3 fahren rund 10 Fahrzeuge weniger durch, weil ein Teil der Fahrten über andere Knoten ausweicht (Abschnitt 7.1).

### 6.3 Baustelle und Umleitung (`vergleich-baustelle-42-46.json`)

| Kennzahl | fest | adaptiv | Differenz |
|---|---|---|---|
| Ø Wartezeit je Fahrt | 9,7–16,5 s | 2,5–7,4 s | −7,13 s (−9,65 … −2,74) |
| Ø Fahrzeit | 113,7–123,1 s | 104,4–109,8 s | −10,20 s (−13,32 … −5,22) |
| Ø Wartezeit Neben / Haupt A3 | 11,1–15,0 / 2,9–4,8 s | 0,3–1,9 / 0,9–1,3 s | −12,07 / −2,60 s |
| Längste Wartezeit einer Fahrt | 43,0–893,2 s | 65,0–885,5 s | +189,28 s (−25,10 … +842,40) |

- **Sperrung:** Von 06:25 bis 06:40 fährt kein Fahrzeug neu in A2-A3 ein. Danach wird der Abschnitt wieder befahren
  (Test „Baustelle“).
- **Ausweichroute:** A2 → B1 → B2 → A3. Fest werden A2-B1 und B1-B2 je 20–29-mal befahren statt 6–16-mal ohne
  Baustelle, adaptiv 16–19-mal statt 0–2-mal. A2-A3 wird fest 44–55-mal statt 59–69-mal befahren, adaptiv 56–59-mal
  statt 74–85-mal.
- **Zusatzaufwand** gegenüber „Hauptachse“ mit gleichem Startwert: Ø Fahrzeit fest +5,6 s (+4,5 … +8,1), adaptiv +5,8 s
  (+3,9 … +9,3); Ø Wartezeit fest +1,4 s, adaptiv +2,1 s.
- **Umleitungen:** Bei Sperrbeginn wird höchstens ein Fahrzeug umgeleitet: fest in drei Startwerten (43: V19 ab B2;
  44 und 45: V14 ab A2), adaptiv in zwei (44 und 45: V14 ab A2). Spätere Fahrten planen die Sperrung von Beginn an ein.
- **Nachwirkung:** In Startwert 45 (beide Steuerungen) und 44 (adaptiv) steht V19 rund 868–893 s vor der Sperre bis zur
  Freigabe. Es hatte vor 06:25 die Route über B1-A2-A3 gewählt. Bei Sperrbeginn gab es von B1 aus keinen legalen
  Ersatzweg ohne Wenden (Protokoll: „kein legaler Ersatzweg – wartet vor der Sperre“). Das bestimmt die längste
  Wartezeit. Nach der 3/30/5-Regel entsteht kein Stau, weil nur ein Fahrzeug wartet.

### 6.4 Wetter und Einsatz (`vergleich-wetter-einsatz-42-46.json`)

| Kennzahl | fest | adaptiv | Differenz |
|---|---|---|---|
| Ø Wartezeit je Fahrt | 8,9–11,1 s | 2,8–4,4 s | −7,10 s (−8,30 … −5,87) |
| Ø Fahrzeit | 133,2–137,2 s | 128,0–132,7 s | −5,30 s (−6,71 … −3,16) |
| Geschwindigkeit | 22,6–23,1 km/h | 24,2–24,6 km/h | +1,68 km/h |
| Ø Anfahrtszeit der Einsatzfahrzeuge | 70,0–94,0 s | 70,0–167,3 s | **+15,27 s** (−15,67 … +97,00) |
| Behinderte Anfahrten | 0–1 | 0 | −0,2 |
| Platzmachen (Vorgänge) | 1–2 | 2–3 | +0,4 |

- Nebel senkt die Geschwindigkeit gegenüber „Hauptachse“ um etwa 6 km/h (fest) bzw. 7,5–8 km/h (adaptiv). Die
  Fahrzeiten steigen fest um 22–26 s, adaptiv um 28–31 s.
- Der Unfall wird ab 06:30 fällig und beim nächsten Fahrzeug an der Stelle ausgelöst (Tick 1800–1853). Ort, Ursache
  und Schwere sind in beiden Läufen gleich; das beteiligte Fahrzeug kann wechseln (Startwert 44: V8 fest, V17
  adaptiv). Polizei, Rettungswagen und Abschleppdienst kommen in allen Läufen an; keine Einsatzart bleibt offen.
- Jedes Platzmachen ist mit Ursache gespeichert, z. B. „macht Platz für V27 (Rettungsgasse, rückt nach links; erkannt
  über Martinshorn, 90 m)“ oder „kein Platz zum Ausweichen für V30 – fährt zur nächsten Ausweichstelle“.
- **Umweg in Startwert 44 (adaptiv):** Polizei und Rettungswagen brauchen 200 s bzw. 210 s statt 56 s bzw. 63 s. Sie
  fahren über B3–B2–A3–A4 und den Ring zurück zu A4-A3, statt direkt über B3–A4 (Abschnitt 7.1). In den übrigen vier
  Startwerten ist die Anfahrt adaptiv höchstens 3 s länger oder kürzer. Startwert 46: Polizei 64 s statt 84 s.
  Startwert 43: fest wird der Rettungswagen behindert. In S15 trat der Umweg noch in zwei Startwerten auf (44 und 45).
- Erwartete Zahl zusätzlicher Zufallsunfälle im Fenster (Summe der p): 0,07–0,10; ausgelöst wurde keiner.

### 6.5 Hauptachse mit Zufallsunfällen (`vergleich-zufallsunfaelle-42-46.json`)

In keinem der zehn Läufe wird ein Zufallsunfall ausgelöst. Je Lauf gibt es 246–274 gültige Versuche. Die Summe der
Auslösewahrscheinlichkeiten liegt bei 0,036–0,047, rechnerisch also etwa ein Zufallsunfall in 25 Läufen
(p = min(0,02; 0,004 × Dichte × Wetterfaktor) nach Abschnitt 6.6.1). Alle übrigen Werte gleichen „Hauptachse“. Die
Versuchswerte sind in beiden Läufen eines Paares an derselben Stelle gleich (Test). Für eine Aussage über
Unfallwirkungen bräuchte man deutlich mehr Startwerte; aussagekräftiger ist der vorgeplante Unfall in 6.4.

## 7 Modellwirkungen und Grenzen

### 7.1 Routenwahl nach der Rotzeit-Schätzung

Die Routensuche schlägt für eine Ampel die geschätzte Zeit bis Grün auf (Auftrag, Abschnitt 5.4.1). Bei adaptiver
Steuerung ist das der Mittelwert der letzten bis zu fünf Rotzeiten dieser Bewegung, abzüglich der bereits verstrichenen
Rotzeit; ohne Vorgeschichte 20 s. Bei seltener Anforderung enthalten diese Rotzeiten lange Ruhe- und Grünzeiten der
anderen Richtung. Die Schätzung ist dann weit höher als die tatsächliche Wartezeit, weil die Anlage auf Anforderung
schnell schaltet. Folgen in den Messungen:

- Fahrten meiden adaptiv gesteuerte Nebenzufahrten und nehmen Umwege (schwacher Verkehr: 10 Durchfahrten weniger an
  A3, Fahrzeit im Mittel +4,2 s).
- Auf Umwegen entstehen längste Wartezeiten einer Fahrt von rund 100 s. Beispiel Startwert 42 adaptiv: V17 (Fahrt
  F188) wartet 97,6 s auf dem Umweg W2-B2 → B3–A4 → C2-Z. Davon entfallen 33 s auf das Folgen hinter Linienbus V21 und
  61 s auf den Zebrastreifen Markt, wo es dahinter keinen Platz gibt und Personen queren (Probe S16).
- In der Baustelle führt der Umweg über B1-A2 in die Sperre (6.3).
- Bei Einsatzfahrten kostet der Umweg etwa 145 s (6.4, Startwert 44), obwohl Einsatzfahrzeuge Ampelpriorität
  anfordern.

Die Regel ist so umgesetzt, wie der Auftrag sie vorgibt; ein Versuch, sie zu ändern, widersprach dem festgelegten
Verhalten „ohne Vorgeschichte 20 s“ (Test der adaptiven Steuerung) und wurde zurückgenommen. **Offene Teamentscheidung
(seit S15, in S16 nicht beantwortet, daher unverändert):** Denkbar wäre, nur Rotzeiten mit Anforderung zu mitteln oder
für Einsatzfahrten mit Sondersignal den Signalzuschlag auf die Räumzeit zu begrenzen. Beides wäre eine dokumentierte
Abweichung vom Auftrag und würde alle Werte dieses Dokuments ändern.

### 7.2 Weitere Grenzen

- **Kein Stau nach 3/30/5:** Bei dieser Nachfrage entsteht in keinem Lauf ein Stau im Sinne der Regel. Der Rückstau
  wird deshalb als stehende Reihe an der Haltelinie gemessen (rund 3–5 Fahrzeuge).
- **Verbindliche Limitvorausschau (S16):** Ein Fahrzeug bremst vor einer Kurve oder Knotenfahrt mit niedrigerem
  Limit so, dass es dieses Limit an deren Beginn erreicht (höchstens Betriebsbremsung). Vorher war die Vorausschau nur
  ein weicher Zielwert im Folgemodell. Gefunden wurde der Fehler, als ein regeltreuer Lkw in einem Lehrlauf mit
  34 km/h auf einer 30-km/h-Straße als „zu schnell“ gemeldet wurde. Probe Hauptachse 42 fest: vorher 22,5 % der
  Kreuzungssekunden mehr als 1 km/h über dem Limit, jetzt 0 %. Die mittleren Fahrzeiten steigen dadurch um etwa 2–3 s.
- **Haltentscheidung am Fußgängerübergang (S16):** Vor einer Fußgängerampel, die nicht Grün zeigt, oder einem
  Zebrastreifen mit Vorrang entscheidet ein Fahrzeug beim ersten Mal nur dann zu halten, wenn es mit der Betriebsbremse
  samt einem Subschritt Weg vor der Haltelinie steht. Sonst fährt es noch über den Übergang, und die Personen warten.
  Wer schon für den Übergang bremst, bleibt bei der Entscheidung. Vorher genügte eine knappere Regel; im Referenztag
  (10 h) erzwang sie an der Fußgängerampel Zentrum auf A3-A4 eine Bremsung mit 2,63 m/s² bei 2,4 m/s² Betriebsbremse
  (Linienbus). Jetzt gibt es dort keine Notbremsung mehr. Die Korrektur verschiebt Werte auf der Hauptachse geringfügig
  (Ø Wartezeit Hauptachse −7,88 s → −7,79 s).
- **Nachfrage unter der Kapazität:** Der Durchsatz unterscheidet sich höchstens um drei Fahrten. Ein Vergleich unter
  Überlast (z. B. hohe Nachfrage aus Abschnitt 6.6) ist nicht Teil dieses Plans.
- **Fünf Startwerte:** Die Spannweiten zeigen die Streuung. Fünf Paare reichen nicht für Konfidenzaussagen, sie zeigen
  aber, ob ein Vorzeichen stabil ist (Ø Wartezeit: in allen 25 Paaren negativ) oder wechselt (längste Wartezeit,
  Anfahrtszeit).
- **Ein Modell, eine Stadt:** Fahrverhalten, Signalprogramme (Umlauf 70 s, Gelb 3 s, Alles-Rot 2 s) und Sensoren sind
  vereinfacht. Die Ergebnisse taugen für den Vergleich innerhalb des Modells, nicht als Prognose für reale Kreuzungen.

## 8 Nachprüfen

Laden in der Anwendung über „Datei → Ergebnis öffnen …“ zeigt die Vergleichsansicht: Paartabelle je Startwert mit
beiden Werten, Differenz, Prozent, Fallzahlen und Hinweis; Zusammenfassung; überlagerte Zeitreihen; Kreuzungstabellen.
Eine Differenz lässt sich aus den Einzelläufen nachrechnen, z. B. mit Python:

```python
import json
c = json.load(open("docs/ergebnisse/vergleich-hauptachse-42-46.json"))["comparison"]
p = c["pairs"][0]
m = lambda r, i: next(x["value"] for x in r["metrics"] if x["id"] == i)
print(m(p["adaptive"], "averageWaitingTime") - m(p["fixed"], "averageWaitingTime"))   # = differences[…].difference
w = [t["waitingSeconds"] for t in p["fixed"]["samples"]["completed"]]
print(sum(w) / len(w))                                                                  # = Kennzahl averageWaitingTime (fest)
s = lambda mode, i: sum(m(q[mode], i) for q in c["pairs"])
dn = s("fixed", "sideWaitTotal") - s("adaptive", "sideWaitTotal")
dh = s("fixed", "mainWaitTotal") - s("adaptive", "mainWaitTotal")
print(dn / (dn + dh))                                                                   # Anteil der Nebenrichtung an der Abnahme (S17)
```
