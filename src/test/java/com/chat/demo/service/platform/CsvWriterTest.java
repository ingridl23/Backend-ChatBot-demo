package com.chat.demo.service.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.StringWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

class CsvWriterTest {

    private static String write(CsvWriter.Delimiter delimiter, Object... values) {
        StringWriter out = new StringWriter();
        new CsvWriter(out, delimiter).row(values).flush();
        return out.toString();
    }

    @Test
    void startsWithBomAndEndsRowsWithCrLf() {
        assertEquals("\uFEFFa,1,true,\r\n", write(CsvWriter.Delimiter.COMMA, "a", 1, true, null));
    }

    @Test
    void quotesDelimitersQuotesAndLineBreaks() {
        assertEquals("\uFEFF\"a,b\",\"di \"\"hola\"\"\",\"x\ny\"\r\n",
                write(CsvWriter.Delimiter.COMMA, "a,b", "di \"hola\"", "x\ny"));
        // Con punto y coma la coma ya no obliga a citar.
        assertEquals("\uFEFFa,b;c\r\n", write(CsvWriter.Delimiter.SEMICOLON, "a,b", "c"));
    }

    @Test
    void neutralizesFormulasInTextButNotInNumbers() {
        assertEquals("\uFEFF'=1+1,'@cmd,'-2,-2\r\n", write(CsvWriter.Delimiter.COMMA, "=1+1", "@cmd", "-2", -2));
    }

    @Test
    void formatsDates() {
        assertEquals("\uFEFF2026-12-22,2026-12-22 08:05:03\r\n", write(CsvWriter.Delimiter.COMMA,
                LocalDate.of(2026, 12, 22), LocalDateTime.of(2026, 12, 22, 8, 5, 3, 999)));
    }
}
