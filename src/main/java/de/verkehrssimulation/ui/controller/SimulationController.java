package de.verkehrssimulation.ui.controller;

import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.Simulation;
import de.verkehrssimulation.simulation.SimulationCommand;
import de.verkehrssimulation.simulation.SimulationSnapshot;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Steuerung des Laufs in Echtzeit. Ein eigener Simulationsthread ist der einzige Schreiber des
 * Modells; er prüft alle {@value #POLL_INTERVAL_MS} ms, wie viele vollständige Ticks fällig sind
 * ({@code verstrichene Echtzeit × Ablauftempo}). Swing liest nur den zuletzt veröffentlichten
 * Snapshot. Das Ablauftempo ändert die Zahl angeforderter Ticks je Echtzeitsekunde, nicht das
 * Zeitmaß je Tick; eine Pause sammelt keine nachzuholende Zeit an.
 */
public final class SimulationController {

    /** Wählbare Ablauftempi der Referenzoberfläche. */
    public static final List<Double> SPEEDS = List.of(0.5, 1.0, 2.0, 5.0, 10.0);
    /** Höchstzahl nachgeholter Ticks je Aufruf im Modus „Darstellung bevorzugen“. */
    public static final int MAX_CATCH_UP_TICKS = 5;
    static final long POLL_INTERVAL_MS = 10;

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "simulation");
        t.setDaemon(true);
        return t;
    });

    private volatile Simulation simulation;
    private volatile Scenario scenario;
    private volatile boolean running;
    private volatile double speed = 1.0;
    private volatile LoadMode loadMode = LoadMode.ACCURACY;
    private volatile int rerouteThresholdS;
    private volatile de.verkehrssimulation.traffic.SignalMode signalMode;
    private volatile long lastTickNanos = System.nanoTime();
    private volatile String lastError;
    private final AtomicLong droppedTicks = new AtomicLong();
    private final AtomicLong slowTicks = new AtomicLong();
    // nur vom Simulationsthread benutzt
    private double accumulatedSimSeconds;
    private long lastPollNanos = System.nanoTime();

    public SimulationController(Scenario initialScenario) {
        this.scenario = initialScenario;
        this.rerouteThresholdS = initialScenario.config().rerouteThresholdS();
        this.signalMode = initialScenario.config().signalMode();
        this.simulation = initialScenario.createSimulation();
        executor.scheduleAtFixedRate(this::poll, POLL_INTERVAL_MS, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void poll() {
        long now = System.nanoTime();
        double elapsed = (now - lastPollNanos) / 1e9;
        lastPollNanos = now;
        if (!running) {
            accumulatedSimSeconds = 0.0;
            return;
        }
        accumulatedSimSeconds += elapsed * speed;
        int due = (int) Math.floor(accumulatedSimSeconds);
        if (due <= 0) {
            return;
        }
        accumulatedSimSeconds -= due;
        int execute = executableTicks(due, loadMode);
        if (execute < due) {
            droppedTicks.addAndGet(due - execute);
        } else if (due > 1) {
            slowTicks.addAndGet(due - 1);
        }
        for (int i = 0; i < execute && running; i++) {
            doStep();
        }
    }

    /**
     * Wie viele der {@code due} fälligen Ticks eines Aufrufs gerechnet werden (Interviewpunkte 91/92): „Genauigkeit“
     * rechnet alle nach, „Darstellung bevorzugen“ höchstens {@link #MAX_CATCH_UP_TICKS}; der Rest gilt als verworfen.
     */
    static int executableTicks(int due, LoadMode mode) {
        return mode == LoadMode.PREFER_DISPLAY ? Math.min(due, MAX_CATCH_UP_TICKS) : due;
    }

    private void doStep() {
        try {
            simulation.step();
            lastTickNanos = System.nanoTime();
        } catch (RuntimeException ex) {
            running = false;
            lastError = "Simulation angehalten: " + ex;
            ex.printStackTrace();
        }
    }

    public void start() {
        lastError = null;
        running = true;
    }

    public void pause() {
        running = false;
        fastForwarding = false;
    }

    private volatile boolean fastForwarding;

    /**
     * Rechnet ohne Wiedergabetakt bis {@code targetTick} (Genauigkeitsmodus: jeder Tick vollständig, nichts verworfen) und
     * bleibt dann pausiert; „Pause“ bricht ab. Für Vergleichsläufe bis zum Messende (S15).
     */
    public void fastForwardTo(long targetTick) {
        running = false;
        fastForwarding = true;
        executor.execute(() -> {
            while (fastForwarding && simulation.clock().tick() < targetTick && lastError == null) {
                doStep();
            }
            fastForwarding = false;
        });
    }

    public boolean isFastForwarding() {
        return fastForwarding;
    }

    public void toggleRunning() {
        if (running) {
            pause();
        } else {
            start();
        }
    }

    /** Genau ein vollständiger Tick, nur im pausierten Zustand. */
    public void stepOnce() {
        if (!running) {
            executor.execute(this::doStep);
        }
    }

    public void setSpeed(double newSpeed) {
        if (!SPEEDS.contains(newSpeed)) {
            throw new IllegalArgumentException("Nicht vorgesehenes Ablauftempo: " + newSpeed);
        }
        this.speed = newSpeed;
    }

    public void setLoadMode(LoadMode mode) {
        this.loadMode = mode;
    }

    /**
     * Lädt ein Szenario neu (im Simulationsthread, damit kein Tick halb ausgeführt wird). Die vor dem
     * Lauf gewählte Mindestersparnis der Stauumleitung wird übernommen.
     */
    public void loadScenario(Scenario newScenario) {
        executor.execute(() -> {
            running = false;
            scenario = newScenario;
            simulation = newScenario.createSimulation(newScenario.config().withRerouteThresholdS(rerouteThresholdS));
            signalMode = newScenario.config().signalMode();
            droppedTicks.set(0);
            slowTicks.set(0);
            lastTickNanos = System.nanoTime();
        });
    }

    /**
     * Prüft eine Kartenänderung im Simulationsthread gegen den aktuellen Zustand (nur in Pause, S13). Ein gerade
     * laufender Schritt wird zuerst abgeschlossen; während des Laufs wird die Änderung zurückgewiesen.
     */
    public de.verkehrssimulation.simulation.MapChange.Impact previewMapChange(de.verkehrssimulation.map.RoadNetwork candidate) {
        return onSimulationThread(() -> simulation.previewMapChange(candidate));
    }

    /** Übernimmt eine Kartenänderung als Transaktion an der Tickgrenze (nur in Pause, S13). */
    public de.verkehrssimulation.simulation.MapChange.Impact applyMapChange(de.verkehrssimulation.map.RoadNetwork candidate) {
        return onSimulationThread(() -> simulation.applyMapChange(candidate));
    }

    private <T> T onSimulationThread(java.util.concurrent.Callable<T> task) {
        if (running) {
            throw new IllegalStateException("Straßen und Kreuzungen nur in Pause bearbeiten – bitte zuerst pausieren.");
        }
        try {
            return executor.submit(() -> {
                if (running) {
                    throw new IllegalStateException("Lauf wurde gestartet – Kartenänderung zurückgewiesen.");
                }
                return task.call();
            }).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("unterbrochen", e);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof RuntimeException r ? r : new IllegalStateException(cause);
        }
    }

    public void submit(SimulationCommand command) {
        simulation.submit(command);
    }

    // ===== Speicherung (S14) ================================================================

    /**
     * Führt {@code task} auf dem Simulationsthread zwischen zwei vollständigen Ticks aus – auch während eines Laufs.
     * So entsteht ein konsistenter, vom weiteren Lauf unabhängiger Stand.
     */
    public <T> T atTickBoundary(java.util.concurrent.Callable<T> task) throws Exception {
        try {
            return executor.submit(task).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("unterbrochen", e);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw new IllegalStateException(cause);
        }
    }

    /** Erfasst den aktuellen Stand als Zustandsdatei (an der nächsten Tickgrenze). */
    public de.verkehrssimulation.storage.json.JsonValue.Obj captureState() throws Exception {
        return atTickBoundary(() -> de.verkehrssimulation.storage.StateCodec.capture(simulation,
                de.verkehrssimulation.storage.ProgramInfo.now()));
    }

    /**
     * Ergebnis für das Messfenster des Szenarios, sobald dessen Ende erreicht ist (Vergleichsläufe, S15); sonst für
     * [Laufbeginn, aktueller Tick).
     */
    public de.verkehrssimulation.statistics.RunResult captureScenarioResult() throws Exception {
        return atTickBoundary(() -> {
            Scenario.MeasurementWindow w = simulation.origin() == null ? null : simulation.origin().window();
            if (w != null && simulation.clock().tick() >= w.toTick()) {
                return de.verkehrssimulation.experiment.ComparisonRunner.measure(simulation, de.verkehrssimulation.storage.ProgramInfo.text(),
                        de.verkehrssimulation.storage.ProgramInfo.now());
            }
            de.verkehrssimulation.statistics.RunResult r = de.verkehrssimulation.simulation.RunMeasurement.measure(simulation, 0,
                    simulation.clock().tick(), de.verkehrssimulation.storage.ProgramInfo.text(), de.verkehrssimulation.storage.ProgramInfo.now());
            if (w == null) {
                return r;
            }
            return new de.verkehrssimulation.statistics.RunResult(r.run(), r.window(), r.metrics(), r.samples(), r.details(), r.series(),
                    "Messende Tick " + w.toTick() + " noch nicht erreicht – ausgewertet wird [0, " + simulation.clock().tick()
                            + "); für den Vergleich „Auswertung → Bis Messende rechnen“");
        });
    }

    /** Ergebnis des bisherigen Laufs für das Fenster [fromTick, aktueller Tick). */
    public de.verkehrssimulation.statistics.RunResult captureResult(long fromTick) throws Exception {
        return atTickBoundary(() -> de.verkehrssimulation.simulation.RunMeasurement.measure(simulation, fromTick,
                simulation.clock().tick(), de.verkehrssimulation.storage.ProgramInfo.text(),
                de.verkehrssimulation.storage.ProgramInfo.now()));
    }

    /**
     * Ersetzt den aktiven Lauf durch einen geladenen, vollständig geprüften Lauf (pausiert). Erst nach erfolgreichem
     * Laden aufrufen – eine fehlerhafte Datei ändert so nie die aktive Simulation.
     */
    public void adopt(Simulation loaded) {
        if (loaded.origin() == null) {
            throw new IllegalArgumentException("Geladener Lauf ohne Szenario");
        }
        executor.execute(() -> {
            running = false;
            simulation = loaded;
            scenario = loaded.origin();
            rerouteThresholdS = loaded.config().rerouteThresholdS();
            signalMode = loaded.citySignalMode();
            droppedTicks.set(0);
            slowTicks.set(0);
            lastTickNanos = System.nanoTime();
        });
    }

    public SimulationSnapshot snapshot() {
        return simulation.snapshot();
    }

    /** Anteil der Wiedergabezeit seit dem letzten Tick (0–1) für die Interpolation der Ansicht. */
    public double interpolationFraction() {
        double interval = 1e9 / speed;
        return Math.min(1.0, (System.nanoTime() - lastTickNanos) / interval);
    }

    public boolean isRunning() {
        return running;
    }

    public double speed() {
        return speed;
    }

    public LoadMode loadMode() {
        return loadMode;
    }

    public Scenario scenario() {
        return scenario;
    }

    /**
     * Wählt die Mindestersparnis einer Stauumleitung (ganze Sekunden, 30–60) und startet das aktuelle
     * Szenario damit pausiert neu – die Schwelle gilt vor dem Lauf, nicht mitten darin.
     */
    public void setRerouteThresholdAndReload(int seconds) {
        scenario.config().withRerouteThresholdS(seconds); // prüft den Bereich vor dem Neustart
        this.rerouteThresholdS = seconds;
        loadScenario(scenario);
    }

    public int rerouteThresholdS() {
        return rerouteThresholdS;
    }

    /**
     * Stadtweite Ampelvorgabe: wirkt im laufenden Szenario an der nächsten sicheren Phasengrenze jeder
     * Anlage ohne Überschreibung. Ein neu geladenes Szenario bringt seine eigene Vorgabe mit.
     */
    public void setCitySignalMode(de.verkehrssimulation.traffic.SignalMode mode) {
        this.signalMode = mode;
        submit(new de.verkehrssimulation.simulation.SandboxCommands.SetSignalMode(null, mode));
    }

    public de.verkehrssimulation.traffic.SignalMode citySignalMode() {
        return signalMode;
    }

    public long droppedTicks() {
        return droppedTicks.get();
    }

    /** Ticks, die im Genauigkeitsmodus verspätet nachgeholt wurden (Lauf langsamer als Echtzeit). */
    public long lateTicks() {
        return slowTicks.get();
    }

    public String lastError() {
        return lastError;
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
