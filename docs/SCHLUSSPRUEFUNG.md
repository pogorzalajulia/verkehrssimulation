# Schlussprüfung unter JDK 27 (Stand S17)

Dieses Dokument enthält die Schlussprüfung nach Abschnitt 12.3 des Auftrags. Alle Schritte liefen am 21./22.11.2026 aus einem frischen
Build unter **OpenJDK 27.0.1.1** im Cloud-Container (Linux, virtuelle Anzeige Xvfb). Jeder Prüffall nennt
Anfangsszenario, auslösenden Befehl, erwarteten Zustand und tatsächliches Ergebnis. Die Zuordnung jedes Interviewpunkts
und Katalogeintrags zu Komponente und Nachweis steht in `docs/VOLLSTAENDIGKEIT.md`.

**Wiederholen.** Die Vorführung ist als Programm im Testordner hinterlegt und läuft mit echtem Fenster:

```sh
scripts/build.sh
java -cp build/main:build/test de.verkehrssimulation.ui.view.Vorfuehrung vorfuehrung-ausgabe
```

(Windows: `;` statt `:` im Klassenpfad.) Es schreibt dieselben Bilder und das Protokoll `vorfuehrung.txt`. Das Protokoll
dieses Laufs liegt in `docs/nachweise/S16_vorfuehrung.txt`. Zwei Läufe ergaben identische Protokolle bis auf Pfade. Die
Spalte „von Hand“ nennt den Bedienweg ohne das Programm.

## 1 Frischer Build

**Wiederholt in S17 (22.11.2026)** mit dem Endstand 1.0.0: `verkehrssimulation_S17.zip` in `…/prüf ordner s17/` entpackt
(kein `build/`), `scripts/build.sh` ohne `LANG`/`LC_ALL`: 0 Fehler, 0 Warnungen, **296 bestanden, 0 gescheitert**
(Ausgabe in `docs/nachweise/S17_build_jdk27.txt`); Teststarter mit `en US` und `fr FR` je 296 bestanden, 0 gescheitert.
Die Tabelle unten ist der Lauf aus S16.

| Schritt | Befehl | Ergebnis |
|---|---|---|
| Umgebung | `java -version`, `javac -version` | `openjdk version "27.0.1.1" 2026-11-17`, `OpenJDK Runtime Environment (build 27.0.1.1+4-1-26.10.1-Ubuntu)`, `javac 27.0.1.1` |
| Paket entpacken | `verkehrssimulation_S16.zip` in einen Ordner mit Umlaut und Leerzeichen (`…/prüf ordner s16/`), ohne `LANG`/`LC_ALL` | Ordner ohne `build/` |
| Build und Tests | `scripts/build.sh` (ohne Überschreibung, also `--release 27`, `-Xlint:all`) | 0 Fehler, 0 Warnungen; **291 bestanden, 0 gescheitert**; Ausgabe in `docs/nachweise/S16_build_jdk27.txt` |
| Gebietsschemata | Teststarter mit `-Duser.language=en -Duser.country=US` und `fr FR` (Zeichensatz wie in `build.sh`: `LC_ALL=C.UTF-8`) | je 291 bestanden, 0 gescheitert |
| Start | `java -cp build/main de.verkehrssimulation.app.Main` (wie `scripts/run.sh`), unter Xvfb | Fenster läuft ohne Ausnahme, bis es nach 8 s beendet wird; die Einstiegskarte erscheint pausiert (Bild `docs/bilder/s16_1_einzelschritt.png` aus der Vorführung) |
| Start ohne Fenster | `… Main --headless 120` | „Szenario einstieg-m3, 120 s simuliert …, Fahrten: 15 abgeschlossen, Ø Fahrzeit 0:38, Ø Wartezeit 0,0 s; Kontakte (Kollisionen): 0“ |

## 2 Vorführfolge

### 2.1 Einstieg

