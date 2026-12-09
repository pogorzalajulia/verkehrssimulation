package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.common.Units;
import de.verkehrssimulation.editor.CityGenerator;
import de.verkehrssimulation.simulation.FleetConfig;
import de.verkehrssimulation.simulation.ParkingProfile;
import de.verkehrssimulation.simulation.Scenario;
import de.verkehrssimulation.simulation.ScenarioLibrary;
import de.verkehrssimulation.simulation.SimulationConfig;
import de.verkehrssimulation.vehicle.VehicleType;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.EnumMap;
import java.util.Map;

/**
 * Laufeinstellungen vor dem Start (S13, Interviewpunkte 32, 56, 57, 70, 74) und Kartenerzeugung. Alle Werte
 * werden vor dem Lauf gesetzt; das Szenario startet danach pausiert neu. Ungültige Eingaben werden mit dem
 * betroffenen Feld gemeldet.
 */
final class RunSettingsDialog {

    private RunSettingsDialog() {
    }

    /** Liefert das Szenario mit den gewählten Einstellungen oder {@code null} bei Abbruch. */
    static Scenario show(Component parent, Scenario base) {
        SimulationConfig cfg = base.config();
        FleetConfig fleet = base.fleet();
        JTextField start = new JTextField(Units.formatTimeOfDay(cfg.startSecondOfDay()).substring(0, 5), 6);
        JComboBox<Integer> subSteps = new JComboBox<>(new Integer[] {5, 10, 20});
        subSteps.setSelectedItem(cfg.subStepsPerSecond());
        JTextField seed = new JTextField(Long.toString(cfg.seed()), 8);
        JSpinner total = new JSpinner(new SpinnerNumberModel(fleet == null ? FleetConfig.DEFAULT_FLEET : fleet.totalVehicles(),
                FleetConfig.MIN_NORMAL_FLEET, FleetConfig.MAX_NORMAL_FLEET, 1));
        JCheckBox random = new JCheckBox("Größe zufällig (15–50, Startwert)", fleet != null && fleet.randomSize());
        Map<VehicleType, JSpinner> emergency = new EnumMap<>(VehicleType.class);
        for (VehicleType t : new VehicleType[] {VehicleType.POLICE, VehicleType.FIRE_ENGINE, VehicleType.AMBULANCE, VehicleType.TOW_TRUCK}) {
            emergency.put(t, new JSpinner(new SpinnerNumberModel(fleet == null ? 0 : fleet.emergencyCounts().getOrDefault(t, 0), 0, 5, 1)));
        }
        JSpinner pedestrians = new JSpinner(new SpinnerNumberModel(base.walking().baseCount(), 0, 100, 1));
        JSpinner hearing = new JSpinner(new SpinnerNumberModel((int) cfg.hearingRangeM(), 50, 1000, 10));
        JComboBox<ParkingProfile> parking = new JComboBox<>(ParkingProfile.values());
        parking.setSelectedItem(cfg.parkingProfile());
        JCheckBox limits = new JCheckBox("einhalten (Fahrzeuglimit gilt immer)", cfg.respectRoadLimits());
        JSpinner standstill = new JSpinner(new SpinnerNumberModel(cfg.standstillGapM(), 0.5, 10.0, 0.5));
        JSpinner timeGap = new JSpinner(new SpinnerNumberModel(cfg.timeGapS(), 0.5, 5.0, 0.1));
        JComboBox<String> weather = new JComboBox<>(weatherChoices(base).toArray(String[]::new));
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 4));
        p.add(new JLabel("Startzeit (HH:MM)"));
        p.add(start);
        p.add(new JLabel("Subschritte je Sekunde"));
        p.add(subSteps);
        p.add(new JLabel("Startwert Zufall"));
        p.add(seed);
        boolean fleetEditable = fleet != null;
        p.add(new JLabel(fleetEditable ? "Flottengröße (inkl. Einsatz)" : "Flotte: feste Aufstellung des Szenarios"));
        p.add(total);
        p.add(new JLabel(""));
        p.add(random);
        emergency.forEach((t, sp) -> {
            p.add(new JLabel(t.label()));
            p.add(sp);
        });
        p.add(new JLabel("Fußgänger-Grundmenge"));
        p.add(pedestrians);
        p.add(new JLabel("Hörabstand Martinshorn (m)"));
        p.add(hearing);
        p.add(new JLabel("Parken"));
        p.add(parking);
        p.add(new JLabel("Straßenlimits"));
        p.add(limits);
        p.add(new JLabel("Standabstand (m)"));
        p.add(standstill);
        p.add(new JLabel("Zeitabstand (s)"));
        p.add(timeGap);
        p.add(new JLabel("Wetter"));
        p.add(weather);
        if (!fleetEditable) {
            total.setEnabled(false);
            random.setEnabled(false);
            emergency.values().forEach(s -> s.setEnabled(false));
        }
        while (true) {
            int answer = JOptionPane.showConfirmDialog(parent, p, "Laufeinstellungen – " + base.name() + " (startet pausiert neu)",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) {
                return null;
            }
            try {
                return apply(base, start.getText(), (Integer) subSteps.getSelectedItem(), seed.getText(), (Integer) total.getValue(),
                        random.isSelected(), counts(emergency), (Integer) pedestrians.getValue(), (Integer) hearing.getValue(),
                        (ParkingProfile) parking.getSelectedItem(), limits.isSelected(), ((Number) standstill.getValue()).doubleValue(),
                        ((Number) timeGap.getValue()).doubleValue(), weather.getSelectedIndex());
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(parent, ex.getMessage(), "Eingabe prüfen", JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    private static Map<VehicleType, Integer> counts(Map<VehicleType, JSpinner> spinners) {
        Map<VehicleType, Integer> out = new EnumMap<>(VehicleType.class);
        spinners.forEach((t, s) -> out.put(t, (Integer) s.getValue()));
        return out;
    }

    static Scenario apply(Scenario base, String startText, int subSteps, String seedText, int total, boolean randomSize,
                          Map<VehicleType, Integer> emergency, int pedestrians, int hearing, ParkingProfile parking) {
        return apply(base, startText, subSteps, seedText, total, randomSize, emergency, pedestrians, hearing, parking,
                base.config().respectRoadLimits());
    }

    /** Wie die vollständige Fassung, mit Abständen und Wetter des Szenarios (S15-Aufrufweg). */
    static Scenario apply(Scenario base, String startText, int subSteps, String seedText, int total, boolean randomSize,
                          Map<VehicleType, Integer> emergency, int pedestrians, int hearing, ParkingProfile parking,
                          boolean respectRoadLimits) {
        return apply(base, startText, subSteps, seedText, total, randomSize, emergency, pedestrians, hearing, parking,
                respectRoadLimits, base.config().standstillGapM(), base.config().timeGapS(), 0);
    }

    /** Wetterauswahl: 0 = wie im Szenario, 1–5 = manuell festes Wetter, 6 = Zufallswechsel alle 900 s ab klar (S16). */
    static java.util.List<String> weatherChoices(Scenario base) {
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add("wie im Szenario (" + base.weather().initial().label() + ", " + base.weather().mode().label() + ")");
        for (de.verkehrssimulation.environment.Weather w : de.verkehrssimulation.environment.Weather.values()) {
            out.add("manuell: " + w.label());
        }
        out.add("automatisch: Zufallswechsel alle 900 s (Start klar)");
        return out;
    }

    static de.verkehrssimulation.environment.WeatherSetup weatherOf(Scenario base, int choice) {
        de.verkehrssimulation.environment.Weather[] all = de.verkehrssimulation.environment.Weather.values();
        if (choice <= 0) {
            return base.weather();
        }
        if (choice <= all.length) {
            return new de.verkehrssimulation.environment.WeatherSetup(all[choice - 1],
                    de.verkehrssimulation.environment.WeatherMode.MANUAL, java.util.List.of());
        }
        return de.verkehrssimulation.environment.WeatherSetup.random(de.verkehrssimulation.environment.Weather.CLEAR);
    }

    /**
     * Wendet die Eingaben an; ungültige Werte führen zu einer Meldung mit dem betroffenen Feld.
     *
     * @param respectRoadLimits Straßenlimits einhalten (Interviewpunkt 78); ausgeschaltet gilt nur das Fahrzeuglimit und
     *                          in Fahrbeziehungen weiterhin die Kurvengeschwindigkeit
     * @param standstillGapM Standabstand s₀ (Interviewpunkt 20, Standard 2 m, 0,5–10 m)
     * @param timeGapS       Zeitabstand T (Standard 2 s, 0,5–5 s)
     * @param weatherChoice  Index aus {@link #weatherChoices} (Interviewpunkte 36 und 81)
     */
    static Scenario apply(Scenario base, String startText, int subSteps, String seedText, int total, boolean randomSize,
                          Map<VehicleType, Integer> emergency, int pedestrians, int hearing, ParkingProfile parking,
                          boolean respectRoadLimits, double standstillGapM, double timeGapS, int weatherChoice) {
        String[] hm = startText.trim().split(":");
        int start;
        try {
            int h = Integer.parseInt(hm[0]);
            int m = hm.length > 1 ? Integer.parseInt(hm[1]) : 0;
            if (hm.length > 2 || h < 0 || h > 23 || m < 0 || m > 59) {
                throw new NumberFormatException();
            }
            start = h * 3600 + m * 60;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Startzeit: „" + startText + "“ ist keine Uhrzeit (00:00–23:59).");
        }
        long seed;
        try {
            seed = Long.parseLong(seedText.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Startwert: „" + seedText + "“ ist keine ganze Zahl.");
        }
        SimulationConfig cfg = base.config().withStartSecondOfDay(start).withSubStepsPerSecond(subSteps).withSeed(seed)
                .withHearingRangeM(hearing).withParkingProfile(parking).withRespectRoadLimits(respectRoadLimits)
                .withGaps(standstillGapM, timeGapS);
        Scenario s = base.withConfig(cfg);
        if (weatherChoice > 0) {
            s = s.withWeatherAndEvents(weatherOf(base, weatherChoice), base.events());
        }
        if (base.fleet() != null) {
            FleetConfig fleet = new FleetConfig(total, false, emergency, pedestrians);
            if (randomSize) {
                fleet = fleet.withRandomSize();
            } else {
                try {
                    fleet.validateNormal(total);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("Flotte: " + ex.getMessage());
                }
            }
            s = s.withFleet(fleet);
        } else {
            s = s.withWalking(new de.verkehrssimulation.walking.WalkingSetup(pedestrians, base.walking().extra()));
        }
        return s;
    }

    /** Kartenerzeugung: Variante und Startwert; liefert das Szenario oder {@code null}. */
    static Scenario generate(Component parent) {
        JComboBox<CityGenerator.Variant> variant = new JComboBox<>(CityGenerator.Variant.values());
        variant.setRenderer(new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof CityGenerator.Variant v ? v.label() : value, index,
                        selected, focus);
            }
        });
        JTextField seed = new JTextField(Long.toString(ScenarioLibrary.GENERATED_SEED), 8);
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 4));
        p.add(new JLabel("Variante"));
        p.add(variant);
        p.add(new JLabel("Kartenstartwert"));
        p.add(seed);
        while (true) {
            int answer = JOptionPane.showConfirmDialog(parent, p, "Karte erzeugen (gleicher Startwert = gleiche Karte)",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) {
                return null;
            }
            try {
                return ScenarioLibrary.generated((CityGenerator.Variant) variant.getSelectedItem(), Long.parseLong(seed.getText().trim()));
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(parent, "Kartenstartwert: „" + seed.getText() + "“ ist keine ganze Zahl.", "Eingabe prüfen",
                        JOptionPane.WARNING_MESSAGE);
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(parent, ex.getMessage(), "Karte abgelehnt", JOptionPane.WARNING_MESSAGE);
            }
        }
    }
}
