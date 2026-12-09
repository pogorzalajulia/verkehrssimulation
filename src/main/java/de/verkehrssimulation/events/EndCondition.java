package de.verkehrssimulation.events;

/** Definierte Ende-Bedingung eines Ereignisses (Abschnitt 6.5.1, Spalte „Ende und Rückwirkung“). */
public enum EndCondition {
    /** Endtermin: entfernt nur die Wirkungen dieses Ereignisses (Baustelle, befristete Sperrung). */
    AT_TIME("Endtermin"),
    /** Ausdrücklicher manueller Freigabebefehl für genau diesen Grund (Sperre ohne Endzeit). */
    MANUAL_RELEASE("manuelle Freigabe"),
    /** Abschluss aller erforderlichen Aufgaben (Unfall, Panne); nie nach einer pauschalen Frist. */
    TASKS_COMPLETE("Abschluss aller Aufgaben"),
    /** Endtermin, danach geordneter Wiederanlauf der Ampelanlage nach Abschnitt 6.3. */
    SIGNAL_RESTART("Endtermin, dann geordneter Wiederanlauf"),
    /** Ende des Nachfragefensters; entstandene Fahrten laufen regulär weiter. */
    WINDOW_END("Ende des Nachfragefensters"),
    /** Nächster Wetterwechsel. */
    NEXT_WEATHER("nächster Wetterwechsel");

    private final String label;

    EndCondition(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