| Anfangsszenario | Befehl | Erwartet | Tatsächlich |
|---|---|---|---|
| Einstiegskarte (M3), 06:00:00, pausiert | V1 auswählen, dreimal „Einzelschritt“ (Taste Punkt) | Uhr je +1 s, 10 Subschritte je Schritt | Tick 0 → 1 → 2 → 3, Uhr 06:00:00 → 06:00:01 → 06:00:02 → 06:00:03, „10 Subschritte/s“ |
| dto. | V1 und V2 verfolgen (weiter rechnen) | V1 fährt die fest vorgegebene Strecke W-K → K-O, V2 eine berechnete Route zum Ziel | V1: `[W-K, K-O]` „[feste Strecke]“, an Ziel Ost nach 0:38; V2: `[S-K, K-N]` „[berechnet]“, an Ziel Nord nach 0:31; je 0 s verkehrsbedingt gewartet |

Von Hand: Szenario „Einstiegskarte (M3)“, auf V1 klicken, Punkt-Taste dreimal, dann Start. Bild:
`docs/bilder/s16_1_einzelschritt.png`.

### 2.2 Stadtverkehr

| Anfangsszenario | Befehl | Erwartet | Tatsächlich |
|---|---|---|---|
| Referenzstadt – Linienbetrieb (S12), 07:00 | Flotte ansehen, fahrende Fahrzeuge je Typ anklicken | alle zehn Typen erkennbar | Pkw V1–V15, Lkw V16–V18, Motorrad V19–V20, Linienbus V21–V22, Straßenbahn V23, Fahrrad V24–V26, Polizei V27, Feuerwehr V28, Rettungswagen V29, Abschleppfahrzeug V30; je eine Aufnahme im laufenden Programm: `docs/bilder/s16_2_typen.png` (Einsatzfahrzeuge aus 2.3 bei Einsatzfahrt) |
| dto., Tick 145 | Linienbus V21 auswählen | Fahrgastwechsel an der Haltestelle mit Haltedauer | „Fahrgastwechsel an Zentrum: 0 aus, 4 ein (16 s) – Abfahrt frühestens 07:02:38“; „Buslinie 1 (Ring Südplatz) · 4/60 Fahrgäste“ (`s16_2_haltestelle.png`) |
| dto., Tick 229 | Kreuzung A4 ansehen, V8 auswählen | Querverkehr wartet, bis das lange Fahrzeug die Kreuzung ganz geräumt hat | V8 richtet sich nach „Kreuzung A4: V17 fährt links von RW-A4“. Lkw V17 ist 12 m lang, seine Front steht bei Tick 229 schon 3,6 m und bei Tick 230 9,3 m auf A4-C2, das Heck ist noch auf der Kreuzung. Erst bei Tick 231 (Front 15,8 m, Heck 3,8 m hinter der Kreuzung) ist V8 frei (`s16_2_raeumen.png`) |
| dto., Tick 280 und 283 | Zebrastreifen Markt, Lkw V17 auswählen | Fahrzeug hält für wartende, dann querende Person | Tick 280: „Zebrastreifen Markt: Person will queren (Vorrang)“; Tick 283: „1 Person(en) queren“; V17 steht 42,1 m auf C2-Z (`s16_2_zebra_wartet.png`, `s16_2_zebra_quert.png`) |

### 2.3 Störung und Rettung

**Anfangsszenario:** Referenzstadt – Einsätze mit Ampelpriorität (S11), 08:00, mit vorbereitetem schwerem Unfall auf A3-A4.
**Befehl:** Start bzw. „Bis Tick 483 rechnen“. **Erwartet:** neue Sperrgründe, Umleitungen, Zuteilung aller vier
Einsatzarten, Platzmachen; Freigabe erst nach der letzten Aufgabe.

