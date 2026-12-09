package de.verkehrssimulation.storage.json;

/** Syntaxfehler im JSON-Dokument mit Zeile und Spalte (1-basiert; −1, wenn schon die Kodierung fehlerhaft ist). */
public final class JsonSyntaxException extends Exception {

    private static final long serialVersionUID = 1L;
    private final int line;
    private final int column;

    public JsonSyntaxException(String message, int line, int column) {
        super(line > 0 ? "Zeile " + line + ", Spalte " + column + ": " + message : message);
        this.line = line;
        this.column = column;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }
}
