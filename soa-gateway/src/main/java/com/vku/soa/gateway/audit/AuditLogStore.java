package com.vku.soa.gateway.audit;

import com.google.gson.Gson;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

public class AuditLogStore {
    private static final int MAX_MEMORY_EVENTS = 500;
    private static final Gson GSON = new Gson();

    private final Path logPath;
    private final Object fileLock = new Object();
    private final ConcurrentLinkedDeque<AuditEventDTO> recentEvents = new ConcurrentLinkedDeque<>();
    private final Map<String, SagaTraceDTO> sagaTraces = new ConcurrentHashMap<>();

    public AuditLogStore(Path logPath) {
        this.logPath = logPath;
        try {
            Path parent = logPath.getParent();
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
        if (trace != null && trace.getCorrelationId() != null) {
            sagaTraces.put(trace.getCorrelationId(), trace);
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
        }
        SagaTraceDTO trace = sagaTraces.get(correlationId);
        if (found.isEmpty() && trace == null) {
            return null;
        }
        return new AuditTrailResponseDTO(correlationId, found, trace);
    }
}
