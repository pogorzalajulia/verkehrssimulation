package de.verkehrssimulation.ui.view;

import de.verkehrssimulation.statistics.RunResult;

/** Testzugang zu den paketinternen Darstellungsregeln der Ergebnisansicht. */
public final class ResultDialogAccess {

    private ResultDialogAccess() {
    }

    public static String value(double v, String unit) {
        return ResultDialog.value(v, unit);
    }

    public static String header(RunResult r) {
        return ResultDialog.header(r);
    }
}
