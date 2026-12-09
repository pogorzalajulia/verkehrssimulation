package de.verkehrssimulation.map;

import java.util.List;

/**
 * Sammelt alle Prüffehler eines Kartenentwurfs. Jeder Fehler nennt einen Pfad im Stil der
 * JSON-Datei (z. B. {@code $.edges[1].to}), damit Editor und Ladefunktion die Stelle anzeigen können.
 */
public final class MapValidationException extends Exception {

    private static final long serialVersionUID = 1L;

    /** Ein einzelner Befund mit Pfad und Klartext. */
    public record Problem(String path, String message) {
        @Override
        public String toString() {
            return path + ": " + message;
        }
    }

    private final transient List<Problem> problems;

    public MapValidationException(List<Problem> problems) {
        super(buildMessage(problems));
        this.problems = List.copyOf(problems);
    }

    public List<Problem> problems() {
        return problems;
    }

    private static String buildMessage(List<Problem> problems) {
        StringBuilder sb = new StringBuilder("Karte ungültig (" + problems.size() + " Befund(e)):");
        for (Problem p : problems) {
            sb.append("\n  ").append(p);
        }
        return sb.toString();
    }
}
