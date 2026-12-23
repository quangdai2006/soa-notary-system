package com.vku.soa.gateway;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.vku.soa.contract.dto.ApiErrorDTO;
import com.vku.soa.contract.dto.AuditEventDTO;
import com.vku.soa.contract.dto.AuditTrailResponseDTO;
import com.vku.soa.contract.dto.BatchVerifyRequestDTO;
import com.vku.soa.contract.dto.BatchVerifyResponseDTO;
import com.vku.soa.contract.dto.CertificateStatus;
import com.vku.soa.contract.dto.ChaosToggleRequestDTO;
import com.vku.soa.contract.dto.ClientRole;
import com.vku.soa.contract.dto.ClusterSnapshotDTO;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotarizeResponseDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.RevokeCertificateRequestDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.StorageFileMetaDTO;
import com.vku.soa.contract.dto.VerifyResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.contract.rmi.StorageRemote;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.gateway.audit.AuditBusinessFormatter;
import com.vku.soa.gateway.audit.AuditLogStore;
import com.vku.soa.gateway.config.GatewayConfig;
import com.vku.soa.gateway.metrics.GatewayMetrics;
import com.vku.soa.gateway.notify.LanMulticastNotifier;
import com.vku.soa.gateway.rmi.TopologyManager;
import com.vku.soa.gateway.saga.NotarySagaOrchestrator;
import com.vku.soa.gateway.sse.SseBroadcaster;
import com.vku.soa.gateway.share.ShareTokenStore;
import io.javalin.Javalin;
import io.javalin.config.SizeUnit;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public class GatewayApplication {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().setPrettyPrinting().create();
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");
    private static final Pattern SAFE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private record StreamedFile(Path tempPath, long sizeBytes, String sha256Hex) {}

    public static void main(String[] args) {
        try {
            String brokerHost = args.length >= 1 ? args[0] : "172.30.192.1";
            int brokerPort = args.length >= 2 ? Integer.parseInt(args[1]) : 1099;
            String gatewayHost = args.length >= 3 ? args[2] : "172.30.192.1";
            int httpPort = args.length >= 4 ? Integer.parseInt(args[3]) : 8080;
            String gatewayId = "gateway-win-1";

            System.setProperty("java.rmi.server.hostname", gatewayHost);

            GatewayConfig cfg = new GatewayConfig();
            Files.createDirectories(cfg.getTempDir());

            Registry registry = LocateRegistry.getRegistry(brokerHost, brokerPort);
            ServiceBrokerRemote broker = (ServiceBrokerRemote) registry.lookup("ServiceBroker");

            GatewayMetrics metrics = new GatewayMetrics();
            AuditLogStore auditStore = new AuditLogStore(cfg.getAuditLogPath(), cfg.getSagaTraceLogPath());
            SseBroadcaster sse = new SseBroadcaster();
            TopologyManager topology = new TopologyManager(gatewayId, broker, evt -> sse.broadcast("topology", evt));
            NotarySagaOrchestrator orchestrator = new NotarySagaOrchestrator(broker, metrics, auditStore);

            Javalin app = Javalin.create(config -> {
                config.http.maxRequestSize = 55L * 1024 * 1024;
                config.jetty.multipartConfig.maxFileSize(52, SizeUnit.MB);
                config.jetty.multipartConfig.maxTotalRequestSize(55, SizeUnit.MB);
                config.jetty.multipartConfig.maxInMemoryFileSize(1, SizeUnit.MB);
                config.jetty.multipartConfig.cacheDirectory(cfg.getTempDir().toString());
            });

            // Exception mapping for Jetty / multipart size violations -> 413
            app.exception(IllegalStateException.class, (e, ctx) -> {
                String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
                if (msg.contains("size") || msg.contains("limit") || msg.contains("exceed") || msg.contains("large")) {
                    metrics.recordPayload413();
                    writeError(ctx, 413, "PAYLOAD_TOO_LARGE",
                            "Tep tai len vuot qua gioi han " + cfg.getMaxFileBytes() + " bytes");
                } else {
                    writeError(ctx, 500, "INTERNAL_ERROR", e.getMessage());
                }
            });

            app.exception(Exception.class, (e, ctx) -> {
                String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
                if (msg.contains("maxrequestsize") || msg.contains("exceeds maximum") || msg.contains("payload too large")) {
                    metrics.recordPayload413();
                    writeError(ctx, 413, "PAYLOAD_TOO_LARGE",
                            "Tep tai len vuot qua gioi han " + cfg.getMaxFileBytes() + " bytes");
                } else {
                    writeError(ctx, 500, "INTERNAL_ERROR", e.getMessage());
                }
            });

            // Global correlation & version headers
            app.before(ctx -> {
                String cid = ctx.header("X-Correlation-ID");
                if (cid == null || cid.isBlank()) {
                    cid = "CID-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
                }
                ctx.attribute("correlationId", cid);
                ctx.header("X-Correlation-ID", cid);
                ctx.header("X-Server-API-Version", GatewayConfig.SERVER_API_VERSION);
            });

            // --- Public routes ---
            app.get("/api/v2/health", ctx -> {
                GatewayConfig.ApiClient client = cfg.authenticate(ctx.header("X-Api-Key"));
                Map<String, Object> health = new LinkedHashMap<>();
                health.put("status", "UP");
                health.put("apiVersion", GatewayConfig.SERVER_API_VERSION);
                health.put("timestampIso", Instant.now().toString());
                if (client != null && client.role() == ClientRole.ADMIN) {
                    health.put("gatewayId", gatewayId);
                    health.put("broker", brokerHost + ":" + brokerPort);
                    health.put("registeredNodesCount", topology.getNodesSnapshot().size());
                    health.put("crlVersion", orchestrator.getCrlVersionSafe());
                }
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(health));
            });

            app.get("/api/v2/crypto/public-key", ctx -> {
                ctx.contentType("application/json; charset=utf-8")
                        .result(GSON.toJson(orchestrator.getPublicKeyInfo()));
            });

            // --- CRL Snapshot (all authenticated roles, ETag / 304) ---
            app.get("/api/v2/revocations/snapshot", ctx -> {
                if (requireRole(ctx, cfg, metrics, auditStore, sse, EnumSet.allOf(ClientRole.class)) == null) return;
                SignedCrlSnapshotDTO snap = orchestrator.getCrlSnapshotCached();
                String etag = "\"crl-v" + snap.getVersion() + "\"";
                ctx.header("ETag", etag);
                ctx.header("X-CRL-Version", String.valueOf(snap.getVersion()));
                String inm = ctx.header("If-None-Match");
                if (inm != null && (inm.trim().equals(etag) || inm.trim().equals("*"))) {
                    ctx.status(304);
                    return;
                }
                ctx.contentType("application/json; charset=utf-8")
                        .result(GSON.toJson(snap));
            });

            // --- Requester: Nộp hồ sơ & Cấp chứng thực (streaming multipart 50 MiB) ---
            app.post("/api/v2/documents/notarize", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.REQUESTER));
                if (client == null) return;
                String cid = ctx.attribute("correlationId");

                String ct = ctx.contentType() == null ? "" : ctx.contentType();
                if (!ct.toLowerCase(Locale.ROOT).contains("multipart/form-data")) {
                    writeError(ctx, 400, "UNSUPPORTED_CONTENT_TYPE", "Yeu cau multipart/form-data");
                    return;
                }

                String author = ctx.formParam("author");
                if (author == null || author.isBlank()) {
                    author = client.clientId();
                } else {
                    author = author.trim();
                }
                if (author.contains("|") || author.length() > 120) {
                    writeError(ctx, 400, "INVALID_AUTHOR", "Truong author khong chua '|' va toi da 120 ky tu");
                    return;
                }

                UploadedFile uploaded = ctx.uploadedFile("file");
                if (uploaded == null) {
                    writeError(ctx, 400, "MISSING_FILE", "Thieu truong tep 'file'");
                    return;
                }

                StreamedFile streamed = null;
                try {
                    streamed = streamToTempAndHash(uploaded.content(), cfg.getTempDir(), cfg.getMaxFileBytes());
                    if (streamed.sizeBytes() == 0) {
                        writeError(ctx, 400, "EMPTY_FILE", "Tep tai len rong");
                        return;
                    }

                    NotarySagaOrchestrator.SagaExecutionResponse resp = orchestrator.executeNotarizeSagaStream(
                            cid, ctx.path(), uploaded.filename(), author, client.clientId(),
                            streamed.tempPath(), streamed.sizeBytes(), streamed.sha256Hex()
                    );
                    AuditEventDTO evt = auditStore.record(cid, client.clientId(), client.role(),
                            ctx.method().name(), ctx.path(), resp.httpStatus, resp.outcome, resp.detail);
                    sse.broadcast("audit", evt);
                    sse.broadcast("metrics", metrics.snapshot());

                    Object responseBody = (resp.httpStatus == 201 && resp.body instanceof NotarizeResponseDTO nr)
                            ? buildCleanNotarizeResponse(nr, orchestrator.getSignerKeyIdSafe())
                            : resp.body;

                    ctx.status(resp.httpStatus)
                            .contentType("application/json; charset=utf-8")
                            .result(GSON.toJson(responseBody));
                } catch (SagaStepException sseEx) {
                    if (sseEx.getHttpStatusHint() == 413) {
                        metrics.recordPayload413();
                    }
                    writeError(ctx, sseEx.getHttpStatusHint(), sseEx.getErrorCode(), sseEx.getMessage());
                } finally {
                    if (streamed != null) {
                        try { Files.deleteIfExists(streamed.tempPath()); } catch (IOException ignored) {}
                    }
                }
            });

            // --- Requester: list own documents ---
            app.get("/api/v2/documents", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.REQUESTER));
                if (client == null) return;
                String status = ctx.queryParam("status");
                int page = parseIntParam(ctx.queryParam("page"), 0);
                int size = parseIntParam(ctx.queryParam("size"), 20);
                PageResponse<LedgerEntryDTO> result =
                        orchestrator.queryLedger(status, client.clientId(), null, null, null, page, size);
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(toCleanLedgerPage(result)));
            });

            // --- Document detail (no ADMIN access to confidential records) ---
            app.get("/api/v2/documents/{docId}", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.REQUESTER, ClientRole.NOTARY_OFFICER, ClientRole.AUDITOR));
                if (client == null) return;
                String docId = ctx.pathParam("docId");
                if (!SAFE_ID_PATTERN.matcher(docId).matches()) {
                    writeError(ctx, 400, "INVALID_DOC_ID", "docId khong hop le");
                    return;
                }
                LedgerEntryDTO entry = orchestrator.findByDocId(docId);
                if (entry == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay tai lieu: " + docId);
                    return;
                }
                if (client.role() == ClientRole.REQUESTER && !client.clientId().equals(entry.getOwnerClientId())) {
                    metrics.recordAuth403();
                    AuditEventDTO denied = auditStore.record(
                            ctx.attribute("correlationId"), client.clientId(), client.role(),
                            ctx.method().name(), ctx.path(), 403,
                            "AUTH_DENIED_403", "errorCode=FORBIDDEN_OWNER docId=" + docId);
                    sse.broadcast("audit", denied);
                    writeError(ctx, 403, "FORBIDDEN_OWNER", "Ban khong co quyen truy cap tai lieu nay");
                    return;
                }
                boolean includeTracking = client.role() == ClientRole.NOTARY_OFFICER
                        || client.role() == ClientRole.AUDITOR;
                ctx.contentType("application/json; charset=utf-8")
                        .result(GSON.toJson(buildBusinessDocumentView(entry, orchestrator.getSignerKeyIdSafe(), includeTracking)));
            });

            // --- HEAD / GET download (ADMIN excluded) ---
            app.head("/api/v2/documents/{docId}/download", ctx ->
                    handleDownload(ctx, cfg, metrics, auditStore, sse, orchestrator, true));
            app.get("/api/v2/documents/{docId}/download", ctx ->
                    handleDownload(ctx, cfg, metrics, auditStore, sse, orchestrator, false));

            // --- Receipt detail (no ADMIN access) ---
            app.get("/api/v2/receipts/{certificateId}", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.REQUESTER, ClientRole.NOTARY_OFFICER, ClientRole.AUDITOR));
                if (client == null) return;
                String certId = ctx.pathParam("certificateId");
                if (!SAFE_ID_PATTERN.matcher(certId).matches()) {
                    writeError(ctx, 400, "INVALID_CERT_ID", "certificateId khong hop le");
                    return;
                }
                LedgerEntryDTO entry = orchestrator.findByCertificateId(certId);
                if (entry == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay chung thuc: " + certId);
                    return;
                }
                if (client.role() == ClientRole.REQUESTER && !client.clientId().equals(entry.getOwnerClientId())) {
                    metrics.recordAuth403();
                    AuditEventDTO denied = auditStore.record(
                            ctx.attribute("correlationId"), client.clientId(), client.role(),
                            ctx.method().name(), ctx.path(), 403,
                            "AUTH_DENIED_403", "errorCode=FORBIDDEN_OWNER certId=" + certId);
                    sse.broadcast("audit", denied);
                    writeError(ctx, 403, "FORBIDDEN_OWNER", "Ban khong co quyen truy cap bien lai nay");
                    return;
                }
                boolean includeTracking = client.role() == ClientRole.NOTARY_OFFICER
                        || client.role() == ClientRole.AUDITOR;
                ctx.contentType("application/json; charset=utf-8")
                        .result(GSON.toJson(buildBusinessDocumentView(entry, orchestrator.getSignerKeyIdSafe(), includeTracking)));
            });

            // --- Verifier: single & batch ---
            app.post("/api/v2/verify", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.VERIFIER));
                if (client == null) return;
                String cid = ctx.attribute("correlationId");
                String sha256Hex;

                String ct = ctx.contentType() == null ? "" : ctx.contentType().toLowerCase(Locale.ROOT);
                if (ct.contains("multipart/form-data")) {
                    UploadedFile uploaded = ctx.uploadedFile("file");
                    if (uploaded == null) {
                        writeError(ctx, 400, "MISSING_FILE", "Thieu truong tep 'file'");
                        return;
                    }
                    try {
                        sha256Hex = hashStreamOnly(uploaded.content(), cfg.getMaxFileBytes());
                    } catch (SagaStepException sseEx) {
                        if (sseEx.getHttpStatusHint() == 413) metrics.recordPayload413();
                        writeError(ctx, sseEx.getHttpStatusHint(), sseEx.getErrorCode(), sseEx.getMessage());
                        return;
                    }
                } else {
                    try {
                        Map<?, ?> body = GSON.fromJson(ctx.body(), Map.class);
                        Object raw = body == null ? null : body.get("sha256Hex");
                        if (raw == null || !SHA256_PATTERN.matcher(raw.toString().trim()).matches()) {
                            writeError(ctx, 400, "INVALID_HASH", "sha256Hex phai gom dung 64 ky tu hex");
                            return;
                        }
                        sha256Hex = raw.toString().trim().toLowerCase(Locale.ROOT);
                    } catch (JsonSyntaxException e) {
                        writeError(ctx, 400, "INVALID_JSON", "JSON khong hop le");
                        return;
                    }
                }

                VerifyResultDTO vr = orchestrator.verifyByHash(cid, sha256Hex);
                AuditEventDTO evt = auditStore.record(cid, client.clientId(), client.role(), ctx.method().name(), ctx.path(),
                        200, "VERIFY_" + vr.getVerificationStatus(), "sha256=" + sha256Hex.substring(0, 12));
                sse.broadcast("audit", evt);
                sse.broadcast("metrics", metrics.snapshot());
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(vr));
            });

            app.post("/api/v2/verify/batch", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.VERIFIER));
                if (client == null) return;
                String cid = ctx.attribute("correlationId");
                BatchVerifyRequestDTO req;
                try {
                    req = GSON.fromJson(ctx.body(), BatchVerifyRequestDTO.class);
                } catch (JsonSyntaxException e) {
                    writeError(ctx, 400, "INVALID_JSON", "JSON khong hop le");
                    return;
                }
                if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
                    writeError(ctx, 400, "EMPTY_BATCH", "Danh sach items khong duoc rong");
                    return;
                }
                if (req.getItems().size() > 100) {
                    writeError(ctx, 400, "BATCH_LIMIT_EXCEEDED", "Toi da 100 muc moi lan batch verify");
                    return;
                }
                for (BatchVerifyRequestDTO.Item item : req.getItems()) {
                    if (item.getSha256Hex() == null || !SHA256_PATTERN.matcher(item.getSha256Hex().trim()).matches()) {
                        writeError(ctx, 400, "INVALID_HASH", "Moi sha256Hex phai gom dung 64 ky tu hex");
                        return;
                    }
                }

                BatchVerifyResponseDTO resp = orchestrator.verifyBatch(cid, req.getItems());
                AuditEventDTO evt = auditStore.record(cid, client.clientId(), client.role(),
                        ctx.method().name(), ctx.path(), 200, "BATCH_VERIFY", "count=" + req.getItems().size());
                sse.broadcast("audit", evt);
                sse.broadcast("metrics", metrics.snapshot());
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(resp));
            });

            // --- Phase 2: Share Token (Requester tao ma, Verifier dung ma xem/tai) ---
            final ShareTokenStore shareTokenStore = new ShareTokenStore();

            app.post("/api/v2/documents/{docId}/share-token", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.REQUESTER));
                if (client == null) return;
                String docId = ctx.pathParam("docId");
                if (!SAFE_ID_PATTERN.matcher(docId).matches()) {
                    writeError(ctx, 400, "INVALID_DOC_ID", "docId khong hop le");
                    return;
                }
                LedgerEntryDTO entry = orchestrator.findByDocId(docId);
                if (entry == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay tai lieu: " + docId);
                    return;
                }
                if (!client.clientId().equals(entry.getOwnerClientId())) {
                    metrics.recordAuth403();
                    writeError(ctx, 403, "FORBIDDEN_OWNER", "Ban khong co quyen tao ma chia se cho tai lieu nay");
                    return;
                }
                long ttlSeconds = 900L;
                try {
                    if (ctx.body() != null && !ctx.body().isBlank()) {
                        @SuppressWarnings("unchecked")
                        java.util.Map<String, Object> body = GSON.fromJson(ctx.body(), java.util.Map.class);
                        if (body != null && body.get("ttlSeconds") instanceof Number n) {
                            ttlSeconds = n.longValue();
                        }
                    }
                } catch (Exception ignored) {}

                ShareTokenStore.IssuedShareToken issued = shareTokenStore.issue(docId, client.clientId(), ttlSeconds);
                AuditEventDTO evt = auditStore.record(
                        ctx.attribute("correlationId"), client.clientId(), client.role(),
                        ctx.method().name(), ctx.path(), 200,
                        "SHARE_TOKEN_ISSUED", "docId=" + docId + " ttlSeconds=" + issued.ttlSeconds());
                sse.broadcast("audit", evt);
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(issued));
            });

            app.get("/api/v2/verify/shared/{shareCode}", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.VERIFIER));
                if (client == null) return;
                String shareCode = ctx.pathParam("shareCode");
                ShareTokenStore.ShareTokenEntry token = shareTokenStore.resolveValid(shareCode);
                if (token == null) {
                    writeError(ctx, 404, "SHARE_TOKEN_INVALID", "Ma chia se khong hop le hoac da het han");
                    return;
                }
                LedgerEntryDTO entry = orchestrator.findByDocId(token.docId());
                if (entry == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay tai lieu lien ket voi ma chia se");
                    return;
                }
                java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
                out.put("docId", entry.getDocId());
                out.put("certificateId", entry.getCertificateId());
                out.put("fileName", entry.getFileName());
                out.put("fileSizeBytes", entry.getFileSizeBytes());
                out.put("sha256Hex", entry.getSha256Hex());
                out.put("status", entry.getStatus());
                out.put("timestampIso", entry.getTimestampIso());
                out.put("expiresAtIso", token.expiresAt().toString());
                out.put("downloadPath", "/api/v2/verify/shared/" + shareCode.trim().toUpperCase(Locale.ROOT) + "/download");
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(out));
            });

            app.get("/api/v2/verify/shared/{shareCode}/download", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.VERIFIER));
                if (client == null) return;
                String shareCode = ctx.pathParam("shareCode");
                ShareTokenStore.ShareTokenEntry token = shareTokenStore.resolveValid(shareCode);
                if (token == null) {
                    writeError(ctx, 404, "SHARE_TOKEN_INVALID", "Ma chia se khong hop le hoac da het han");
                    return;
                }
                LedgerEntryDTO entry = orchestrator.findByDocId(token.docId());
                if (entry == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay tai lieu lien ket voi ma chia se");
                    return;
                }
                AuditEventDTO evt = auditStore.record(
                        ctx.attribute("correlationId"), client.clientId(), client.role(),
                        ctx.method().name(), ctx.path(), 200,
                        "SHARED_DOCUMENT_DOWNLOAD", "docId=" + entry.getDocId() + " owner=" + token.ownerClientId());
                sse.broadcast("audit", evt);

                StorageRemote storageStub;
                try {
                    storageStub = orchestrator.resolveStorageById(entry.getStorageNodeId());
                } catch (SagaStepException sseEx) {
                    writeError(ctx, sseEx.getHttpStatusHint(), sseEx.getErrorCode(), sseEx.getMessage());
                    return;
                }
                StorageFileMetaDTO meta = orchestrator.getStorageMeta(storageStub, entry.getDocId());
                String sharedExpectedSha = entry.getSha256Hex();
                String sharedEtag = (sharedExpectedSha != null && !sharedExpectedSha.isBlank())
                        ? "\"" + sharedExpectedSha + "\""
                        : "\"doc-" + entry.getDocId() + "\"";
                ctx.header("ETag", sharedEtag);
                ctx.header("Cache-Control", "private, max-age=60, must-revalidate");
                if (sharedExpectedSha != null && !sharedExpectedSha.isBlank()) {
                    ctx.header("X-File-SHA256", sharedExpectedSha);
                }
                if (isNotModified(ctx, sharedEtag)) {
                    ctx.status(304);
                    return;
                }
                ctx.header("Content-Disposition", "attachment; filename=\"" + entry.getFileName().replace("\"", "_") + "\"");
                ctx.contentType("application/octet-stream");
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                java.security.MessageDigest shDigest = java.security.MessageDigest.getInstance("SHA-256");
                long offset = 0L;
                int chunkSize = 512 * 1024;
                while (offset < meta.getByteSize()) {
                    byte[] chunk = storageStub.readChunk(entry.getDocId(), offset, chunkSize);
                    if (chunk == null || chunk.length == 0) break;
                    shDigest.update(chunk);
                    buf.write(chunk);
                    offset += chunk.length;
                }
                String actualSha = java.util.HexFormat.of().formatHex(shDigest.digest());
                if (sharedExpectedSha != null && !sharedExpectedSha.isBlank()
                        && !sharedExpectedSha.equalsIgnoreCase(actualSha)) {
                    writeError(ctx, 502, "INTEGRITY_MISMATCH",
                            "SHA-256 khong khop khi tai file qua share code");
                    return;
                }
                java.io.OutputStream os = ctx.res().getOutputStream();
                buf.writeTo(os);
                os.flush();
            });

            // --- Notary Officer & Auditor: Ledger (read-only) ---
            app.get("/api/v2/ledger", ctx -> {
                if (requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.NOTARY_OFFICER, ClientRole.AUDITOR)) == null) return;
                String sha = ctx.queryParam("sha256");
                if (sha != null && !sha.isBlank()) {
                    if (!SHA256_PATTERN.matcher(sha.trim()).matches()) {
                        writeError(ctx, 400, "INVALID_HASH", "sha256 phai gom dung 64 ky tu hex");
                        return;
                    }
                    sha = sha.trim().toLowerCase(Locale.ROOT);
                }
                PageResponse<LedgerEntryDTO> page = orchestrator.queryLedger(
                        ctx.queryParam("status"),
                        ctx.queryParam("ownerClientId"),
                        sha,
                        ctx.queryParam("from"),
                        ctx.queryParam("to"),
                        parseIntParam(ctx.queryParam("page"), 0),
                        parseIntParam(ctx.queryParam("size"), 20)
                );
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(toCleanLedgerPage(page)));
            });

            // --- Auditor only: Business-readable Audit Trail in Vietnamese ---
            app.get("/api/v2/audit/{correlationId}", ctx -> {
                if (requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.AUDITOR)) == null) return;
                String targetCid = ctx.pathParam("correlationId");
                if (!SAFE_ID_PATTERN.matcher(targetCid).matches()) {
                    writeError(ctx, 400, "INVALID_CORRELATION_ID", "Ma tra cuu khong hop le");
                    return;
                }
                AuditTrailResponseDTO trail = auditStore.findByCorrelationId(targetCid);
                if (trail == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay nhat ky nghiep vu cho ma: " + targetCid);
                    return;
                }
                Map<String, Object> businessView = AuditBusinessFormatter.toBusinessView(trail, cfg);
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(businessView));
            });

            // --- Notary Officer only: Revoke Certificate (SoD separates from Auditor) ---
            app.post("/api/v2/certificates/{certificateId}/approve", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.NOTARY_OFFICER));
                if (client == null) return;
                String certId = ctx.pathParam("certificateId");
                String decisionRefNo = "DEC-" + java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
                try {
                    if (ctx.body() != null && !ctx.body().isBlank()) {
                        @SuppressWarnings("unchecked")
                        java.util.Map<String, Object> body = GSON.fromJson(ctx.body(), java.util.Map.class);
                        if (body != null && body.get("decisionRefNo") != null && !body.get("decisionRefNo").toString().isBlank()) {
                            decisionRefNo = body.get("decisionRefNo").toString().trim();
                        }
                    }
                } catch (Exception ignored) {}
                boolean updated = orchestrator.approveCertificate(certId, client.clientId(), decisionRefNo);
                if (!updated) {
                    writeError(ctx, 409, "INVALID_WORKFLOW_STATE", "Ho so khong ton tai hoac khong o trang thai PENDING_REVIEW");
                    return;
                }
                AuditEventDTO evt = auditStore.record(
                        ctx.attribute("correlationId"), client.clientId(), client.role(),
                        ctx.method().name(), ctx.path(), 200,
                        "CERTIFICATE_APPROVED", "certId=" + certId + " decisionRefNo=" + decisionRefNo);
                sse.broadcast("audit", evt);
                java.util.Map<String, Object> res = new java.util.LinkedHashMap<>();
                res.put("certificateId", certId);
                res.put("workflowStatus", "ISSUED");
                res.put("status", "ACTIVE");
                res.put("reviewedBy", client.clientId());
                res.put("decisionRefNo", decisionRefNo);
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(res));
            });

            app.post("/api/v2/certificates/{certificateId}/reject", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.NOTARY_OFFICER));
                if (client == null) return;
                String certId = ctx.pathParam("certificateId");
                String reason = "Khong dat yeu cau ho so";
                String decisionRefNo = "REJ-" + java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
                try {
                    if (ctx.body() != null && !ctx.body().isBlank()) {
                        @SuppressWarnings("unchecked")
                        java.util.Map<String, Object> body = GSON.fromJson(ctx.body(), java.util.Map.class);
                        if (body != null && body.get("reason") != null && !body.get("reason").toString().isBlank()) {
                            reason = body.get("reason").toString().trim();
                        }
                        if (body != null && body.get("decisionRefNo") != null && !body.get("decisionRefNo").toString().isBlank()) {
                            decisionRefNo = body.get("decisionRefNo").toString().trim();
                        }
                    }
                } catch (Exception ignored) {}
                boolean updated = orchestrator.rejectCertificate(certId, client.clientId(), reason, decisionRefNo);
                if (!updated) {
                    writeError(ctx, 409, "INVALID_WORKFLOW_STATE", "Ho so khong ton tai hoac khong o trang thai PENDING_REVIEW");
                    return;
                }
                AuditEventDTO evt = auditStore.record(
                        ctx.attribute("correlationId"), client.clientId(), client.role(),
                        ctx.method().name(), ctx.path(), 200,
                        "CERTIFICATE_REJECTED", "certId=" + certId + " reason=" + reason);
                sse.broadcast("audit", evt);
                java.util.Map<String, Object> res = new java.util.LinkedHashMap<>();
                res.put("certificateId", certId);
                res.put("workflowStatus", "REJECTED");
                res.put("status", "REJECTED");
                res.put("reviewedBy", client.clientId());
                res.put("rejectionReason", reason);
                res.put("decisionRefNo", decisionRefNo);
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(res));
            });

            app.post("/api/v2/certificates/{certificateId}/revoke", ctx -> {
                GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                        EnumSet.of(ClientRole.NOTARY_OFFICER));
                if (client == null) return;
                String cid = ctx.attribute("correlationId");
                String certId = ctx.pathParam("certificateId");

                RevokeCertificateRequestDTO req;
                try {
                    req = GSON.fromJson(ctx.body(), RevokeCertificateRequestDTO.class);
                } catch (JsonSyntaxException e) {
                    writeError(ctx, 400, "INVALID_JSON", "JSON khong hop le");
                    return;
                }
                String reason = req == null || req.getReason() == null ? "" : req.getReason().trim();
                if (reason.length() < 5 || reason.length() > 500) {
                    writeError(ctx, 400, "INVALID_REASON", "reason bat buoc dai tu 5 den 500 ky tu");
                    return;
                }

                RevokeCertificateResponseDTO resp =
                        orchestrator.revokeCertificate(certId, client.clientId(), reason, cid);
                if (resp == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay chung thuc: " + certId);
                    return;
                }

                AuditEventDTO evt = auditStore.record(cid, client.clientId(), client.role(),
                        ctx.method().name(), ctx.path(), 200,
                        resp.isAlreadyRevoked() ? "REVOKE_IDEMPOTENT" : "CERT_REVOKED",
                        "docId=" + resp.getDocId() + " certId=" + certId
                                + " crlV=" + resp.getCrlVersion() + " reason=" + reason);
                sse.broadcast("audit", evt);
                if (!resp.isAlreadyRevoked()) {
                    sse.broadcast("revocation", resp);
                    sse.broadcast("metrics", metrics.snapshot());
                    LanMulticastNotifier.broadcast("revocation", resp.getDocId(), resp.getCrlVersion());
                }
                ctx.contentType("application/json; charset=utf-8")
                        .result(GSON.toJson(buildCleanRevokeResponse(resp, orchestrator.getSignerKeyIdSafe())));
            });

            // --- Admin: Cluster snapshot, SSE events, raw technical trace ---
            app.get("/api/v2/admin/cluster", ctx -> {
                if (requireRole(ctx, cfg, metrics, auditStore, sse, EnumSet.of(ClientRole.ADMIN)) == null) return;
                ClusterSnapshotDTO snapshot = new ClusterSnapshotDTO(
                        gatewayId,
                        topology.getNodesSnapshot(),
                        topology.getRecentEvents(),
                        metrics.snapshot(),
                        orchestrator.getCrlVersionSafe(),
                        cfg.isChaosEnabled(),
                        orchestrator.isChaosSagaFailArmed()
                );
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(snapshot));
            });

            app.get("/api/v2/admin/traces/{cid}", ctx -> {
                if (requireRole(ctx, cfg, metrics, auditStore, sse, EnumSet.of(ClientRole.ADMIN)) == null) return;
                String targetCid = ctx.pathParam("cid");
                if (!SAFE_ID_PATTERN.matcher(targetCid).matches()) {
                    writeError(ctx, 400, "INVALID_CORRELATION_ID", "Ma truy vet khong hop le");
                    return;
                }
                AuditTrailResponseDTO trail = auditStore.findByCorrelationId(targetCid);
                if (trail == null) {
                    writeError(ctx, 404, "NOT_FOUND", "Khong tim thay truy vet ky thuat cho: " + targetCid);
                    return;
                }
                ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(trail));
            });

            app.before("/api/v2/admin/events", ctx -> {
                if (requireRole(ctx, cfg, metrics, auditStore, sse, EnumSet.of(ClientRole.ADMIN)) == null) {
                    ctx.skipRemainingHandlers();
                }
            });

            app.sse("/api/v2/admin/events", sseClient -> {
                ClusterSnapshotDTO snapshot = new ClusterSnapshotDTO(
                        gatewayId,
                        topology.getNodesSnapshot(),
                        topology.getRecentEvents(),
                        metrics.snapshot(),
                        orchestrator.getCrlVersionSafe(),
                        cfg.isChaosEnabled(),
                        orchestrator.isChaosSagaFailArmed()
                );
                sse.register(sseClient, snapshot);
            });

            // Dev-only fault injection route: NOT registered when soa.chaos.enabled=false (returns 404)
            if (cfg.isChaosEnabled()) {
                app.post("/api/v2/admin/chaos/saga-fail", ctx -> {
                    GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                            EnumSet.of(ClientRole.ADMIN));
                    if (client == null) return;
                    ChaosToggleRequestDTO req;
                    try {
                        req = GSON.fromJson(ctx.body(), ChaosToggleRequestDTO.class);
                    } catch (JsonSyntaxException e) {
                        writeError(ctx, 400, "INVALID_JSON", "JSON khong hop le");
                        return;
                    }
                    String mode = req == null || req.getMode() == null ? "OFF" : req.getMode().trim().toUpperCase(Locale.ROOT);
                    if (!"ONCE".equals(mode) && !"OFF".equals(mode)) {
                        writeError(ctx, 400, "INVALID_MODE", "mode chi chap nhan ONCE hoac OFF");
                        return;
                    }
                    orchestrator.setChaosSagaFailMode(mode);
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("chaosEnabled", true);
                    out.put("chaosSagaFailArmed", orchestrator.isChaosSagaFailArmed());
                    out.put("mode", mode);
                    ctx.contentType("application/json; charset=utf-8").result(GSON.toJson(out));
                });
            }

            app.start(httpPort);

            System.out.println("==========================================================");
            System.out.println("  SOA API GATEWAY v" + GatewayConfig.SERVER_API_VERSION + " ONLINE");
            System.out.println("  HTTP/1.1 : http://localhost:" + httpPort + "/api/v2");
            System.out.println("  RMI Host : " + gatewayHost + " (Callback Enabled)");
            System.out.println("  Broker   : " + brokerHost + ":" + brokerPort);
            System.out.println("  Max File : " + cfg.getMaxFileBytes() + " bytes");
            System.out.println("  DevChaos : " + (cfg.isChaosEnabled() ? "ENABLED (DEV ONLY)" : "DISABLED (route 404)"));
            System.out.println("==========================================================");

        } catch (Exception e) {
            System.err.println("[FATAL] GatewayApplication loi khoi dong: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static Map<String, Object> buildCleanNotarizeResponse(NotarizeResponseDTO raw, String signerKeyId) {
        NotaryReceiptDTO r = raw.getReceipt();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("docId", r != null ? r.getDocId() : null);
        out.put("receiptId", r != null ? r.getCertificateId() : null);
        out.put("notarialNo", r != null ? r.getCertificateId() : null);
        out.put("signerKeyId", signerKeyId);
        out.put("fileName", r != null ? r.getFileName() : null);
        out.put("author", r != null ? r.getAuthor() : null);
        out.put("ownerClientId", raw.getOwnerClientId());
        out.put("fileSizeBytes", raw.getFileSizeBytes());
        out.put("sha256", r != null ? r.getSha256Hex() : null);
        out.put("rsaSignatureBase64", r != null ? r.getRsaSignatureBase64() : null);
        out.put("summaryStatus", "ISSUED");
        out.put("statusLabel", "Đã tiếp nhận và cấp chứng thực");
        out.put("submittedAt", r != null ? r.getTimestampIso() : Instant.now().toString());
        return out;
    }

    private static Map<String, Object> buildBusinessDocumentView(LedgerEntryDTO entry,
                                                                 String signerKeyId,
                                                                 boolean includeTrackingCode) {
        CertificateStatus st = entry.getStatus() == null ? CertificateStatus.PENDING_REVIEW : entry.getStatus();
        String summaryStatus = switch (st) {
            case PENDING_REVIEW -> "PENDING_REVIEW";
            case REJECTED -> "REJECTED";
            case REVOKED -> "REVOKED";
            case ISSUED, ACTIVE -> "ISSUED";
        };
        String statusLabel = switch (st) {
            case PENDING_REVIEW -> "Chờ công chứng viên duyệt";
            case REJECTED -> "Đã bị từ chối";
            case REVOKED -> "Đã thu hồi hiệu lực";
            case ISSUED, ACTIVE -> "Đã tiếp nhận và cấp chứng thực";
        };
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("docId", entry.getDocId());
        out.put("receiptId", entry.getCertificateId());
        out.put("notarialNo", entry.getCertificateId());
        out.put("signerKeyId", signerKeyId);
        out.put("fileName", entry.getFileName());
        out.put("fileSizeBytes", entry.getFileSizeBytes());
        out.put("author", entry.getAuthor());
        out.put("ownerClientId", entry.getOwnerClientId());
        out.put("sha256", entry.getSha256Hex());
        out.put("rsaSignatureBase64", entry.getRsaSignatureBase64());
        out.put("summaryStatus", summaryStatus);
        out.put("statusLabel", statusLabel);
        out.put("submittedAt", entry.getTimestampIso());
        out.put("revokedAtIso", entry.getRevokedAtIso());
        out.put("revokedBy", entry.getRevokedBy());
        out.put("revocationReason", entry.getRevocationReason());
        if (includeTrackingCode) {
            out.put("trackingCode", entry.getCorrelationId());
        }
        return out;
    }

    private static Map<String, Object> buildCleanRevokeResponse(RevokeCertificateResponseDTO raw, String signerKeyId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("docId", raw.getDocId());
        out.put("receiptId", raw.getCertificateId());
        out.put("notarialNo", raw.getCertificateId());
        out.put("signerKeyId", signerKeyId);
        out.put("status", raw.getStatus() != null ? raw.getStatus().name() : "REVOKED");
        out.put("statusLabel", "Đã thu hồi hiệu lực");
        out.put("revokedAtIso", raw.getRevokedAtIso());
        out.put("revokedBy", raw.getRevokedBy());
        out.put("revocationReason", raw.getRevocationReason());
        out.put("crlVersion", raw.getCrlVersion());
        out.put("alreadyRevoked", raw.isAlreadyRevoked());
        return out;
    }

    private static boolean isNotModified(Context ctx, String etag) {
        String inm = ctx.header("If-None-Match");
        if (inm == null || inm.isBlank()) return false;
        String expected = normalizeEtag(etag);
        for (String part : inm.split(",")) {
            String candidate = part.trim();
            if ("*".equals(candidate) || normalizeEtag(candidate).equals(expected)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeEtag(String raw) {
        String s = raw.trim();
        if (s.startsWith("W/")) s = s.substring(2).trim();
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
            s = s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static void handleDownload(Context ctx, GatewayConfig cfg, GatewayMetrics metrics,
                                       AuditLogStore auditStore, SseBroadcaster sse,
                                       NotarySagaOrchestrator orchestrator, boolean headOnly) throws Exception {
        GatewayConfig.ApiClient client = requireRole(ctx, cfg, metrics, auditStore, sse,
                EnumSet.of(ClientRole.REQUESTER, ClientRole.NOTARY_OFFICER, ClientRole.AUDITOR));
        if (client == null) return;
        String docId = ctx.pathParam("docId");
        if (!SAFE_ID_PATTERN.matcher(docId).matches()) {
            writeError(ctx, 400, "INVALID_DOC_ID", "docId khong hop le");
            return;
        }
        LedgerEntryDTO entry = orchestrator.findByDocId(docId);
        if (entry == null) {
            writeError(ctx, 404, "NOT_FOUND", "Khong tim thay tai lieu: " + docId);
            return;
        }
        if (client.role() == ClientRole.REQUESTER && !client.clientId().equals(entry.getOwnerClientId())) {
            metrics.recordAuth403();
            AuditEventDTO denied = auditStore.record(
                    ctx.attribute("correlationId"), client.clientId(), client.role(),
                    ctx.method().name(), ctx.path(), 403,
                    "AUTH_DENIED_403", "errorCode=FORBIDDEN_OWNER docId=" + docId);
            sse.broadcast("audit", denied);
            writeError(ctx, 403, "FORBIDDEN_OWNER", "Ban khong co quyen tai tai lieu nay");
            return;
        }

        StorageRemote storageStub;
        try {
            storageStub = orchestrator.resolveStorageById(entry.getStorageNodeId());
        } catch (SagaStepException sseEx) {
            writeError(ctx, sseEx.getHttpStatusHint(), sseEx.getErrorCode(), sseEx.getMessage());
            return;
        }
        StorageFileMetaDTO meta = orchestrator.getStorageMeta(storageStub, docId);
        if (meta == null) {
            writeError(ctx, 404, "NOT_FOUND", "Tep khong ton tai tren node luu tru");
            return;
        }

        String rawName = entry.getFileName() == null ? (docId + ".bin") : entry.getFileName();
        String asciiName = rawName.replaceAll("[^a-zA-Z0-9._-]", "_");
        String encodedName = URLEncoder.encode(rawName, StandardCharsets.UTF_8).replace("+", "%20");

        String expectedSha = entry.getSha256Hex();
        String etag = (expectedSha != null && !expectedSha.isBlank())
                ? "\"" + expectedSha + "\""
                : "\"doc-" + docId + "\"";

        ctx.contentType("application/octet-stream");
        ctx.header("Content-Length", String.valueOf(meta.getByteSize()));
        ctx.header("ETag", etag);
        ctx.header("Cache-Control", "private, max-age=60, must-revalidate");
        if (expectedSha != null && !expectedSha.isBlank()) {
            ctx.header("X-File-SHA256", expectedSha);
        }
        ctx.header("X-Document-ID", entry.getDocId());
        ctx.header("X-Certificate-Status", entry.getStatus().name());
        ctx.header("Content-Disposition",
                "attachment; filename=\"" + asciiName + "\"; filename*=UTF-8''" + encodedName);

        if (isNotModified(ctx, etag)) {
            ctx.status(304);
            return;
        }

        if (headOnly) {
            ctx.status(200);
            return;
        }

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long offset = 0L;
        boolean bufferedVerify = meta.getByteSize() <= 8L * 1024 * 1024;
        java.io.ByteArrayOutputStream memBuf = bufferedVerify ? new java.io.ByteArrayOutputStream() : null;
        OutputStream out = bufferedVerify ? null : ctx.outputStream();

        if (!bufferedVerify) {
            ctx.status(200);
        }
        while (offset < meta.getByteSize()) {
            byte[] chunk = storageStub.readChunk(docId, offset, GatewayConfig.STREAM_CHUNK_BYTES);
            if (chunk == null || chunk.length == 0) break;
            digest.update(chunk);
            if (bufferedVerify) {
                memBuf.write(chunk);
            } else {
                out.write(chunk);
            }
            offset += chunk.length;
        }

        String readSha = HexFormat.of().formatHex(digest.digest());
        boolean hashOk = expectedSha == null || expectedSha.isBlank() || expectedSha.equalsIgnoreCase(readSha);
        if (!hashOk) {
            System.err.println("[WARN-ON-READ] SHA-256 mismatch docId=" + docId
                    + " expected=" + expectedSha + " actual=" + readSha);
            if (bufferedVerify) {
                writeError(ctx, 502, "INTEGRITY_MISMATCH",
                        "SHA-256 khong khop khi tai file tu storage");
                return;
            }
        }

        if (bufferedVerify) {
            ctx.status(200);
            OutputStream directOut = ctx.outputStream();
            memBuf.writeTo(directOut);
            directOut.flush();
        } else {
            out.flush();
        }

        String detail = "docId=" + entry.getDocId() + " certId=" + entry.getCertificateId()
                + " bytes=" + offset + " sha256Match=" + hashOk;

        AuditEventDTO dlEvt = auditStore.record(
                ctx.attribute("correlationId"), client.clientId(), client.role(),
                ctx.method().name(), ctx.path(), 200,
                "DOCUMENT_DOWNLOADED", detail);
        sse.broadcast("audit", dlEvt);
    }

    private static GatewayConfig.ApiClient requireRole(Context ctx, GatewayConfig cfg,
                                                       GatewayMetrics metrics, AuditLogStore auditStore,
                                                       SseBroadcaster sse, Set<ClientRole> allowed) {
        String apiKey = ctx.header("X-Api-Key");
        GatewayConfig.ApiClient client = cfg.authenticate(apiKey);
        if (client == null) {
            metrics.recordAuth401();
            writeError(ctx, 401, "UNAUTHORIZED", "Thieu hoac sai header X-Api-Key");
            return null;
        }
        String clientIdHeader = ctx.header("X-Client-ID");
        if (clientIdHeader != null && !clientIdHeader.isBlank()
                && !client.clientId().equals(clientIdHeader.trim())) {
            metrics.recordAuth403();
            AuditEventDTO denied = auditStore.record(
                    ctx.attribute("correlationId"), client.clientId(), client.role(),
                    ctx.method().name(), ctx.path(), 403,
                    "AUTH_DENIED_403", "errorCode=CLIENT_ID_MISMATCH");
            sse.broadcast("audit", denied);
            writeError(ctx, 403, "CLIENT_ID_MISMATCH",
                    "Header X-Client-ID khong khop voi X-Api-Key");
            return null;
        }
        if (!allowed.contains(client.role())) {
            metrics.recordAuth403();
            AuditEventDTO denied = auditStore.record(
                    ctx.attribute("correlationId"), client.clientId(), client.role(),
                    ctx.method().name(), ctx.path(), 403,
                    "AUTH_DENIED_403", "errorCode=FORBIDDEN_ROLE");
            sse.broadcast("audit", denied);
            writeError(ctx, 403, "FORBIDDEN_ROLE",
                    "Vai tro " + client.role() + " khong duoc phep goi endpoint nay");
            return null;
        }
        return client;
    }

    private static StreamedFile streamToTempAndHash(InputStream in, Path tempDir, long maxBytes)
            throws IOException, SagaStepException {
        Files.createDirectories(tempDir);
        Path tmp = Files.createTempFile(tempDir, "upload-", ".tmp");
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long total = 0L;
            try (DigestInputStream din = new DigestInputStream(in, md);
                 OutputStream out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = din.read(buf)) != -1) {
                    total += r;
                    if (total > maxBytes) {
                        throw new SagaStepException("PAYLOAD_TOO_LARGE", 413,
                                "Tep tai len vuot qua gioi han " + maxBytes + " bytes");
                    }
                    out.write(buf, 0, r);
                }
            }
            return new StreamedFile(tmp, total, HexFormat.of().formatHex(md.digest()));
        } catch (SagaStepException sse) {
            Files.deleteIfExists(tmp);
            throw sse;
        } catch (Exception e) {
            Files.deleteIfExists(tmp);
            throw new IOException("Loi doc stream tep: " + e.getMessage(), e);
        }
    }

    private static String hashStreamOnly(InputStream in, long maxBytes) throws IOException, SagaStepException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            long total = 0L;
            int r;
            while ((r = in.read(buf)) != -1) {
                total += r;
                if (total > maxBytes) {
                    throw new SagaStepException("PAYLOAD_TOO_LARGE", 413,
                            "Tep tai len vuot qua gioi han " + maxBytes + " bytes");
                }
                md.update(buf, 0, r);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new IOException("Loi bam stream tep: " + e.getMessage(), e);
        }
    }

    private static int parseIntParam(String raw, int def) {
        if (raw == null || raw.isBlank()) return def;
        try { return Integer.parseInt(raw.trim()); } catch (NumberFormatException e) { return def; }
    }

    private static void writeError(Context ctx, int status, String code, String message) {
        String cid = ctx.attribute("correlationId");
        ApiErrorDTO err = new ApiErrorDTO(code, message, cid, Instant.now().toString(), ctx.path());
        ctx.status(status).contentType("application/json; charset=utf-8").result(GSON.toJson(err));
    }

    private static java.util.Map<String, Object> toCleanLedgerPage(PageResponse<LedgerEntryDTO> page) {
        java.util.List<java.util.Map<String, Object>> cleanItems = new java.util.ArrayList<>();
        if (page != null && page.getItems() != null) {
            for (LedgerEntryDTO e : page.getItems()) {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("certificateId", e.getCertificateId());
                m.put("notarialNo", e.getCertificateId());
                m.put("correlationId", e.getCorrelationId());
                m.put("docId", e.getDocId());
                m.put("fileName", e.getFileName());
                m.put("fileSizeBytes", e.getFileSizeBytes());
                m.put("author", e.getAuthor());
                m.put("ownerClientId", e.getOwnerClientId());
                m.put("sha256Hex", e.getSha256Hex());
                m.put("timestampIso", e.getTimestampIso());
                m.put("status", e.getStatus());
                m.put("workflowStatus", e.getWorkflowStatus());
                m.put("docCategory", e.getDocCategory());
                m.put("revokedAtIso", e.getRevokedAtIso());
                m.put("revokedBy", e.getRevokedBy());
                m.put("revocationReason", e.getRevocationReason());
                m.put("reviewedBy", e.getReviewedBy());
                m.put("reviewedAtIso", e.getReviewedAtIso());
                m.put("rejectionReason", e.getRejectionReason());
                m.put("decisionRefNo", e.getDecisionRefNo());
                cleanItems.add(m);
            }
        }
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("items", cleanItems);
        resp.put("page", page != null ? page.getPage() : 0);
        resp.put("size", page != null ? page.getSize() : 0);
        resp.put("totalElements", page != null ? page.getTotalElements() : 0);
        resp.put("totalPages", page != null ? page.getTotalPages() : 0);
        return resp;
    }
}







