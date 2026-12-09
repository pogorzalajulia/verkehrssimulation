package de.verkehrssimulation.ui.view;

/** Zwei Ansichten desselben Simulationszustands (Interviewpunkt 53). */
public enum ViewMode {
    DETAIL("Detailansicht"),
    ANALYSIS("Analyseansicht");

    private final String label;

    ViewMode(String label) {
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
