package de.verkehrssimulation.map;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Gerichtete Kante des Netzes. Eine Straße mit Gegenverkehr besteht aus zwei Straßen mit eigener ID
 * (z. B. {@code W-K} und {@code K-W}); eine Einbahnstraße nur aus einer.
 *
 * <p>{@link #lengthM()} ist die Länge der Mittellinie von Knotenmitte zu Knotenmitte und dient dem
 * Routing. Die tatsächlich befahrene Strecke ergibt sich aus Spuren und Fahrbeziehungen und ist bei
 * gerader Durchfahrt gleich lang.</p>
 */
public final class Road {

    private final String id;
    private final String name;
    private final RoadClass roadClass;
    private final String fromId;
    private final String toId;
    private final Polyline centerline;
    private final double speedLimitMps;
    private final String oppositeRoadId;
    private final List<Lane> lanes;

    Road(String id, String name, RoadClass roadClass, String fromId, String toId, Polyline centerline,
         double speedLimitMps, String oppositeRoadId, List<RoadNetwork.LaneSpec> laneSpecs,
         double startSetbackM, double endSetbackM) {
        this.id = id;
        this.name = name == null || name.isBlank() ? id : name;
        this.roadClass = roadClass;
        this.fromId = fromId;
        this.toId = toId;
        this.centerline = centerline;
        this.speedLimitMps = speedLimitMps;
        this.oppositeRoadId = oppositeRoadId;
        List<Lane> built = new ArrayList<>();
        double totalWidth = 0.0;
        for (RoadNetwork.LaneSpec spec : laneSpecs) {
            totalWidth += spec.widthM();
        }
        for (int i = 0; i < laneSpecs.size(); i++) {
            double offset = 0.0;
            for (int j = i + 1; j < laneSpecs.size(); j++) {
                offset += laneSpecs.get(j).widthM();
            }
            offset += laneSpecs.get(i).widthM() / 2.0;
            if (oppositeRoadId == null) {
                offset -= totalWidth / 2.0; // Einbahnstraße: Spurbündel mittig auf der Linie
            }
            Polyline shifted = centerline.offset(offset);
            Polyline trimmed = shifted.sub(startSetbackM, shifted.length() - endSetbackM);
            built.add(new Lane(this, i, laneSpecs.get(i).widthM(), offset, laneSpecs.get(i).allowed(), trimmed));
        }
        this.lanes = Collections.unmodifiableList(built);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public RoadClass roadClass() {
        return roadClass;
    }

    public EdgeKind kind() {
        return roadClass.edgeKind();
    }

    public String fromId() {
        return fromId;
    }

    public String toId() {
        return toId;
    }

    public Polyline centerline() {
        return centerline;
    }

    /** Länge Knotenmitte bis Knotenmitte in Metern. */
    public double lengthM() {
        return centerline.length();
    }

    public double speedLimitMps() {
        return speedLimitMps;
    }

    public Optional<String> oppositeRoadId() {
        return Optional.ofNullable(oppositeRoadId);
    }

    public boolean isOneWay() {
        return oppositeRoadId == null;
    }

    public List<Lane> lanes() {
        return lanes;
    }

    public Lane lane(int index) {
        return lanes.get(index);
    }

    public boolean allows(AccessClass access) {
        for (Lane lane : lanes) {
            if (lane.allows(access)) {
                return true;
            }
        }
        return false;
    }

    /** Gesamtbreite aller Spuren dieser Richtung in Metern. */
    public double totalWidthM() {
        double w = 0;
        for (Lane lane : lanes) {
            w += lane.widthM();
        }
        return w;
    }

    @Override
    public String toString() {
        return "Straße " + id + " (" + fromId + " → " + toId + ")";
    }
}
