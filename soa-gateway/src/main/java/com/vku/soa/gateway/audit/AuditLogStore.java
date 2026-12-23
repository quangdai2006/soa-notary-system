package com.vku.soa.gateway.audit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vku.soa.contract.dto.AuditEventDTO;
import com.vku.soa.contract.dto.AuditTrailResponseDTO;
import com.vku.soa.contract.dto.ClientRole;
import com.vku.soa.contract.dto.SagaTraceDTO;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

public class AuditLogStore {
    private static final int MAX_MEMORY_EVENTS = 500;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final Path logPath;
    private final Path sagaTraceLogPath;
    private final Object fileLock = new Object();
    private final Object traceFileLock = new Object();
    private final ConcurrentLinkedDeque<AuditEventDTO> recentEvents = new ConcurrentLinkedDeque<>();
    private final Map<String, SagaTraceDTO> sagaTraces = new ConcurrentHashMap<>();

    public AuditLogStore(Path logPath) {
        this(logPath, logPath.resolveSibling("saga-traces.jsonl"));
    }

    public AuditLogStore(Path logPath, Path sagaTraceLogPath) {
        this.logPath = logPath;
        this.sagaTraceLogPath = sagaTraceLogPath;
        ensureParent(logPath);
        ensureParent(sagaTraceLogPath);
    }

    private void ensureParent(Path p) {
        if (p == null) return;
        try {
            Path parent = p.getParent();
            if (parent != null) Files.createDirectories(parent);
        } catch (IOException ignored) {
        }
    }

    public AuditEventDTO record(String correlationId, String clientId, ClientRole role,
                                String method, String path, int httpStatus,
                                String action, String detail) {
        AuditEventDTO evt = new AuditEventDTO(
                Instant.now().toString(),
                correlationId,
                clientId == null ? "anonymous" : clientId,
                role,
                method,
                path,
                httpStatus,
                action,
                detail
        );
        recentEvents.addFirst(evt);
        while (recentEvents.size() > MAX_MEMORY_EVENTS) {
            recentEvents.removeLast();
        }
        String line = GSON.toJson(evt);
        synchronized (fileLock) {
            try (BufferedWriter w = Files.newBufferedWriter(
                    logPath, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                w.write(line);
                w.newLine();
            } catch (IOException e) {
                System.err.println("[WARN] Khong the ghi audit.jsonl: " + e.getMessage());
            }
        }
        return evt;
    }

    public void putSagaTrace(SagaTraceDTO trace) {
        if (trace == null || trace.getCorrelationId() == null) return;
        sagaTraces.put(trace.getCorrelationId(), trace);
        String line = GSON.toJson(trace);
        synchronized (traceFileLock) {
            try (BufferedWriter w = Files.newBufferedWriter(
                    sagaTraceLogPath, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                w.write(line);
                w.newLine();
            } catch (IOException e) {
                System.err.println("[WARN] Khong the ghi saga-traces.jsonl: " + e.getMessage());
            }
        }
    }

    public AuditTrailResponseDTO findByCorrelationId(String correlationId) {
        List<AuditEventDTO> found = new ArrayList<>();
        if (Files.exists(logPath)) {
            synchronized (fileLock) {
                try (BufferedReader r = Files.newBufferedReader(logPath, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (!line.contains(correlationId)) continue;
                        AuditEventDTO evt = GSON.fromJson(line, AuditEventDTO.class);
                        if (evt != null && correlationId.equals(evt.getCorrelationId())) {
                            found.add(evt);
                        }
                    }
                } catch (IOException ignored) {
                }
            }
        }
        if (found.isEmpty()) {
            for (AuditEventDTO evt : recentEvents) {
                if (correlationId.equals(evt.getCorrelationId())) {
                    found.add(evt);
                }
            }
            Collections.reverse(found);
        }

        SagaTraceDTO trace = findSagaTrace(correlationId);
        if (found.isEmpty() && trace == null) {
            return null;
        }
        return new AuditTrailResponseDTO(correlationId, found, trace);
    }

    private SagaTraceDTO findSagaTrace(String correlationId) {
        SagaTraceDTO mem = sagaTraces.get(correlationId);
        if (mem != null) return mem;
        if (!Files.exists(sagaTraceLogPath)) return null;
        SagaTraceDTO found = null;
        synchronized (traceFileLock) {
            try (BufferedReader r = Files.newBufferedReader(sagaTraceLogPath, StandardCharsets.UTF_8)) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.contains(correlationId)) continue;
                    SagaTraceDTO t = GSON.fromJson(line, SagaTraceDTO.class);
                    if (t != null && correlationId.equals(t.getCorrelationId())) {
                        found = t;
                    }
                }
            } catch (IOException ignored) {
            }
        }
        if (found != null) {
            sagaTraces.put(correlationId, found);
        }
        return found;
    }
}