package com.example.inventory.service.imports.csv;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

class LimitedInputStream extends FilterInputStream {

    private final long maxBytes;
    private long count;

    LimitedInputStream(InputStream in, long maxBytes) {
        super(in);
        this.maxBytes = maxBytes;
    }

    @Override
    public int read() throws IOException {
        int b = super.read();
        if (b != -1) {
            count++;
            checkLimit();
        }
        return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int n = super.read(b, off, len);
        if (n > 0) {
            count += n;
            checkLimit();
        }
        return n;
    }

    private void checkLimit() {
        if (count > maxBytes) {
            throw new CsvFormatException("CSV file exceeds the maximum allowed size of " + maxBytes + " bytes");
        }
    }
}
