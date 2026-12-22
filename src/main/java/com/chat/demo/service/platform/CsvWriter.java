package com.chat.demo.service.platform;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * CSV (RFC 4180) para las exportaciones del panel. Empieza con BOM para que Excel lo abra en
 * UTF-8 (acentos). Los textos que empiezan con =, +, -, @, tab o retorno se prefijan con ' para
 * que una planilla no los ejecute como fórmula (los mensajes del chat los escribe cualquiera).
 */
public final class CsvWriter {

    public enum Delimiter {
        /** Coma: estándar (pandas, Google Sheets, Excel en inglés). */
        COMMA(','),
        /** Punto y coma: lo que espera Excel con configuración regional en español. */
        SEMICOLON(';');

        private final char value;

        Delimiter(char value) {
            this.value = value;
        }
    }

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Writer out;
    private final char delimiter;

    public CsvWriter(Writer out, Delimiter delimiter) {
        this.out = out;
        this.delimiter = delimiter.value;
        write("\uFEFF");
    }

    public CsvWriter row(Object... values) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                line.append(delimiter);
            }
            line.append(cell(values[i]));
        }
        line.append("\r\n");
        write(line.toString());
        return this;
    }

    public CsvWriter row(List<?> values) {
        return row(values.toArray());
    }

    public void flush() {
        try {
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String cell(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime.format(DATE_TIME);
        }
        if (value instanceof LocalDate date) {
            return date.toString();
        }
        String text = value.toString();
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.indexOf(delimiter) >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0
                || text.indexOf('\r') >= 0) {
            text = '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }

    private void write(String text) {
        try {
            out.write(text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
