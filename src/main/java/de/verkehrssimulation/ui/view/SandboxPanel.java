package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.map.Place;
import de.verkehrssimulation.map.RoadNetwork;
import de.verkehrssimulation.simulation.SandboxCommands;
import de.verkehrssimulation.simulation.SimulationSnapshot;
import de.verkehrssimulation.simulation.VehicleSnapshot;
import de.verkehrssimulation.ui.controller.SimulationController;
import de.verkehrssimulation.vehicle.VehicleType;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Sandbox-Bedienung (Katalog E3, Interviewpunkt 08): Ziel für das ausgewählte Fahrzeug manuell
 * zuweisen, Fahrzeuge hinzufügen und – nach Bestätigung mit den konkreten Folgen – entfernen. Alle
 * Aktionen werden als Befehle an der nächsten Tickgrenze wirksam und erscheinen im Protokoll.
 */
public final class SandboxPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final transient SimulationController controller;
    private final transient Supplier<Selection> selection;
    private final JComboBox<String> destination = new JComboBox<>();
    private final JComboBox<VehicleType> addType = new JComboBox<>(VehicleType.values());
    private final JComboBox<String> addPlace = new JComboBox<>();
    /** Fahrprofil für neue Fahrzeuge (S16): regeltreu, vorausschauend oder ein klar bezeichnetes Fehlverhalten. */
    private final JComboBox<String> addProfile = new JComboBox<>(new String[] {"regeltreu", "vorausschauend",
            "Fehlverhalten: zu schnell", "Fehlverhalten: missachtet Rot"});
    private static final List<String> ADD_PROFILE_IDS = List.of("REGULAR", "ANTICIPATING", "SPEEDING", "RED_LIGHT");
    private final JButton assign = new JButton("Ziel zuweisen");
    private final JButton remove = new JButton("Auswahl entfernen");
    private final JLabel hint = new JLabel(" ");
    private final JLabel signalTitle = new JLabel("Ampel: Kreuzung mit Ampel anklicken");
    private final JComboBox<String> signalMode = new JComboBox<>(new String[] {"Stadtvorgabe", "fest", "adaptiv"});
    private final JButton applyMode = new JButton("Modus setzen");
    private final JButton sensorFail = new JButton("Sensoren aus");
    private final JButton sensorRepair = new JButton("Sensoren ein");
    private final JButton signalFail = new JButton("Ampelausfall");
    private final JButton signalOn = new JButton("Ampel ein");
    private final JComboBox<de.verkehrssimulation.environment.Weather> weather =
            new JComboBox<>(de.verkehrssimulation.environment.Weather.values());
    private final JButton applyWeather = new JButton("Wetter setzen");
    private final JButton breakdown = new JButton("Panne");
    private final JComboBox<de.verkehrssimulation.events.Severity> severity =
            new JComboBox<>(de.verkehrssimulation.events.Severity.values());
    private final JButton accident = new JButton("Unfall");
    private final JButton hornOn = new JButton("Horn an");
    private final JButton hornOff = new JButton("Horn aus");
    private final JLabel roadTitle = new JLabel("Straße: in der Karte anklicken");
    private final JButton closeRoad = new JButton("Richtung sperren");
    private final JButton construction = new JButton("Baustelle rechte Spur");
    private final JComboBox<String> footStart = new JComboBox<>();
    private final JButton placePedestrian = new JButton("Fußgänger setzen");
    private final List<String> footNodes = new ArrayList<>();
    private final List<String> placeIds = new ArrayList<>();
    private String networkKey = "";

    public SandboxPanel(SimulationController controller, Supplier<Selection> selection) {
        this.controller = controller;
        this.selection = selection;
        setBorder(BorderFactory.createTitledBorder("Sandbox"));
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        destination.setPrototypeDisplayValue("Wohnhof Lindenstraße");
        addPlace.setPrototypeDisplayValue("Wohnhof Lindenstraße");
        addType.setRenderer(new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                          boolean selected, boolean focus) {
                Object text = value instanceof VehicleType t ? t.label() : value;
                return super.getListCellRendererComponent(list, text, index, selected, focus);
            }
        });
        JButton addButton = new JButton("hinzufügen");
        add(row(new JLabel("Ziel:"), destination));
        add(row(assign, remove));
        add(row(new JLabel("Neu:"), addType, addProfile));
        add(row(new JLabel("an:"), addPlace, addButton));
        add(row(signalTitle));
        add(row(signalMode, applyMode));
        add(row(sensorFail, sensorRepair));
        add(row(signalFail, signalOn));
        add(row(new JLabel("Wetter:"), weather, applyWeather));
        add(row(new JLabel("Auswahl:"), breakdown, severity, accident));
        add(row(new JLabel("Einsatzfahrzeug:"), hornOn, hornOff));
        add(row(roadTitle));
        add(row(closeRoad, construction));
        add(row(new JLabel("Gehweg:"), footStart, placePedestrian));
        add(row(hint));
        weather.setRenderer(labelRenderer());
        severity.setRenderer(labelRenderer());
        applyWeather.addActionListener(e -> {
            de.verkehrssimulation.environment.Weather w = (de.verkehrssimulation.environment.Weather) weather.getSelectedItem();
            controller.submit(new SandboxCommands.SetWeather(w));
            hint.setText("Wetter " + w.label() + " beauftragt – Modus wird „manuell“.");
        });
        breakdown.addActionListener(e -> {
            Integer id = selectedVehicle();
            if (id != null) {
                controller.submit(new SandboxCommands.TriggerBreakdown(id));
                hint.setText("Panne V" + id + " beauftragt – Ergebnis im Protokoll.");
            }
        });
        accident.addActionListener(e -> {
            Integer id = selectedVehicle();
            if (id != null) {
                de.verkehrssimulation.events.Severity sev = (de.verkehrssimulation.events.Severity) severity.getSelectedItem();
                controller.submit(new SandboxCommands.TriggerAccident(id, sev));
                hint.setText("Unfall V" + id + " (" + sev.label() + ") beauftragt.");
            }
        });
        hornOn.addActionListener(e -> horn(true));
        hornOff.addActionListener(e -> horn(false));
        closeRoad.addActionListener(e -> {
            String road = selectedRoad();
            if (road != null) {
                controller.submit(new SandboxCommands.CloseRoad(road));
                hint.setText("Sperrung " + road + " beauftragt – Freigabe in der Ereignisliste.");
            }
        });
        construction.addActionListener(e -> {
            String road = selectedRoad();
            SimulationSnapshot snapshot = controller.snapshot();
            if (road != null && snapshot != null) {
                de.verkehrssimulation.map.Lane lane = snapshot.network().road(road).lanes().get(0);
                double from = lane.lengthM() * 0.3;
                double to = lane.lengthM() * 0.6;
                controller.submit(new SandboxCommands.StartConstruction(lane.id(), from, to, 900, 20));
                hint.setText("Baustelle auf " + lane.id() + " (900 s, Nachbarspur 20 km/h) beauftragt.");
            }
        });
        applyMode.addActionListener(e -> {
            String node = selectedSignal();
            if (node != null) {
                de.verkehrssimulation.traffic.SignalMode mode = switch (signalMode.getSelectedIndex()) {
                    case 1 -> de.verkehrssimulation.traffic.SignalMode.FIXED;
                    case 2 -> de.verkehrssimulation.traffic.SignalMode.ADAPTIVE;
                    default -> null;
                };
                controller.submit(new SandboxCommands.SetSignalMode(node, mode));
                hint.setText("Modus für " + node + " beauftragt – wirkt an der nächsten sicheren Phasengrenze.");
            }
        });
        sensorFail.addActionListener(e -> signalCommand(node -> new SandboxCommands.SetSensorFailure(node, null, true),
                "Sensorausfall"));
        sensorRepair.addActionListener(e -> signalCommand(node -> new SandboxCommands.SetSensorFailure(node, null, false),
                "Sensorreparatur"));
        signalFail.addActionListener(e -> signalCommand(node -> new SandboxCommands.SetSignalFailure(node, true), "Ampelausfall"));
        signalOn.addActionListener(e -> signalCommand(node -> new SandboxCommands.SetSignalFailure(node, false), "Einschalten"));
        assign.addActionListener(e -> {
            Integer id = selectedVehicle();
            if (id != null && destination.getSelectedIndex() >= 0) {
                controller.submit(new SandboxCommands.AssignDestination(id, placeIds.get(destination.getSelectedIndex())));
                hint.setText("Ziel für V" + id + " beauftragt (wirkt am nächsten Tick).");
            }
        });
        addButton.addActionListener(e -> {
            if (addPlace.getSelectedIndex() >= 0) {
                String profile = ADD_PROFILE_IDS.get(Math.max(0, addProfile.getSelectedIndex()));
                VehicleType type = (VehicleType) addType.getSelectedItem();
                String place = placeIds.get(addPlace.getSelectedIndex());
                controller.submit(profile.equals("REGULAR") ? new SandboxCommands.AddVehicle(type, place)
                        : new SandboxCommands.AddVehicleWithProfile(type, place, profile));
                hint.setText("Hinzufügen beauftragt – Ergebnis im Ereignisprotokoll.");
            }
        });
        remove.addActionListener(e -> confirmRemoval());
        placePedestrian.addActionListener(e -> {
            if (footStart.getSelectedIndex() >= 0) {
                String node = footNodes.get(footStart.getSelectedIndex());
                controller.submit(new SandboxCommands.PlacePedestrian(node));
                hint.setText("Fußgänger an " + footStart.getSelectedItem() + " beauftragt – geht zu einem erreichbaren Ziel.");
            }
        });
        for (Component c : List.of(destination, addType, addProfile, addPlace, assign, addButton, remove, signalMode, applyMode, sensorFail,
                sensorRepair, signalFail, signalOn, weather, applyWeather, breakdown, severity, accident, closeRoad, construction,
                footStart, placePedestrian)) {
            c.setFocusable(false);
        }
    }

    private static JPanel row(Component... components) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        for (Component c : components) {
            p.add(c);
        }
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /** Gewählte Kreuzung, sofern sie eine Ampelanlage hat. */
    private String selectedSignal() {
        Selection s = selection.get();
        SimulationSnapshot snapshot = controller.snapshot();
        if (s == null || s.kind() != Selection.Kind.INTERSECTION || snapshot == null || !snapshot.signals().containsKey(s.id())) {
            return null;
        }
        return s.id();
    }

    private void signalCommand(java.util.function.Function<String, de.verkehrssimulation.simulation.SimulationCommand> factory,
                               String what) {
        String node = selectedSignal();
        if (node != null) {
            controller.submit(factory.apply(node));
            hint.setText(what + " an " + node + " beauftragt – Ergebnis im Ereignisprotokoll.");
        }
    }

    private static javax.swing.ListCellRenderer<Object> labelRenderer() {
        return new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                          boolean selected, boolean focus) {
                Object text = value instanceof de.verkehrssimulation.environment.Weather w ? w.label()
                        : value instanceof de.verkehrssimulation.events.Severity sv ? sv.label() : value;
                return super.getListCellRendererComponent(list, text, index, selected, focus);
            }
        };
    }

    private String selectedRoad() {
        Selection s = selection.get();
        return s != null && s.kind() == Selection.Kind.ROAD ? s.id() : null;
    }

    private void horn(boolean on) {
        Integer id = selectedVehicle();
        if (id != null) {
            controller.submit(new SandboxCommands.SetHorn(id, on));
            hint.setText("Martinshorn V" + id + (on ? " ein" : " aus – Platzmachen nur noch bei Sicht") + ".");
        }
    }

    private Integer selectedVehicle() {
        Selection s = selection.get();
        return s != null && s.kind() == Selection.Kind.VEHICLE ? s.vehicleId() : null;
    }

    private void confirmRemoval() {
        Integer id = selectedVehicle();
        SimulationSnapshot snapshot = controller.snapshot();
        VehicleSnapshot v = id == null || snapshot == null ? null : snapshot.vehicle(id);
        if (v == null) {
            return;
        }
        String consequence = v.onRoad()
                ? "Die laufende Fahrt nach " + v.destinationName() + " wird abgebrochen (zählt nicht als Ankunft)."
                : "Das Fahrzeug steht geparkt; sein Stellplatz wird frei.";
        int answer = JOptionPane.showConfirmDialog(this, v.label() + " (" + v.type().label() + ") entfernen?\n" + consequence
                + "\nOffene Fahrten im Plan: " + v.plan().size(), "Fahrzeug entfernen", JOptionPane.OK_CANCEL_OPTION);
        if (answer == JOptionPane.OK_OPTION) {
            controller.submit(new SandboxCommands.RemoveVehicle(id));
            hint.setText(v.label() + " wird entfernt.");
        } else {
            hint.setText("Entfernen abgebrochen – nichts geändert.");
        }
    }

    public void update(SimulationSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        RoadNetwork network = snapshot.network();
        String key = network.id() + "#" + network.revision();
        if (!key.equals(networkKey)) {
            networkKey = key;
            placeIds.clear();
            destination.removeAllItems();
            addPlace.removeAllItems();
            for (Place p : network.places().values()) {
                placeIds.add(p.id());
                destination.addItem(p.name());
                addPlace.addItem(p.name());
            }
            footNodes.clear();
            footStart.removeAllItems();
            for (String node : de.verkehrssimulation.walking.FootRouter.endpoints(network)) {
                footNodes.add(node);
                footStart.addItem(network.intersection(node).name());
            }
        }
        footStart.setEnabled(!footNodes.isEmpty());
        placePedestrian.setEnabled(!footNodes.isEmpty());
        boolean vehicleSelected = selectedVehicle() != null;
        assign.setEnabled(vehicleSelected);
        remove.setEnabled(vehicleSelected);
        VehicleSnapshot sv = vehicleSelected ? snapshot.vehicle(selectedVehicle()) : null;
        boolean driving = sv != null && sv.state() == de.verkehrssimulation.vehicle.VehicleState.DRIVING;
        breakdown.setEnabled(driving);
        boolean emergency = sv != null && sv.type().isEmergencyType();
        hornOn.setEnabled(emergency);
        hornOff.setEnabled(emergency);
        accident.setEnabled(driving);
        severity.setEnabled(driving);
        String road = selectedRoad();
        closeRoad.setEnabled(road != null);
        construction.setEnabled(road != null && snapshot.network().hasRoad(road) && snapshot.network().road(road).lanes().size() > 1);
        roadTitle.setText(road == null ? "Straße: in der Karte anklicken" : "Straße " + road);

        String node = selectedSignal();
        for (Component c : List.of(signalMode, applyMode, sensorFail, sensorRepair, signalFail, signalOn)) {
            c.setEnabled(node != null);
        }
        if (node == null) {
            signalTitle.setText("Ampel: Kreuzung mit Ampel anklicken");
        } else {
            SimulationSnapshot.SignalView view = snapshot.signals().get(node);
            signalTitle.setText("Ampel " + node + ": " + view.status().mode());
        }
    }
}
