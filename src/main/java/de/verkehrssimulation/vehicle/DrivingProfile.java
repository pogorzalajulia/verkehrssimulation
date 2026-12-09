package de.verkehrssimulation.vehicle;

import de.verkehrssimulation.common.Require;

/**
 * Fahrprofil als Modifikator des Fahrverhaltens. Typgrenzen (Höchstgeschwindigkeit, Bremswerte)
 * bleiben immer wirksam. Ein absichtlich erzeugter Fehler ist ein eigenes, ausdrücklich benanntes
 * Profil ({@link #deliberateError()}) und gehört in ein eigenes, erkennbares Fehlerszenario
 * (Abschnitt 6.5). Er schaltet niemals Signalzustände oder die Freigabeprüfung an Knoten ab.
 *
 * @param deliberateError {@code true}: Das Fahrzeug übersieht vorausfahrende Fahrzeuge und Sperrflächen
 *                        (keine Folgeregelung, keine harte Sicherheitsgrenze) – nur im Fehlerszenario
 */
public record DrivingProfile(String id, String label, double freeSpeedFactor, double timeGapFactor,
                             boolean deliberateError) {

    /** Regeltreues Referenzprofil mit den Standardabständen. */
    public static final DrivingProfile REGULAR = new DrivingProfile("REGULAR", "regeltreu", 1.0, 1.0, false);

    /** Vorausschauendes Profil der Sandbox: 0,9-faches freies Zieltempo, 1,25-facher Zeitabstand. */
    public static final DrivingProfile ANTICIPATING = new DrivingProfile("ANTICIPATING", "vorausschauend", 0.9, 1.25, false);

    /**
     * Absichtlich erzeugter Fehler (S10, nur im Szenario „Kollision (Fehlerszenario)“): übersieht den
     * Vordermann. Dient dazu, eine tatsächliche Kollision aus den Bewegungen entstehen zu lassen.
     */
    public static final DrivingProfile INATTENTIVE = new DrivingProfile("INATTENTIVE",
            "unaufmerksam – übersieht Vordermann (Fehlerszenario)", 1.0, 1.0, true);

    /**
     * Fehlverhalten „zu schnell“ (S16): 1,2-faches freies Zieltempo, also bis 20 % über dem Straßenlimit; die
     * Typhöchstgeschwindigkeit bleibt die Grenze, Abstand, Freigaben und Signale gelten unverändert.
     */
    public static final DrivingProfile SPEEDING = new DrivingProfile("SPEEDING",
            "Fehlverhalten: zu schnell (Straßenlimit × 1,2)", 1.2, 1.0, false);

    /**
     * Fehlverhalten „missachtet Rot“ (S16): fährt trotz Rot oder Gelb in den Knoten ein, aber nur, wenn die Konfliktprüfung
     * es erlaubt (keine konfligierende Freigabe, Platz hinter dem Knoten). Absicht und tatsächliche Einfahrt werden getrennt
     * protokolliert; die Signalzustandsmaschine bleibt unberührt.
     */
    public static final DrivingProfile RED_LIGHT = new DrivingProfile("RED_LIGHT",
            "Fehlverhalten: missachtet Rot", 1.0, 1.0, false);

    /** Modellierte Regelverletzung eines Profils (Abschnitt 5.2). */
    public enum Violation {
        NONE("keine"),
        FOLLOWING("zu geringer Abstand – übersieht den Vordermann"),
        SPEEDING("zu schnelles Fahren"),
        RED_LIGHT("missachtetes Rotlicht");

        private final String label;

        Violation(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public DrivingProfile {
        Require.id(id, "Profil-ID");
        Require.inRange(freeSpeedFactor, 0.5, 1.2, "Tempofaktor");
        Require.inRange(timeGapFactor, 0.5, 2.0, "Zeitabstandsfaktor");
    }

    /**
     * Art der modellierten Regelverletzung; aus der Profil-ID abgeleitet, damit gespeicherte Profile (Zustandsdateien
     * aus S14/S15) unverändert lesbar bleiben.
     */
    public Violation violation() {
        return switch (id) {
            case "SPEEDING" -> Violation.SPEEDING;
            case "RED_LIGHT" -> Violation.RED_LIGHT;
            default -> deliberateError ? Violation.FOLLOWING : Violation.NONE;
        };
    }

    /** Alle benannten Profile in Anzeigereihenfolge (regeltreu zuerst). */
    public static java.util.List<DrivingProfile> all() {
        return java.util.List.of(REGULAR, ANTICIPATING, SPEEDING, RED_LIGHT, INATTENTIVE);
    }

    public static DrivingProfile byId(String id) {
        return switch (id) {
            case "REGULAR" -> REGULAR;
            case "ANTICIPATING" -> ANTICIPATING;
            case "INATTENTIVE" -> INATTENTIVE;
            case "SPEEDING" -> SPEEDING;
            case "RED_LIGHT" -> RED_LIGHT;
            default -> throw new IllegalArgumentException("Unbekanntes Fahrprofil '" + id + "'.");
        };
    }
}
