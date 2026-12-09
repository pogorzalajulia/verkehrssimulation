# Codebeispiele für das Essay (Stand S17)

Hier sind die beiden Codebeispiele aus Abschnitt 12.3 des Auftrags ausgearbeitet, für den Essayabschnitt „zwei erklärte
Codebeispiele“ (rund 500 Wörter):

1. die Entscheidung eines Pkw vor einer Haltelinie,
2. die Auswahl der nächsten adaptiven Signalphase.

Zu jedem Beispiel gehören die endgültigen Java-Dateien mit Zeilenangaben, der dazugehörige Test und eine konkrete Szene im
Programm mit Bildern. Erklärt werden jeweils die Eingangsdaten, der Zustandswechsel und eine Grenze des Modells.

**Die Auszüge sind geprüft.** Jeder Codeblock steht Zeile für Zeile so in der genannten Datei. Das prüft der Test
`dokumentation` › „Codebeispiele“ bei jedem Build. Ändert sich der Code, schlägt der Test fehl, bis die Zeilenangabe
nachgezogen ist. Die Szenen selbst prüft der Test `codebeispiele`. Die Bilder und das Protokoll
`docs/nachweise/S17_codebeispiele.txt` erzeugt
`java -cp build/main:build/test de.verkehrssimulation.ui.view.Vorfuehrung ausgabe codebeispiele`.

**Gemeinsame Szene.** Beide Beispiele spielen im Versuch „Hauptachse und Nebenstraße“ mit Startwert 42 an der Kreuzung A3
der Referenzstadt. Die Zufahrt A4-A3 (Spur 0, 183,0 m lang) gehört zur Hauptrichtung. Im Programm öffnet man die Szene über
„Auswertung → Vergleichslauf vorbereiten …“: Versuch „Hauptachse und Nebenstraße“, Startwert 42, Steuerung fest bzw.
adaptiv. Danach rechnet man mit „+1 s“ oder Tempo 10× bis zum genannten Tick und wählt das Fahrzeug bzw. die Kreuzung durch
einen Klick aus.

## 1 Entscheidung eines Pkw vor einer Haltelinie

### 1.1 Ablauf in drei Schritten

Ob ein Pkw über die Haltelinie fahren darf, entscheiden drei Stellen nacheinander:

1. **Anfrage und Freigabe.** Vor jedem Subschritt fragt jedes Fahrzeug im Anfragebereich vor der Linie eine Einfahrt an.
   Das geschieht in der Reihenfolge der Anfragen. Die Regeln entscheiden, und erst eine Freigabe („Reservierung“) erlaubt die
   Einfahrt in die Kreuzungsfläche.

<!-- auszug: src/main/java/de/verkehrssimulation/simulation/Simulation.java 1232-1241 -->
`src/main/java/de/verkehrssimulation/simulation/Simulation.java`, Zeilen 1232–1241:

```java
        for (Vehicle v : requests) {
            Movement movement = wanted.get(v.id());
            noteRedIntent(v, movement, clock.tick());
            Optional<TrafficRules.EntryDecision> emergencyAhead = emergency.junctionBlock(v, movement);
            TrafficRules.EntryDecision decision = emergencyAhead.isPresent() ? emergencyAhead.get()
                    : v.signalActive() ? rules.evaluate(emergencyRequest(v, movement), reservations, emergencyProbe(v, probe, before))
                    : rules.evaluate(request(v, movement, false), reservations, probe);
            if (decision.granted()) {
                reservations.reserve(movement.id(), v.id());
                lastDenials.remove(v.id());
```

   Bei einer Ampel lehnt `PriorityTrafficRules` jede neue Anfrage ab, solange die Fahrbeziehung nicht Grün zeigt. Die
   Ausnahme „missachtet Rot“ gibt es nur als ausdrücklich benanntes Fehlverhalten (S16).

<!-- auszug: src/main/java/de/verkehrssimulation/traffic/PriorityTrafficRules.java 75-80 -->
`src/main/java/de/verkehrssimulation/traffic/PriorityTrafficRules.java`, Zeilen 75–80:

```java
        if (color != SignalColor.OFF && color != SignalColor.GREEN && !request.ignoreRed()) {
            SignalController c = signals.get(node);
            String phase = c.phaseLabelOf(m.id());
            return EntryDecision.deny(EntryDecision.Kind.RED, "wartet vor Ampel " + node + ", "
                    + (phase == null ? "Zufahrt" : phase) + " " + color.label() + " (" + c.status().describe() + ")");
        }
```