| Zeit (Tick) | Tatsächlich (Protokoll) |
|---|---|
| 08:02:12 (132) | „E1 Unfall (Szenario, schwer): V21 auf A3-A4-0 bei 97 m – Fahrt unterbrochen, Aufgaben: Polizei, Feuerwehr, Rettungswagen, Abschleppdienst“ |
| 08:02:13 (133) | Sperrfläche „A3-A4-0 gesperrt 76–118 m; A3-A4-1 gesperrt 76–118 m“, Aufgaben warten aufeinander; Alarmierung E1 |
| 08:02:14 (134) | Umleitungen V14 und V25 „wegen Sperrung auf A3-A4 … ohne Ersparnisschwelle; ab A2: … A3-B2 → B2-B3 → B3-A4 …“; Zuteilung Polizei V27 und Rettungswagen V29 (geschätzt 61 s), Feuerwehr V28 und Abschleppdienst V30 (geschätzt 120 s); V27, V28 rücken mit Blaulicht und Martinshorn aus (V29 bei 137, V30 bei 138) |
| 08:03:00–08:05:17 | Einsatzanforderungen an A3/A4 für die jeweilige Richtung vorgemerkt (Ampelpriorität) |
| 08:03:20 (200) | Polizei V27 am Anfahrtspunkt nach 68 s → **Absichern 201–246** |
| 08:03:54 (234) | „V5 macht Platz für V28 (am rechten Rand; erkannt über Martinshorn, 212 m)“ (`s16_3_platzmachen.png`); ebenso V12 (258), V6 (270) für V30 |
| 08:04:02 (242) | Rettungswagen V29 nach 110 s → **Versorgen 246–336** |
| 08:05:01 (301) | Feuerwehr V28 nach 169 s, „Anfahrt behindert, letzte Meter zu Fuß“ → **Bergen 302–422** |
| 08:05:30 (330) | Abschleppdienst V30 nach 198 s → **Räumen 422–482** |
| 08:08:02 (482) | „E1 … freigegeben bei t = 482 s nach Absichern 201–246 ✓, Bergen 302–422 ✓, Versorgen 246–336 ✓, Räumen 422–482 ✓; V21 aufgeladen“ – A3-A4 ist wieder frei (`s16_3_freigabe.png`) |

Ein zweiter vorbereiteter Unfall E2 (08:03:40, B1-B2) zeigt zugleich die Nichtverfügbarkeit: „Polizei offen – kein freier
Polizeiwagen“. **Rettungsgasse** (zweispurig): Szenario „Einsatzstrecke (S11)“, Tick 85–89: „V9, V8, V6 machen Platz für
V23 (Rettungsgasse, rückt nach rechts …)“, „V4, V5, V7 … rückt nach links“, erkannt über Martinshorn bei 286–300 m
(`s16_3_rettungsgasse.png`). Bild zu Alarmierung und Sperrung: `s16_3_alarm.png`.

Von Hand: Szenario „Referenzstadt – Einsätze mit Ampelpriorität (S11)“, Start, Ereignisliste und Protokoll beobachten,
V28 anklicken.

### 2.4 Editor und Speicherung

| Anfangsszenario | Befehl | Erwartet | Tatsächlich |
|---|---|---|---|
| Referenzstadt – Linienbetrieb, bis Tick 700 (07:11:40) gerechnet, pausiert | Karteneditor: Straße C2-Z löschen (Vorschau) | Vorschau nennt betroffene Linien, Haltestellen und Routen, ändert nichts | „Revision 1 → 2“, Straße C2-Z, Buslinie 1 entfällt mit Haltestellen h-markt, h-zentrum, h-suedost; „Fahrzeuge mit neuer Route: V22 … A3-A4 → A4-B3 → B3-B2 → B2-A3 → A3-C1“ |
| dto. | übernehmen | Karte Rev. 2, betroffene Route umgeplant | Karte Rev. 2; V22 vorher `[A3-A4, A4-C2, C2-Z, Z-C1]`, jetzt `[A3-A4, A4-B3, B3-B2, B2-A3, A3-C1]` (`s16_4_editor.png`) |
| Rev. 2, 3 Einzelschritte | „Datei → Stand speichern“ | Speichern beim nächsten vollständigen Tick, Datei geprüft | „Stand bei Tick 703 gespeichert; die Datei wurde gelesen, nachgerechnet und stimmt mit dem Lauf überein“ (256 KiB, `s16_4_gespeichert.png`) |
| Lauf weiter bis Tick 823 | „Datei → Stand öffnen“ mit der Datei, danach 120 Einzelschritte | die folgenden 120 s gleichen dem ununterbrochenen Lauf | geladen: Tick 703, Karte Rev. 2 (`s16_4_geladen.png`); **120 von 120 Tick-Prüfsummen identisch** (SHA-256 des vollständigen Zustandsabbilds je Tick) |
| Tick 823 | „Stand öffnen“ mit einer absichtlich halbierten Kopie | Fehlermeldung mit Stelle, aktiver Lauf unverändert | „Stand öffnen fehlgeschlagen – Syntaxfehler in stand-kaputt.json: Zeile 3665, Spalte 40: Zeichenkette ab Zeile 3665, Spalte 19 nicht beendet. Der aktive Lauf ist unverändert.“ Danach Tick 823, Prüfsumme unverändert (`s16_4_fehlerhafte_kopie.png`) |

