# Umfangsmessung der Produktivzeilen

## Zählregel (Abschnitt 1.2)

* Gezählt werden **physische Java-Codezeilen** ausschließlich unter `src/main/java`.
* Nicht gezählt: Leerzeilen, reine Kommentarzeilen, Testcode (`src/test`), Build-Ausgaben, Daten,
  Ressourcen und Dokumentation. Eine Zeile mit Code **und** Kommentar zählt als Codezeile.
* Abnahmeziel „mehr als 16.000“ = **mindestens 16.001** Zeilen in der Spalte `code`.
* Werkzeug: `cloc --include-lang=Java src/main/java`, Spalte `code`. Die Software selbst hängt nicht
  von cloc ab.

## Messungen

| Datum | Stand | Werkzeug | Dateien | code | Kommentar | leer | Lücke zum Ziel |
|---|---|---|---:|---:|---:|---:|---:|
| 19.11.2026 | M3 (S01–S04) | cloc 1.96 (npm-Paket `cloc@2.11.0`), Linux | 68 | **4.844** | 687 | 771 | 11.157 |
| 19.11.2026 | M4 (S01–S06) | cloc 1.96, Linux | 78 | **6.443** | 936 | 962 | 9.558 |
| 19.11.2026 | S07 | cloc 1.96, Linux | 86 | **7.120** | 1.049 | 1.057 | 8.881 |
| 20.11.2026 | M5 (S01–S08) | cloc 1.96, Linux | 93 | **8.325** | 1.333 | 1.192 | 7.676 |
| 20.11.2026 | S09 | cloc 1.96, Linux | 103 | **9.703** | 1.566 | 1.356 | 6.298 |
| 20.11.2026 | S10 | cloc 1.96, Linux | 127 | **12.725** | 2.037 | 1.746 | 3.276 |
| 20.11.2026 | S11 | cloc 1.96, Linux | 133 | **14.811** | 2.342 | 1.962 | 1.190 |
| 20.11.2026 | S12 | cloc 1.96, Linux | 151 | **17.331** | 2.680 | 2.259 | – (Ziel erreicht, +1.330) |
| 20.11.2026 | S13 | cloc 1.96, Linux | 159 | **20.055** | 2.946 | 2.507 | – (Ziel erreicht, +4.054) |
| 20.11.2026 | S14 | cloc 1.96, Linux | 181 | **23.334** | 3.369 | 2.911 | – (Ziel erreicht, +7.333) |
| 21.11.2026 | S15 | cloc 1.96, Linux | 191 | **25.099** | 3.703 | 3.088 | – (Ziel erreicht, +9.098) |
| 21.11.2026 | S16 | cloc 1.96, Linux | 191 | **25.368** | 3.770 | 3.119 | – (Ziel erreicht, +9.367) |
| 22.11.2026 | S17 (M7, Endstand 1.0.0) | cloc 1.96, Linux | 191 | **25.371** | 3.772 | 3.119 | – (Ziel erreicht, +9.370) |

Zum Vergleich (nicht Teil der Abnahme): Testcode `src/test/java` bei M3 10 Dateien/890 Zeilen, bei M4 12 Dateien/1.282 Zeilen, bei S07 14 Dateien/1.570 Zeilen, bei M5 17 Dateien/2.089 Zeilen, bei S09 20 Dateien/2.871 Zeilen, bei S10 23 Dateien/3.466 Zeilen, bei S11 25 Dateien/4.037 Zeilen, bei S12 27 Dateien/4.516 Zeilen, bei S13 29 Dateien/4.963 Zeilen, bei S14 36 Dateien/5.756 Zeilen, bei S15 40 Dateien/6.324 Zeilen, bei S16 45 Dateien/7.364 Zeilen, bei S17 46 Dateien/7.628 Zeilen (einschließlich Vorführprogramm `ui/view/Vorfuehrung`).

**Bewertung:** Mit S12 (Linienbetrieb, Rad- und Fußverkehr: 18 neue Dateien, rund 2.500 Zeilen) ist die Mindestgröße
von 16.001 Zeilen erreicht (17.331). S13 (Karteneditor, Kartenänderung im laufenden Zustand, Stadtgenerator,
Laufeinstellungen) bringt 8 neue Dateien und rund 2.700 Zeilen (20.055). S14 (JSON-Schicht, Karten-, Zustands- und
Ergebnisdateien, Journal und Nachrechnen, sicheres Schreiben, Ergebnisansicht) bringt 22 neue Dateien und rund 3.300
Zeilen (23.334). S15 (Messprotokoll, Kennzahlen je Richtung, Paarvergleich, Versuche, Diagramm- und Vergleichsansicht)
bringt 10 neue Dateien und rund 1.800 Zeilen (25.099). S16 (Fehlverhaltensprofile, Haltentscheidungen, Laufeinstellungen, Lastmodus) ergänzt rund 270 Zeilen
in bestehenden Dateien (25.368); der Schwerpunkt liegt auf Prüfung, Tests und Dokumentation. S17 (Übergabe, Codebeispiele, Essaygrundlage) ändert nur drei Zeilen Produktivcode (Summenkennzahl je Richtung,
Szenariobeschriftung; 25.371); hinzu kommen Tests und Dokumentation. Es werden keine künstlichen Wiederholungen oder Zeilenumbrüche
eingebaut (Abschnitt 1.1 Punkt 7).

## Messung wiederholen

```sh
npm install -g cloc          # oder Paketverwaltung des Systems (apt/brew/choco install cloc)
cloc --include-lang=Java src/main/java
```
