package de.verkehrssimulation.map;

/** Art einer gerichteten Kante. Ein geometrisches Überkreuzen verbindet verschiedene Arten nicht. */
public enum EdgeKind {
    /** Fahrbahn für Kraftfahrzeuge (und ggf. Fahrräder). */
    ROAD,
    /** Baulich eigener Radweg. */
    BIKE_PATH,
    /** Gehweg. */
    FOOT_PATH,
    /** Gleis der Straßenbahn. */
    TRACK
}