2. **Haltelinie als Hindernis.** Ohne Freigabe behandelt der Fahrregler das Ende der Zufahrtsspur 0,5 m vor der Linie wie
   ein stehendes Hindernis. Der Wartegrund kommt aus der letzten Ablehnung, hier „Rot“. Das Folgemodell (Intelligent Driver
   Model) bremst darauf zu. Eine harte Sicherheitsgrenze stellt sicher, dass der Halt notfalls mit der Notbremse gelingt.

<!-- auszug: src/main/java/de/verkehrssimulation/simulation/DrivingController.java 317-320 -->
`src/main/java/de/verkehrssimulation/simulation/DrivingController.java`, Zeilen 317–320:

```java
            if (seg instanceof Lane && following instanceof Movement m && !reservations.holds(v.id(), m.id())
                    && distanceToEnd <= requestHorizon(v)) {
                obstacleGap = distanceToEnd - SimulationConfig.STOP_LINE_MARGIN_M;
                stationary = true;
```

<!-- auszug: src/main/java/de/verkehrssimulation/simulation/DrivingController.java 355-380 -->
`src/main/java/de/verkehrssimulation/simulation/DrivingController.java`, Zeilen 355–380:

```java
        // 3. Folgemodell.
        double timeGap = config.timeGapS() * v.profile().timeGapFactor();
        double s0 = config.standstillGapM();
        double idmGap = stationary ? obstacleGap + s0 : obstacleGap;
        double acceleration = model.acceleration(new CarFollowingModel.Situation(
                speed, desired, idmGap, obstacleSpeed, v.type().accelerationMps2(), serviceBrake, s0, timeGap));
        double freeOnly = model.acceleration(new CarFollowingModel.Situation(
                speed, desired, Double.POSITIVE_INFINITY, 0.0, v.type().accelerationMps2(), serviceBrake, s0, timeGap));
        boolean obstacleBinding = Double.isFinite(obstacleGap) && acceleration < freeOnly - 0.05;
        if (requiredLimitDecel > 0.0) {
            double limitAcceleration = -Math.min(requiredLimitDecel, serviceBrake);
            acceleration = Math.min(acceleration, limitAcceleration);
            freeOnly = Math.min(freeOnly, limitAcceleration);
        }

        // 4. Harte Sicherheitsgrenze mit Notbremsung (eigener und fremder Bremsweg).
        if (Double.isFinite(obstacleGap)) {
            double leaderStop = stationary ? 0.0 : obstacleSpeed * obstacleSpeed / (2.0 * obstacleBrake);
            double budget = obstacleGap - SAFETY_BUFFER_M + leaderStop;
            double safeSpeed = budget <= 0.0 ? 0.0
                    : emergencyBrake * (-dt + Math.sqrt(dt * dt + 2.0 * budget / emergencyBrake));
            double safeAcceleration = (safeSpeed - speed) / dt;
            if (acceleration > safeAcceleration) {
                acceleration = safeAcceleration;
            }
        }
```

3. **Gelbentscheidung.** Wechselt die Ampel auf Gelb, prüft der Kern jedes Fahrzeug, das schon eine Freigabe hat und noch
   vor der Linie steht. Kann es mit Reaktionsweg und Betriebsbremse anhalten, wird die Freigabe zurückgenommen, und das
   Fahrzeug hält. Sonst behält es die Freigabe und räumt die Kreuzung.

<!-- auszug: src/main/java/de/verkehrssimulation/simulation/Simulation.java 1068-1089 -->
`src/main/java/de/verkehrssimulation/simulation/Simulation.java`, Zeilen 1068–1089:

```java
        for (Map.Entry<String, SortedSet<Integer>> e : reservations.copy().entrySet()) {
            Movement m = network.movement(e.getKey());
            SignalColor color = rules.signalOf(m);
            if (color == SignalColor.GREEN || color == SignalColor.OFF) {
                continue;
            }
            for (int vehicleId : e.getValue()) {
                Vehicle v = vehicles.get(vehicleId);
                if (v == null || v.state() != VehicleState.DRIVING || !m.fromLane().id().equals(v.segmentId())) {
                    continue; // bereits auf der Kreuzung oder dahinter
                }
                if (v.profile().violation() == DrivingProfile.Violation.RED_LIGHT) {
                    continue; // Fehlverhalten „missachtet Rot“: behält die Freigabe (Konfliktprüfung hat sie erteilt)
                }
                double distance = m.fromLane().lengthM() - v.frontPositionM();
                double needed = MotionModel.stoppingDistance(v.speedMps(), config.reactionTimeS(), driver.serviceBrake(v));
                if (distance >= needed) {
                    reservations.release(v.id(), m.id());
                    v.setEntryRequestOrder(-1);
                }
            }
        }
```

