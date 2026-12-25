package com.github.lutzluca.btrbz.data;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpHeaders;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/** Shared bounded HTTP response stream with optional gzip decoding. */
public final class BoundedHttpStreams {

    private BoundedHttpStreams() {}

    public static InputStream openBounded(
        InputStream raw,
        HttpHeaders headers,
        long limit
    ) throws IOException {
        try {
            InputStream decoded = isGzipEncoded(headers)
                ? new GZIPInputStream(new BufferedInputStream(raw))
                : new BufferedInputStream(raw);
            return new BoundedInputStream(decoded, limit);
        } catch (IOException | RuntimeException err) {
            try {
                raw.close();
            } catch (IOException | RuntimeException suppressed) {
                err.addSuppressed(suppressed);
            }
            throw err;
        }
    }

    public static boolean isGzipEncoded(HttpHeaders headers) {
        for (String value : headers.allValues("Content-Encoding")) {
            if (value == null) {
                continue;
            }
            int start = 0;
            while (start <= value.length()) {
                int comma = value.indexOf(',', start);
                int end = comma < 0 ? value.length() : comma;
                String normalized = value.substring(start, end).trim().toLowerCase(Locale.ROOT);
                if ("gzip".equals(normalized) || "x-gzip".equals(normalized)) {
                    return true;
                }
                if (comma < 0) {
                    break;
                }
                start = comma + 1;
            }
        }
        return false;
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private final long limit;
        private long count;

        private BoundedInputStream(InputStream in, long limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                this.count++;
                if (this.count > this.limit) {
                    throw new IOException("Response exceeds maximum size limit of " + this.limit + " bytes");
                }
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                this.count += n;
                if (this.count > this.limit) {
                    throw new IOException("Response exceeds maximum size limit of " + this.limit + " bytes");
                }
            }
            return n;
        }
    }
}
