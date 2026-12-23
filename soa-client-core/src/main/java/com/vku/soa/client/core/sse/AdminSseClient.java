package com.vku.soa.client.core.sse;

import com.google.gson.Gson;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.CorrelationIdGenerator;
import com.vku.soa.contract.dto.ApiErrorDTO;
import com.vku.soa.contract.dto.ClusterSnapshotDTO;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public class AdminSseClient implements AutoCloseable {
    public enum ConnectionMode {
        CONNECTING,
        SSE_LIVE,
        POLLING_FALLBACK,
        STOPPED
    }

    public interface Listener {
        void onModeChanged(ConnectionMode mode, String reason);
        void onSseEvent(String eventName, String eventId, String dataJson);
        void onSnapshot(ClusterSnapshotDTO snapshot, boolean fromPolling);
        void onHeartbeat();
        void onError(String message);
    }

    private static final Gson GSON = new Gson();

    private final ClientConfig config;
    private final Listener listener;
    private final HttpClient httpClient;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong lastActivityMs = new AtomicLong(0);
    private final AtomicReference<InputStream> activeStreamRef = new AtomicReference<>();
    private final AtomicReference<String> lastEventIdRef = new AtomicReference<>();

    private ExecutorService sseExecutor;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> pollFuture;
    private ScheduledFuture<?> watchdogFuture;

    public AdminSseClient(ClientConfig config, Listener listener) {
        this.config = config;
        this.listener = listener;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(config.getTimeoutMs()))
                .build();
    }

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        this.scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "soa-admin-scheduler");
            t.setDaemon(true);
            return t;
        });

        if (!config.isSseEnabled()) {
            listener.onModeChanged(ConnectionMode.POLLING_FALLBACK, "sse.enabled=false");
            startPolling();
            return;
        }

        listener.onModeChanged(ConnectionMode.CONNECTING, "Dang ket noi SSE...");
        this.sseExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "soa-admin-sse");
            t.setDaemon(true);
            return t;
        });
        this.watchdogFuture = scheduler.scheduleAtFixedRate(
                this::checkIdle, 2, 2, TimeUnit.SECONDS);
        this.sseExecutor.submit(this::runSseLoop);
    }

    private void runSseLoop() {
        int backoffMs = config.getSseReconnectBaseMs();
        while (running.get()) {
            try {
                lastActivityMs.set(System.currentTimeMillis());
                boolean authDenied = connectAndReadStream();
                if (!running.get()) break;

                startPolling();
                if (authDenied) {
                    backoffMs = config.getSseReconnectMaxMs();
                    listener.onModeChanged(ConnectionMode.POLLING_FALLBACK,
                            "Bi tu choi quyen SSE (401/403) - thu lai sau " + backoffMs + "ms");
                } else {
                    listener.onModeChanged(ConnectionMode.POLLING_FALLBACK,
                            "Mat ket noi SSE - da chuyen sang polling /admin/cluster");
                }
            } catch (Exception e) {
                if (!running.get()) break;
                startPolling();
                listener.onModeChanged(ConnectionMode.POLLING_FALLBACK,
                        "Loi SSE (" + e.getMessage() + ") - fallback polling");
                listener.onError("SSE ngat ket noi: " + e.getMessage());
            }

            if (!sleepQuietly(backoffMs)) break;
            backoffMs = Math.min(backoffMs * 2, config.getSseReconnectMaxMs());
        }
    }

    private boolean connectAndReadStream() throws IOException, InterruptedException {
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(config.getServerUrl() + "/admin/events"))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("X-Api-Key", config.getApiKey())
                .header("X-Client-ID", config.getClientId())
                .header("X-Correlation-ID", CorrelationIdGenerator.nextId())
                .GET();

        String lastId = lastEventIdRef.get();
        if (lastId != null && !lastId.isBlank()) {
            reqBuilder.header("Last-Event-ID", lastId);
        }

        HttpResponse<InputStream> response = httpClient.send(
                reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());

        int status = response.statusCode();
        if (status != 200) {
            try (InputStream errIn = response.body()) {
                String body = new String(errIn.readNBytes(65536), StandardCharsets.UTF_8);
                listener.onError(formatHttpError(status, body));
            }
            return status == 401 || status == 403;
        }

        String contentType = response.headers().firstValue("Content-Type").orElse("");
        if (!contentType.toLowerCase().contains("text/event-stream")) {
            try (InputStream ignored = response.body()) {
                listener.onError("SSE Content-Type khong dung: " + contentType);
            }
            return false;
        }

        lastActivityMs.set(System.currentTimeMillis());
        stopPolling();
        listener.onModeChanged(ConnectionMode.SSE_LIVE, "Dang nhan luong SSE truc tiep");

        try (InputStream stream = response.body();
             BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            activeStreamRef.set(stream);
            String eventName = null;
            String eventId = null;
            StringBuilder dataBuf = new StringBuilder();

            String line;
            while (running.get() && (line = reader.readLine()) != null) {
                lastActivityMs.set(System.currentTimeMillis());
                if (line.isEmpty()) {
                    if (dataBuf.length() > 0) {
                        dispatchEvent(eventName != null ? eventName : "message", eventId, dataBuf.toString());
                        dataBuf.setLength(0);
                    }
                    eventName = null;
                    eventId = null;
                } else if (line.startsWith(":")) {
                    listener.onHeartbeat();
                } else if (line.startsWith("event:")) {
                    eventName = stripFieldValue(line, 6);
                } else if (line.startsWith("id:")) {
                    eventId = stripFieldValue(line, 3);
                    if (!eventId.isEmpty()) {
                        lastEventIdRef.set(eventId);
                    }
                } else if (line.startsWith("data:")) {
                    if (dataBuf.length() > 0) dataBuf.append('\n');
                    dataBuf.append(stripFieldValue(line, 5));
                }
            }
        } finally {
            activeStreamRef.set(null);
        }
        return false;
    }

    private void dispatchEvent(String eventName, String eventId, String dataJson) {
        listener.onSseEvent(eventName, eventId, dataJson);
        if ("snapshot".equals(eventName)) {
            try {
                ClusterSnapshotDTO snap = GSON.fromJson(dataJson, ClusterSnapshotDTO.class);
                if (snap != null) {
                    listener.onSnapshot(snap, false);
                }
            } catch (Exception e) {
                listener.onError("Khong parse duoc snapshot SSE: " + e.getMessage());
            }
        }
    }

    private void checkIdle() {
        if (!running.get()) return;
        InputStream current = activeStreamRef.get();
        if (current != null && System.currentTimeMillis() - lastActivityMs.get() > config.getSseIdleTimeoutMs()) {
            listener.onError("Qua han cho heartbeat SSE (" + config.getSseIdleTimeoutMs() + "ms), dang mo lai...");
            closeActiveStream();
        }
    }

    private synchronized void startPolling() {
        if (!running.get() || scheduler == null || scheduler.isShutdown()) return;
        if (pollFuture != null && !pollFuture.isCancelled()) return;
        pollFuture = scheduler.scheduleAtFixedRate(
                this::pollClusterOnce, 0, config.getSsePollIntervalMs(), TimeUnit.MILLISECONDS);
    }

    private synchronized void stopPolling() {
        if (pollFuture != null) {
            pollFuture.cancel(false);
            pollFuture = null;
        }
    }

    private void pollClusterOnce() {
        if (!running.get()) return;
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(config.getServerUrl() + "/admin/cluster"))
                    .timeout(Duration.ofMillis(config.getTimeoutMs()))
                    .header("Accept", "application/json")
                    .header("X-Api-Key", config.getApiKey())
                    .header("X-Client-ID", config.getClientId())
                    .header("X-Correlation-ID", CorrelationIdGenerator.nextId())
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() == 200) {
                ClusterSnapshotDTO snap = GSON.fromJson(resp.body(), ClusterSnapshotDTO.class);
                if (snap != null) {
                    listener.onSnapshot(snap, true);
                }
            } else {
                listener.onError("Polling " + formatHttpError(resp.statusCode(), resp.body()));
            }
        } catch (Exception e) {
            listener.onError("Loi polling /admin/cluster: " + e.getMessage());
        }
    }

    private void closeActiveStream() {
        InputStream stream = activeStreamRef.getAndSet(null);
        if (stream != null) {
            try { stream.close(); } catch (IOException ignored) {}
        }
    }

    private static String stripFieldValue(String line, int prefixLen) {
        String v = line.substring(prefixLen);
        return v.startsWith(" ") ? v.substring(1) : v;
    }

    private static String formatHttpError(int status, String body) {
        try {
            ApiErrorDTO err = GSON.fromJson(body, ApiErrorDTO.class);
            if (err != null && err.getErrorCode() != null) {
                return "HTTP " + status + " (" + err.getErrorCode() + "): " + err.getMessage();
            }
        } catch (Exception ignored) {
        }
        return "HTTP " + status;
    }

    private boolean sleepQuietly(int ms) {
        try {
            Thread.sleep(ms);
            return running.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public synchronized void close() {
        running.set(false);
        stopPolling();
        if (watchdogFuture != null) {
            watchdogFuture.cancel(true);
            watchdogFuture = null;
        }
        closeActiveStream();
        if (sseExecutor != null) sseExecutor.shutdownNow();
        if (scheduler != null) scheduler.shutdownNow();
        listener.onModeChanged(ConnectionMode.STOPPED, "Da dung ket noi");
    }
}