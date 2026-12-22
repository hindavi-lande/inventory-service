package com.example.inventory.service.imports.csv;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Streaming RFC 4180 style CSV reader.
 *
 * Handles a leading UTF-8 BOM, CRLF/LF/CR line endings, quoted fields containing
 * commas and doubled quotes, and rejects malformed quoting with CsvFormatException.
 * Rows are produced lazily one at a time.
 */
public class StreamingCsvReader implements Closeable {

    public static final List<String> EXPECTED_HEADER = List.of(
            "sku", "name", "category", "quantity", "unitPrice", "reorderLevel", "warehouseCode");

    private final PushbackReader reader;
    private int recordNumber = 0;
    private boolean bomChecked = false;

    public StreamingCsvReader(InputStream in, long maxBytes) {
        this.reader = new PushbackReader(
                new BufferedReader(new InputStreamReader(new LimitedInputStream(in, maxBytes), StandardCharsets.UTF_8)),
                2);
    }

    /**
     * Reads the next CSV record, or returns null at end of stream.
     */
    public CsvRow readRow() throws IOException {
        int c;
        if (!bomChecked) {
            bomChecked = true;
            c = reader.read();
            if (c == 0xFEFF) {
                c = reader.read();
            }
        } else {
            c = reader.read();
        }
        if (c == -1) {
            return null;
        }

        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean quotedField = false;
        boolean justClosedQuote = false;

        while (true) {
            if (c == -1) {
                if (inQuotes) {
                    throw new CsvFormatException("Malformed CSV: unterminated quoted field in row " + (recordNumber + 1));
                }
                fields.add(field.toString());
                recordNumber++;
                return new CsvRow(recordNumber, fields);
            }

            if (inQuotes) {
                if (c == '"') {
                    int next = reader.read();
                    if (next == '"') {
                        field.append('"');
                        c = reader.read();
                    } else {
                        inQuotes = false;
                        justClosedQuote = true;
                        c = next;
                    }
                } else {
                    field.append((char) c);
                    c = reader.read();
                }
                continue;
            }

            if (justClosedQuote) {
                if (c == ',') {
                    fields.add(field.toString());
                    field.setLength(0);
                    quotedField = false;
                    justClosedQuote = false;
                    c = reader.read();
                    continue;
                }
                if (c == '\r') {
                    int next = reader.read();
                    if (next != -1 && next != '\n') {
                        reader.unread(next);
                    }
                    fields.add(field.toString());
                    recordNumber++;
                    return new CsvRow(recordNumber, fields);
                }
                if (c == '\n') {
                    fields.add(field.toString());
                    recordNumber++;
                    return new CsvRow(recordNumber, fields);
                }
                if (c == -1) {
                    continue;
                }
                throw new CsvFormatException(
                        "Malformed CSV: unexpected character after closing quote in row " + (recordNumber + 1));
            }

            if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
                quotedField = false;
                c = reader.read();
                continue;
            }
            if (c == '\r' || c == '\n') {
                if (c == '\r') {
                    int next = reader.read();
                    if (next != -1 && next != '\n') {
                        reader.unread(next);
                    }
                }
                fields.add(field.toString());
                recordNumber++;
                return new CsvRow(recordNumber, fields);
            }
            if (c == '"') {
                if (field.length() == 0 && !quotedField) {
                    quotedField = true;
                    inQuotes = true;
                    c = reader.read();
                } else {
                    throw new CsvFormatException(
                            "Malformed CSV: unexpected quote in unquoted field in row " + (recordNumber + 1));
                }
                continue;
            }

            field.append((char) c);
            c = reader.read();
        }
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
