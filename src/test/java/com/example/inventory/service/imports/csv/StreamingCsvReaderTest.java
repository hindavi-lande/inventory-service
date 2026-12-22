package com.example.inventory.service.imports.csv;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StreamingCsvReaderTest {

    private StreamingCsvReader reader(String content, long maxBytes) {
        return new StreamingCsvReader(
                new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), maxBytes);
    }

    @Test
    void parsesBomCrLfQuotedCommasAndEscapedQuotes() throws Exception {
        String csv = "\uFEFFsku,name,category,quantity,unitPrice,reorderLevel,warehouseCode\r\n"
                + "SKU-1,\"Widget, Large\",\"Cat \"\"A\"\"\",5,10.50,2,DEFAULT\r\n"
                + "SKU-2,Plain,Other,1,2.00,0,DEFAULT\r\n";

        try (StreamingCsvReader csvReader = reader(csv, 4096)) {
            CsvRow header = csvReader.readRow();
            assertNotNull(header);
            assertEquals(1, header.rowNumber());
            assertEquals(StreamingCsvReader.EXPECTED_HEADER, header.values());

            CsvRow first = csvReader.readRow();
            assertNotNull(first);
            assertEquals(2, first.rowNumber());
            assertEquals(List.of("SKU-1", "Widget, Large", "Cat \"A\"", "5", "10.50", "2", "DEFAULT"),
                    first.values());

            CsvRow second = csvReader.readRow();
            assertNotNull(second);
            assertEquals(3, second.rowNumber());
            assertEquals("SKU-2", second.values().get(0));
            assertNull(csvReader.readRow());
        }
    }

    @Test
    void acceptsLfLineEndingsAndEscapedQuotes() throws Exception {
        String csv = "a,b\n\"x,y\",\"he said \"\"hi\"\"\"\n";
        try (StreamingCsvReader csvReader = reader(csv, 1024)) {
            assertEquals(List.of("a", "b"), csvReader.readRow().values());
            CsvRow row = csvReader.readRow();
            assertNotNull(row);
            assertEquals(List.of("x,y", "he said \"hi\""), row.values());
            assertNull(csvReader.readRow());
        }
    }

    @Test
    void rejectsUnterminatedQuotedField() throws Exception {
        String csv = "a,b\n\"unterminated,value\n";
        StreamingCsvReader csvReader = reader(csv, 1024);
        csvReader.readRow();
        assertThrows(CsvFormatException.class, csvReader::readRow);
    }

    @Test
    void rejectsUnexpectedQuoteInUnquotedField() throws Exception {
        String csv = "a,b\nva\"lue,other\n";
        StreamingCsvReader csvReader = reader(csv, 1024);
        csvReader.readRow();
        assertThrows(CsvFormatException.class, csvReader::readRow);
    }

    @Test
    void rejectsContentAfterClosingQuote() throws Exception {
        String csv = "a,b\n\"value\"x,other\n";
        StreamingCsvReader csvReader = reader(csv, 1024);
        csvReader.readRow();
        assertThrows(CsvFormatException.class, csvReader::readRow);
    }

    @Test
    void rejectsFilesLargerThanLimit() {
        String csv = "a,b\n" + "x".repeat(100) + ",y\n";
        StreamingCsvReader csvReader = reader(csv, 10);
        assertThrows(CsvFormatException.class, csvReader::readRow);
    }
}