<!-- auszug: src/main/java/de/verkehrssimulation/vehicle/MotionModel.java 46-49 -->
`src/main/java/de/verkehrssimulation/vehicle/MotionModel.java`, Zeilen 46–49:

```java
    /** Anhalteweg aus Reaktionsweg und Bremsweg: {@code v × t_R + v² / (2 × b)}. */
    public static double stoppingDistance(double speedMps, double reactionSeconds, double decelerationMps2) {
        return speedMps * reactionSeconds + speedMps * speedMps / (2.0 * decelerationMps2);
    }
```

### 1.2 Eingangsdaten, Zustandswechsel, Szene

| | V5 (Pkw, hält) | V11 (Pkw, fährt durch) |
|---|---|---|
| Szene | Versuch Hauptachse, Startwert 42, **fest**; Tick 530 → 531 | gleicher Lauf; Tick 670 → 671 |
| Eingang bei Gelbbeginn | 64,5 m vor der Linie, 50 km/h (13,9 m/s), Freigabe vorhanden, Wetter klar | 36,8 m vor der Linie, 50 km/h, Freigabe vorhanden |
| Anhalteweg | 13,9 m/s × 1 s + 13,9² / (2 × 3,0 m/s²) = **46,0 m** (Reaktionszeit 1 s, Betriebsbremse Pkw 3,0 m/s²) | ebenso 46,0 m |
| Entscheidung | 64,5 m ≥ 46,0 m → Freigabe zurückgenommen | 36,8 m < 46,0 m → Freigabe bleibt |
| Zustandswechsel | Tick 531: Grund „wartet vor Ampel A3, Hauptrichtung gelb (Hauptrichtung Gelb (noch 3 s))“; das Fahrzeug bremst mit höchstens 1,82 m/s² und steht ab Tick 543 bei 182,3 m, also 0,7 m vor der Linie | Tick 673: auf der Fahrbeziehung `m:A4-A3-0:A3-A2-0`, noch im dritten Gelbsekundenschritt; danach räumt es die Kreuzung in Richtung A3-A2 |
| Bilder | `docs/bilder/s17_1_vor_gelb.png` (Tick 530), `docs/bilder/s17_1_gelb_haelt.png` (Tick 531) | `docs/bilder/s17_1_gelb_durchfahrt.png` (Tick 671) |

**Test:** `codebeispiele` › „Codebeispiel 1 (Haltelinie)“ prüft beide Fälle mit genau diesen Werten. Grundlegende Tests sind
`simulation` › „Ohne Freigabe hält das Fahrzeug an der Haltelinie statt durchzuspringen“ und `vorfahrt` › „Feste Ampel A3“
für den Umlauf.

### 1.3 Grenzen des Modells

* **Einheitliche Reaktion:** Alle Fahrer reagieren nach genau 1 s und rechnen mit der Betriebsbremse ihres Typs. Reale
  Gelbentscheidungen streuen stark („Dilemmazone“). Im Modell liegt die Grenze scharf bei 46,0 m: Bei 45,9 m fährt ein
  Pkw durch, bei 46,1 m hält er.
* **Gelb wie Rot für neue Anfragen:** Ein Fahrzeug ohne Freigabe erhält bei Gelb keine mehr, auch wenn es knapp nicht mehr
  anhalten könnte. Fahrzeuge fragen früh an (Anfragebereich: Anhalteweg + 20 m, mindestens 50 m), daher kommt das praktisch nicht vor.
  Für den Notfall bleibt die harte Sicherheitsgrenze.
* **Rechtlicher Bezug:** § 37 StVO beschreibt Gelb mit „Vor der Kreuzung auf das nächste Zeichen warten“. Die Modellregel
  „halten, wenn mit Betriebsbremse möglich“ ist eine bezifferte Annahme, keine Auslegung der Vorschrift.
* **Sicht:** Haltelinie und Signal sind bekannte Infrastruktur und werden bei jedem Wetter gesehen. Nur Fahrzeuge und
  Sperrflächen sind auf die Sichtweite begrenzt.

## 2 Auswahl der nächsten adaptiven Signalphase

### 2.1 Ablauf

Die adaptive Steuerung (`AdaptiveSignalController`) wertet einmal je Modellsekunde den Messsatz der Sensoren aus. Für jede
Phase gehen drei Größen ein:

* Q: wartende Fahrzeuge,
* A: ankommende Fahrzeuge,
* W: Alter der ältesten ausstehenden Anforderung.

Daraus bildet sie einen Rang:

<!-- auszug: src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java 307-313 -->
`src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java`, Zeilen 307–313:

```java
    /** Rangzahl 2·Q + A + min(W, 120)/15 einer Phase. */
    public double rank(int i, long now) {
        PhaseDemand d = demand.get(phases.get(i).id());
        int q = d == null ? 0 : d.queued();
        int a = d == null ? 0 : d.arriving();
        return 2.0 * q + a + Math.min(waitOf(i, now), WAIT_CAP_S) / WAIT_DIVISOR;
    }
```

Während Grün gelten der Reihe nach Mindestgrün 15 s, Einsatzpriorität, Höchstgrün 50 s und Fairness (90 s). Danach folgt
der Rangvergleich: Eine andere Phase muss **streng** besser sein, sonst wird verlängert. Ohne jede Nachfrage folgt die Ruhe.

<!-- auszug: src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java 189-233 -->
`src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java`, Zeilen 189–233:

```java
    private void decideDuringGreen(long now) {
        long elapsed = now - stageStart;
        int candidate = bestCandidate(now, phaseIndex);
        String next = candidate < 0 ? "keine" : describeRank(candidate, now);
        if (elapsed < timing.adaptiveMinS()) {
            decision = "Mindestgrün " + phases.get(phaseIndex).label() + ": noch " + (timing.adaptiveMinS() - elapsed)
                    + " s; kommende Anforderung: " + (priorityPhase >= 0 && priorityPhase != phaseIndex
                    ? "Einsatz " + phases.get(priorityPhase).label() + " (" + priorityLabel + ")" : next);
            return;
        }
        if (priorityPhase >= 0 && elapsed < timing.adaptiveMaxS()) {
            if (priorityPhase == phaseIndex) {
                decision = "Einsatzpriorität: " + phases.get(phaseIndex).label() + " bleibt grün für " + priorityLabel
                        + " (höchstens bis " + timing.adaptiveMaxS() + " s)";
                return;
            }
            String reason = "Einsatzpriorität: " + phases.get(priorityPhase).label() + " vorgezogen für " + priorityLabel
                    + " nach " + elapsed + " s " + phases.get(phaseIndex).label();
            priorityNote = reason;
            endGreen(now, priorityPhase, reason);
            return;
        }
        int overdue = oldestOverdue(now, phaseIndex);
        if (elapsed >= timing.adaptiveMaxS()) {
            endGreen(now, overdue >= 0 ? overdue : candidate, "Höchstgrün " + timing.adaptiveMaxS() + " s erreicht; danach "
                    + (overdue >= 0 ? describeRank(overdue, now) : next));
            return;
        }
        if (overdue >= 0) {
            endGreen(now, overdue, "Fairness: " + phases.get(overdue).label() + " wartet seit " + waitOf(overdue, now)
                    + " s (≥ " + FAIRNESS_S + " s)");
            return;
        }
        double own = rank(phaseIndex, now);
        if (candidate >= 0 && rank(candidate, now) > own + 1e-9) {
            endGreen(now, candidate, "Wechsel: " + describeRank(candidate, now) + " > " + describeRank(phaseIndex, now));
            return;
        }
        if (candidate < 0 && !hasDemand(phaseIndex)) {
            endGreen(now, -1, "keine Nachfrage mehr – Übergang in die Ruhe");
            return;
        }
        decision = "verlängert: " + describeRank(phaseIndex, now) + (candidate < 0 ? ", keine andere Anforderung"
                : " ≥ " + describeRank(candidate, now)) + " (höchstens bis " + timing.adaptiveMaxS() + " s)";
    }
```

Nach Gelb (3 s) und Alles-Rot (2 s) erhält die beim Grünende vorgemerkte Phase Grün. Ist sie nicht mehr angefordert,
kommt eine überfällige Phase zum Zug, sonst die beste nach Rang:

<!-- auszug: src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java 264-276 -->
`src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java`, Zeilen 264–276:

```java
        int overdue = oldestOverdue(now, -1);
        boolean reserved = pendingNext >= 0 && requested(pendingNext);
        int next = reserved ? pendingNext : overdue >= 0 ? overdue : bestCandidate(now, -1);
        pendingNext = -1;
        if (next < 0) {
            if (stage != Stage.REST) {
                decision = "Ruhe: keine Anforderung";
            }
            enter(Stage.REST, now);
            return;
        }
        decision = (reserved ? pendingReason + ": Grün für " : overdue == next ? "Fairness: Grün für " : "Grün für ")
                + describeRank(next, now);
```