Dieselbe Folge prüft der automatische Test `zustandsdatei` › „Prüfweg 4“.

### 2.5 Vergleich und Übergabe

| Anfangsszenario | Befehl | Erwartet | Tatsächlich |
|---|---|---|---|
| Versuch „Hauptachse und Nebenstraße“, Startwert 42 | `java -cp build/main de.verkehrssimulation.app.Main --compare hauptachse --seeds 42 --save-result paar-hauptachse-42.json` | gepaarter Lauf fest/adaptiv mit gleicher Ausgangslage | Status 0; Ausgangslage `9eb49193…` für beide Läufe |
| dto. | „Datei → Ergebnis öffnen …“ mit der Datei | absolute Werte, Differenz, Stichprobengröße, offene Fahrten | Ø Wartezeit je Fahrt 9,40 s (fest) / 2,54 s (adaptiv), Differenz −6,86 s (−73,0 %), je 194 Fahrten; Ø Fahrzeit 109,2 / 99,9 s (−9,37 s); am Messende laufende Fahrten 6 / 6; Nebenrichtung A3 12,9 / 1,3 s über 46 bzw. 40 Durchfahrten, Hinweis nennt die ungleichen Fallzahlen (`s16_5_vergleich.png`) |
| – | Umfang und Teststand nennen | – | S16: **25.368** Produktivzeilen in 191 Dateien, 291 Tests bestanden. S17 (Endstand): `cloc --include-lang=Java src/main/java` **25.371** Produktivzeilen in 191 Dateien; **296 bestanden, 0 gescheitert** |
| – | Übergabe | – | S17: `docs/UEBERGABE.md` (Start, Tests, Codestellen, Rückverfolgung), `docs/ESSAYGRUNDLAGE.md`, `docs/CODEBEISPIELE.md`; Szenen der Codebeispiele mit `… Vorfuehrung ausgabe codebeispiele` (Protokoll `docs/nachweise/S17_codebeispiele.txt`) |

Alle fünf Versuche mit fünf Startwerten: `docs/VERSUCHSPLAN.md` und `docs/ergebnisse/`.

## 3 Neuerungen aus S16 in der Oberfläche

| Anfangsszenario | Befehl | Erwartet | Tatsächlich |
|---|---|---|---|
| Fehlerszenario – zu schnell und Rotlichtverstoß (S16) | bis Tick 160, Motorrad V26 auswählen | Profil klar als Fehlverhalten bezeichnet, Verstöße protokolliert und gezählt | „Fahrprofil: Fehlverhalten: zu schnell (Straßenlimit × 1,2)“, 48 km/h auf B1-B2 (Limit 40); Protokoll „Fehlverhalten „zu schnell“: V26 fuhr auf A2-B1 bis 48 km/h bei 40 km/h“; Zähler: 4 × zu schnell, 1 × Rot missachtet (1 Absicht) (`s16_fehlverhalten.png`) |
| dto. | Sandbox „Neu:“ Profilauswahl | Fahrzeug mit gewähltem Profil hinzufügbar | Auswahl „regeltreu / vorausschauend / Fehlverhalten: zu schnell / Fehlverhalten: missachtet Rot“ (gleiches Bild) |
| dto. | „Lauf → Laufeinstellungen …“ | Stand- und Zeitabstand, Wetter manuell oder automatisch | Felder „Standabstand (m)“ 2, „Zeitabstand (s)“ 2, „Wetter: wie im Szenario …“ mit manuellen Wetterarten und „automatisch: Zufallswechsel alle 900 s“ (`s16_laufeinstellungen.png`) |
