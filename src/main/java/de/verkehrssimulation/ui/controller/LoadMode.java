package de.verkehrssimulation.ui.controller;

/** Verhalten unter Last (Interviewpunkte 91/92). */
public enum LoadMode {
    /** Voreinstellung: kein logischer Schritt wird ausgelassen; der Lauf darf langsamer als Echtzeit werden. */
    ACCURACY("Genauigkeit"),
    /** Höchstens fünf nachgeholte Ticks je Aufruf; überzählige Echtzeit-Anforderungen werden verworfen und gezählt. */
    PREFER_DISPLAY("Darstellung bevorzugen");

    private final String label;

    LoadMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