Bei gleichem Rang entscheidet die ältere Anforderung, danach die feste Phasenreihenfolge:

<!-- auszug: src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java 329-341 -->
`src/main/java/de/verkehrssimulation/traffic/AdaptiveSignalController.java`, Zeilen 329–341:

```java
    private boolean better(int i, int j, long now) {
        double ri = rank(i, now);
        double rj = rank(j, now);
        if (Math.abs(ri - rj) > 1e-9) {
            return ri > rj;
        }
        long si = requestSince[i] < 0 ? Long.MAX_VALUE : requestSince[i];
        long sj = requestSince[j] < 0 ? Long.MAX_VALUE : requestSince[j];
        if (si != sj) {
            return si < sj;
        }
        return i < j;
    }
```

### 2.2 Eingangsdaten, Zustandswechsel, Szene

Szene: Versuch Hauptachse, Startwert 42, **adaptiv**, Kreuzung A3 angeklickt. Die Detailansicht zeigt dieselben Texte
unter „Begründung“ und „Nachfrage (Sensoren)“.

| Tick | Phase / Stufe | Messsatz | Entscheidung (Text der Anzeige) |
|---|---|---|---|
| 818 | Hauptrichtung Grün aus der Ruhe | Haupt Q = 0, A = 1 | „Grün für Hauptrichtung (Q=0, A=1, W=0 s → Rang 1,0)“ |
| 819–832 | Mindestgrün | wechselnd | „Mindestgrün Hauptrichtung: noch … s“ |
| 834 | Grün, 16 s | Haupt A = 1; Neben A = 1, Anforderung seit diesem Tick | „verlängert: Hauptrichtung (… Rang 1,0) ≥ Nebenrichtung (… Rang 1,0)“: Gleichstand reicht nicht |
| 835 | Wechsel → Gelb | Neben W = 1 s → 1 + 1/15 = 1,07 | „Wechsel: Nebenrichtung (Q=0, A=1, W=1 s → Rang 1,1) > Hauptrichtung (Q=0, A=1, W=0 s → Rang 1,0)“ |
| 838 | Alles-Rot | – | Nebenrichtung ist vorgemerkt |
| 840 | Nebenrichtung Grün | – | „vorgemerkt: Grün für Nebenrichtung (Q=0, A=1, W=6 s → Rang 1,4)“ |

Bilder: `docs/bilder/s17_2_gleichstand.png` (Tick 834) und `docs/bilder/s17_2_wechsel.png` (Tick 835).

**Test:** `codebeispiele` › „Codebeispiel 2 (Phasenwahl)“ prüft die Texte und Signalbilder von Tick 834 bis 840. Die
allgemeinen Regeln prüfen `adaptiv` › „Mindestgrün 15 s“, „Gleichstand“, „Fairness“ und „Zustandsfolge bei wechselnder
Nachfrage“.

### 2.3 Grenzen des Modells

* **Keine Gewichtung der Hauptstraße:** Ein Ankömmling zählt in jeder Richtung gleich viel, und eine Sekunde Wartezeit
  (1/15 Rangpunkt) entscheidet den Gleichstand in der Szene. Das ankommende Fahrzeug der Hauptrichtung erhält dadurch Gelb.
  Ob die Nebenrichtung so bevorzugt werden soll, ist eine Modellentscheidung, keine Messung.
* **Begrenzte Beobachtung:** Sensoren messen nur bis zum Anfang der Zufahrtsspur. Fahrzeuge weiter stromaufwärts kennt der
  Rang nicht, es gibt keine Prognose und keine Abstimmung mit A4 (keine „grüne Welle“).
* **Ruhe zählt als Rot:** Ohne Anforderung ruht die Anlage in Alles-Rot. Die Fahrzeitschätzung für die Routenwahl mittelt die
  letzten fünf Rotzeiten einschließlich der Ruhe. Deshalb meiden Routen adaptiv gesteuerte Nebenzufahrten. Das ist die
  Ursache der Umwege in `docs/VERSUCHSPLAN.md` 7.1 und eine offene Teamentscheidung.
* **Feste Rangformel:** Faktor 2 für Wartende, Deckel 120 s und Teiler 15 sind bezifferte Annahmen aus dem Auftrag
  (Abschnitt 6.3.1), keine kalibrierten Werte.
