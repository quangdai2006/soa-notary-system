package com.vku.soa.client.core.http;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Flow;

public class MultipartFileBodyPublisher implements HttpRequest.BodyPublisher {
    private static final long PROGRESS_STEP_BYTES = 64L * 1024;

    private final String boundary;
    private final byte[] preamble;
    private final byte[] epilogue;
    private final Path file;
    private final long fileSize;
    private final long totalLength;
    private final HttpRequest.BodyPublisher delegate;

    public MultipartFileBodyPublisher(Map<String, String> textFields,
                                      String fileFieldName,
                                      Path file,
                                      String fileContentType,
                                      ProgressListener progressListener) throws IOException {
        this.boundary = "----SoaNotaryBoundary" + UUID.randomUUID().toString().replace("-", "");
        this.file = file;
        this.fileSize = Files.size(file);

        StringBuilder sb = new StringBuilder();
        if (textFields != null) {
            for (Map.Entry<String, String> entry : textFields.entrySet()) {
                sb.append("--").append(boundary).append("\r\n");
                sb.append("Content-Disposition: form-data; name=\"")
                  .append(sanitizeHeaderValue(entry.getKey())).append("\"\r\n");
                sb.append("Content-Type: text/plain; charset=UTF-8\r\n\r\n");
                sb.append(entry.getValue() == null ? "" : entry.getValue()).append("\r\n");
            }
        }

        String rawName = file.getFileName() != null ? file.getFileName().toString() : "upload.bin";
        String safeFileName = sanitizeHeaderValue(rawName);
        String ct = (fileContentType == null || fileContentType.isBlank())
                ? "application/octet-stream" : fileContentType;
        sb.append("--").append(boundary).append("\r\n");
        sb.append("Content-Disposition: form-data; name=\"")
          .append(sanitizeHeaderValue(fileFieldName))
          .append("\"; filename=\"").append(safeFileName).append("\"\r\n");
        sb.append("Content-Type: ").append(ct).append("\r\n\r\n");

        this.preamble = sb.toString().getBytes(StandardCharsets.UTF_8);
        this.epilogue = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        this.totalLength = this.preamble.length + this.fileSize + this.epilogue.length;

        this.delegate = HttpRequest.BodyPublishers.ofInputStream(() -> openStream(progressListener));
    }

    public String contentType() {
        return "multipart/form-data; boundary=" + boundary;
    }

    @Override
    public long contentLength() {
        return totalLength;
    }

    @Override
    public void subscribe(Flow.Subscriber<? super ByteBuffer> subscriber) {
        delegate.subscribe(subscriber);
    }

    private InputStream openStream(ProgressListener listener) {
        try {
            InputStream fileIn = new CountingInputStream(Files.newInputStream(file), fileSize, listener);
            List<InputStream> parts = List.of(
                    new ByteArrayInputStream(preamble),
                    fileIn,
                    new ByteArrayInputStream(epilogue)
            );
            return new SequenceInputStream(Collections.enumeration(parts));
        } catch (IOException e) {
            throw new UncheckedIOException("Khong the mo file upload: " + file, e);
        }
    }

    private static String sanitizeHeaderValue(String input) {
        if (input == null) return "";
        return input.replace("\r", "")
                .replace("\n", "")
                .replace("\"", "_")
                .replace("\\", "_");
    }

    private static final class CountingInputStream extends FilterInputStream {
        private final long totalBytes;
        private final ProgressListener listener;
        private long transferred = 0;
        private long lastReported = -1;

        CountingInputStream(InputStream in, long totalBytes, ProgressListener listener) {
            super(in);
            this.totalBytes = totalBytes;
            this.listener = listener;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) {
                transferred++;
                report(false);
            } else {
                report(true);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                transferred += n;
                report(false);
            } else if (n == -1) {
                report(true);
            }
            return n;
        }

        private void report(boolean force) {
            if (listener == null) return;
            if (force || lastReported < 0 || transferred - lastReported >= PROGRESS_STEP_BYTES
                    || transferred == totalBytes) {
                lastReported = transferred;
                listener.onProgress(transferred, totalBytes);
            }
        }
    }
}