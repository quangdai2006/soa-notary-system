package com.vku.soa.client.core.http;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.crypto.OfflineCryptoVerifier;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.ApiErrorDTO;
import com.vku.soa.contract.dto.AuditTrailResponseDTO;
import com.vku.soa.contract.dto.BatchVerifyRequestDTO;
import com.vku.soa.contract.dto.BatchVerifyResponseDTO;
import com.vku.soa.contract.dto.CertificateStatus;
import com.vku.soa.contract.dto.ChaosToggleRequestDTO;
import com.vku.soa.contract.dto.ClusterSnapshotDTO;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotarizeResponseDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevokeCertificateRequestDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.contract.dto.VerifyResultDTO;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

public class SoaHttpClient {
    private static final long PROGRESS_STEP_BYTES = 64L * 1024;
    private static final Type LEDGER_PAGE_TYPE = new TypeToken<PageResponse<LedgerEntryDTO>>() {}.getType();
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public record HealthInfo(String status, String apiVersion, String timestampIso,
                             String rawJson, String correlationId) {}

    public record NotarizeCallResult(int httpStatus, String correlationId, String txId,
                                     NotarizeResponseDTO response, ApiErrorDTO error, String rawBody) {
        public boolean isSuccess() {
            return httpStatus >= 200 && httpStatus < 300 && response != null;
        }
    }

    public record HeadDownloadInfo(long contentLength, String etag, String sha256Hex,
                                   String docId, String certificateStatus,
                                   String contentDisposition, String suggestedFileName,
                                   String correlationId) {}

    public record DownloadResult(HeadDownloadInfo info, Path savedPath, long bytesWritten,
                                 String computedSha256, boolean hashMatched) {}

    public record ChaosResponse(boolean chaosEnabled, boolean chaosSagaFailArmed,
                                String mode, String correlationId) {}

    private final ClientConfig config;
    private final HttpClient httpClient;

    public SoaHttpClient(ClientConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(config.getTimeoutMs()))
                .build();
    }

    public ClientConfig getConfig() { return config; }

    public HealthInfo checkHealth() throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/health", cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
        return new HealthInfo(
                getStr(obj, "status"),
                getStr(obj, "apiVersion"),
                getStr(obj, "timestampIso"),
                resp.body(),
                headerCid(resp.headers(), cid)
        );
    }

    public PublicKeyInfoDTO getPublicKey() throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/crypto/public-key", cid, false, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, PublicKeyInfoDTO.class, cid);
    }

    public PublicKeyInfoDTO fetchAndCachePublicKey() throws IOException, InterruptedException, ApiException {
        PublicKeyInfoDTO info = getPublicKey();
        OfflineCryptoVerifier.savePublicKeyCache(config.getPublicKeyCachePath(), info);
        return info;
    }

    public record ConditionalResult<T>(int httpStatus, String etag, T body, String correlationId) {
        public boolean isNotModified() { return httpStatus == 304; }
    }

    public SignedCrlSnapshotDTO getCrlSnapshot() throws IOException, InterruptedException, ApiException {
        return getCrlSnapshotIfModified(null).body();
    }

    public ConditionalResult<SignedCrlSnapshotDTO> getCrlSnapshotIfModified(String ifNoneMatch)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest.Builder b = baseBuilder("/revocations/snapshot", cid, true, config.getTimeoutMs())
                .header("Accept", "application/json");
        if (ifNoneMatch != null && !ifNoneMatch.isBlank()) {
            b.header("If-None-Match", ifNoneMatch.trim());
        }
        HttpResponse<String> resp = httpClient.send(b.GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String etag = resp.headers().firstValue("ETag").orElse("");
        String resCid = headerCid(resp.headers(), cid);
        if (resp.statusCode() == 304) {
            return new ConditionalResult<>(304, etag, null, resCid);
        }
        SignedCrlSnapshotDTO dto = parseOrThrow(resp, SignedCrlSnapshotDTO.class, cid);
        return new ConditionalResult<>(resp.statusCode(), etag, dto, resCid);
    }

    public SignedCrlSnapshotDTO fetchAndCacheCrlSnapshot() throws IOException, InterruptedException, ApiException {
        SignedCrlSnapshotDTO snap = getCrlSnapshot();
        OfflineCryptoVerifier.saveCrlCache(config.getCrlCachePath(), snap);
        return snap;
    }

    public NotarizeCallResult notarizeFile(Path file, String author, ProgressListener progress)
            throws IOException, InterruptedException {
        String cid = CorrelationIdGenerator.nextId();
        Map<String, String> textFields = new LinkedHashMap<>();
        if (author != null && !author.isBlank()) {
            textFields.put("author", author.trim());
        }
        MultipartFileBodyPublisher publisher = new MultipartFileBodyPublisher(
                textFields, "file", file, probeContentType(file), progress);

        HttpRequest req = baseBuilder("/documents/notarize", cid, true, config.getUploadTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", publisher.contentType())
                .POST(publisher)
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String resCid = headerCid(resp.headers(), cid);
        String txId = resp.headers().firstValue("X-Transaction-ID").orElse(null);
        String body = resp.body();

        NotarizeResponseDTO notarizeResp = null;
        ApiErrorDTO apiError = null;
        if (body != null && !body.isBlank()) {
            try {
                JsonElement el = JsonParser.parseString(body);
                if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("receiptId") && obj.has("docId")) {
                        NotaryReceiptDTO receipt = new NotaryReceiptDTO(
                                getStrOrNull(obj, "receiptId"),
                                getStrOrNull(obj, "docId"),
                                getStrOrNull(obj, "fileName"),
                                getStrOrNull(obj, "author"),
                                getStrOrNull(obj, "sha256"),
                                getStrOrNull(obj, "rsaSignatureBase64"),
                                getStrOrNull(obj, "submittedAt"),
                                null
                        );
                        long sizeBytes = getLong(obj, "fileSizeBytes", 0L);
                        notarizeResp = new NotarizeResponseDTO(
                                getStrOrNull(obj, "summaryStatus"),
                                null,
                                resCid,
                                getStrOrNull(obj, "ownerClientId"),
                                sizeBytes,
                                0L,
                                receipt,
                                new NotarizeResponseDTO.StorageSummaryDTO(null, sizeBytes),
                                Collections.emptyList()
                        );
                    } else if (obj.has("sagaTrace") || obj.has("receipt")) {
                        notarizeResp = GSON.fromJson(obj, NotarizeResponseDTO.class);
                        if (txId == null && notarizeResp != null) txId = notarizeResp.getTxId();
                    } else if (obj.has("errorCode")) {
                        apiError = GSON.fromJson(obj, ApiErrorDTO.class);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return new NotarizeCallResult(resp.statusCode(), resCid, txId, notarizeResp, apiError, body);
    }

    public PageResponse<LedgerEntryDTO> listMyDocuments(String status, int page, int size)
            throws IOException, InterruptedException, ApiException {
        StringJoiner q = new StringJoiner("&", "?", "");
        q.setEmptyValue("");
        addParam(q, "status", status);
        addParam(q, "page", String.valueOf(Math.max(page, 0)));
        addParam(q, "size", String.valueOf(Math.max(size, 1)));

        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/documents" + q, cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseTypeOrThrow(resp, LEDGER_PAGE_TYPE, cid);
    }

    public LedgerEntryDTO getDocument(String docId) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/documents/" + encodePath(docId), cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseLedgerEntryCompat(resp, cid);
    }

    public LedgerEntryDTO getReceipt(String certificateId) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/receipts/" + encodePath(certificateId), cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseLedgerEntryCompat(resp, cid);
    }

    public HeadDownloadInfo headDownload(String docId) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/documents/" + encodePath(docId) + "/download", cid, true, config.getTimeoutMs())
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
        if (resp.statusCode() != 200) {
            throw new ApiException(resp.statusCode(), "HEAD download that bai", headerCid(resp.headers(), cid));
        }
        return parseDownloadHeaders(resp.headers(), docId, cid);
    }

    public DownloadResult downloadDocument(String docId, Path destFile, ProgressListener progress)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/documents/" + encodePath(docId) + "/download", cid, true, config.getUploadTimeoutMs())
                .GET()
                .build();
        HttpResponse<InputStream> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            try (InputStream errIn = resp.body()) {
                String body = new String(errIn.readNBytes(65536), StandardCharsets.UTF_8);
                throw toApiException(resp.statusCode(), body, headerCid(resp.headers(), cid));
            }
        }

        HeadDownloadInfo info = parseDownloadHeaders(resp.headers(), docId, cid);
        Path parent = destFile.toAbsolutePath().normalize().getParent();
        if (parent != null) Files.createDirectories(parent);

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long written = 0L;
            long lastReported = -1L;
            try (InputStream rawIn = resp.body();
                 DigestInputStream din = new DigestInputStream(rawIn, md);
                 OutputStream out = Files.newOutputStream(destFile)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = din.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    written += n;
                    if (progress != null && (lastReported < 0 || written - lastReported >= PROGRESS_STEP_BYTES)) {
                        lastReported = written;
                        progress.onProgress(written, info.contentLength());
                    }
                }
            }
            if (progress != null) {
                progress.onProgress(written, info.contentLength());
            }
            String computed = HexFormat.of().formatHex(md.digest());
            boolean matched = info.sha256Hex() != null && !info.sha256Hex().isBlank()
                    && computed.equalsIgnoreCase(info.sha256Hex());
            return new DownloadResult(info, destFile, written, computed, matched);
        } catch (Exception e) {
            try { Files.deleteIfExists(destFile); } catch (IOException ignored) {}
            if (e instanceof IOException io) throw io;
            throw new IOException("Loi luu tep tai ve: " + e.getMessage(), e);
        }
    }

    public VerifyResultDTO verifyByFile(Path file, ProgressListener progress)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        MultipartFileBodyPublisher publisher = new MultipartFileBodyPublisher(
                Map.of(), "file", file, probeContentType(file), progress);
        HttpRequest req = baseBuilder("/verify", cid, true, config.getUploadTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", publisher.contentType())
                .POST(publisher)
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, VerifyResultDTO.class, cid);
    }

    public VerifyResultDTO verifyByHash(String sha256Hex) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        Map<String, String> payload = Map.of("sha256Hex", sha256Hex.trim().toLowerCase(Locale.ROOT));
        HttpRequest req = baseBuilder("/verify", cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, VerifyResultDTO.class, cid);
    }

    public BatchVerifyResponseDTO verifyBatch(List<BatchVerifyRequestDTO.Item> items)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        BatchVerifyRequestDTO dto = new BatchVerifyRequestDTO(items);
        HttpRequest req = baseBuilder("/verify/batch", cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(dto), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, BatchVerifyResponseDTO.class, cid);
    }

    public PageResponse<LedgerEntryDTO> queryLedger(String status, String ownerClientId, String sha256,
                                                    String fromIso, String toIso, int page, int size)
            throws IOException, InterruptedException, ApiException {
        StringJoiner q = new StringJoiner("&", "?", "");
        q.setEmptyValue("");
        addParam(q, "status", status);
        addParam(q, "ownerClientId", ownerClientId);
        addParam(q, "sha256", sha256);
        addParam(q, "from", fromIso);
        addParam(q, "to", toIso);
        addParam(q, "page", String.valueOf(Math.max(page, 0)));
        addParam(q, "size", String.valueOf(Math.max(size, 1)));

        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/ledger" + q, cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseTypeOrThrow(resp, LEDGER_PAGE_TYPE, cid);
    }

    /** @deprecated v2.1: dung getBusinessAudit (AUDITOR) hoac getAdminTrace (ADMIN). */
    @Deprecated
    public AuditTrailResponseDTO getAuditTrail(String targetCorrelationId)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/audit/" + encodePath(targetCorrelationId.trim()), cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, AuditTrailResponseDTO.class, cid);
    }

    public JsonObject getBusinessAudit(String targetCorrelationId)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/audit/" + encodePath(targetCorrelationId.trim()), cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    public AuditTrailResponseDTO getAdminTrace(String targetCorrelationId)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/admin/traces/" + encodePath(targetCorrelationId.trim()), cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, AuditTrailResponseDTO.class, cid);
    }

    public RevokeCertificateResponseDTO revokeCertificate(String certificateId, String reason)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        RevokeCertificateRequestDTO dto = new RevokeCertificateRequestDTO(reason.trim());
        HttpRequest req = baseBuilder("/certificates/" + encodePath(certificateId.trim()) + "/revoke",
                        cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(dto), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
        RevokeCertificateResponseDTO respDto = GSON.fromJson(obj, RevokeCertificateResponseDTO.class);
        if (respDto != null && respDto.getCertificateId() == null && obj.has("receiptId")) {
        respDto.setCertificateId(getStrOrNull(obj, "receiptId"));
        }
        return respDto;
    }

    public PageResponse<LedgerEntryDTO> getNotaryQueue(String status, int page, int size)
            throws IOException, InterruptedException, ApiException {
        StringJoiner q = new StringJoiner("&", "?", "");
        q.setEmptyValue("");
        addParam(q, "status", status == null || status.isBlank() ? "PENDING_REVIEW" : status);
        addParam(q, "page", String.valueOf(Math.max(page, 0)));
        addParam(q, "size", String.valueOf(Math.max(size, 1)));

        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/notary/queue" + q, cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseTypeOrThrow(resp, LEDGER_PAGE_TYPE, cid);
    }

    public JsonObject approveCertificate(String docId) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/certificates/" + encodePath(docId.trim()) + "/approve",
                        cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    public JsonObject rejectCertificate(String docId, String reason) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        String body = GSON.toJson(Map.of("reason", reason.trim()));
        HttpRequest req = baseBuilder("/certificates/" + encodePath(docId.trim()) + "/reject",
                        cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    public JsonObject createShareToken(String docId, int ttlMinutes, int maxUses, String note)
            throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ttlMinutes", ttlMinutes);
        payload.put("maxUses", maxUses);
        if (note != null && !note.isBlank()) payload.put("note", note.trim());

        HttpRequest req = baseBuilder("/documents/" + encodePath(docId.trim()) + "/share-token",
                        cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    public JsonObject verifyShared(String shareCode) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/verify/shared/" + encodePath(shareCode.trim()), cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), cid));
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    public ClusterSnapshotDTO getClusterSnapshot() throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        HttpRequest req = baseBuilder("/admin/cluster", cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseOrThrow(resp, ClusterSnapshotDTO.class, cid);
    }

    /** @deprecated v2.1: mac dinh tra 404 tren gateway khi soa.chaos.enabled=false. */
    @Deprecated
    public ChaosResponse setChaosSagaFail(String mode) throws IOException, InterruptedException, ApiException {
        String cid = CorrelationIdGenerator.nextId();
        ChaosToggleRequestDTO dto = new ChaosToggleRequestDTO(mode);
        HttpRequest req = baseBuilder("/admin/chaos/saga-fail", cid, true, config.getTimeoutMs())
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(dto), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String resCid = headerCid(resp.headers(), cid);
        if (resp.statusCode() != 200) {
            throw toApiException(resp.statusCode(), resp.body(), resCid);
        }
        JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
        return new ChaosResponse(
                obj.has("chaosEnabled") && obj.get("chaosEnabled").getAsBoolean(),
                obj.has("chaosSagaFailArmed") && obj.get("chaosSagaFailArmed").getAsBoolean(),
                getStr(obj, "mode"),
                resCid
        );
    }

    private HttpRequest.Builder baseBuilder(String path, String cid, boolean includeAuth, int timeoutMs) {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(config.getServerUrl() + path))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("X-Correlation-ID", cid);
        if (includeAuth && config.getApiKey() != null && !config.getApiKey().isBlank()) {
            b.header("X-Api-Key", config.getApiKey());
        }
        if (includeAuth && config.getClientId() != null && !config.getClientId().isBlank()) {
            b.header("X-Client-ID", config.getClientId());
        }
        return b;
    }

    private <T> T parseOrThrow(HttpResponse<String> resp, Class<T> type, String fallbackCid) throws ApiException {
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), fallbackCid));
        }
        return GSON.fromJson(resp.body(), type);
    }

    private <T> T parseTypeOrThrow(HttpResponse<String> resp, Type type, String fallbackCid) throws ApiException {
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), fallbackCid));
        }
        return GSON.fromJson(resp.body(), type);
    }

    private static ApiException toApiException(int status, String body, String cid) {
        if (body != null && !body.isBlank()) {
            try {
                ApiErrorDTO err = GSON.fromJson(body, ApiErrorDTO.class);
                if (err != null && err.getErrorCode() != null) {
                    return new ApiException(status, err);
                }
            } catch (Exception ignored) {
            }
        }
        return new ApiException(status, body, cid);
    }

    private static HeadDownloadInfo parseDownloadHeaders(HttpHeaders h, String docId, String fallbackCid) {
        long len = -1L;
        String lenRaw = h.firstValue("Content-Length").orElse(null);
        if (lenRaw != null) {
            try { len = Long.parseLong(lenRaw.trim()); } catch (NumberFormatException ignored) {}
        }
        String cd = h.firstValue("Content-Disposition").orElse("");
        String suggested = FormatUtils.extractFileNameFromContentDisposition(cd, docId + ".bin");
        return new HeadDownloadInfo(
                len,
                h.firstValue("ETag").orElse(""),
                h.firstValue("X-File-SHA256").orElse(""),
                h.firstValue("X-Document-ID").orElse(docId),
                h.firstValue("X-Certificate-Status").orElse(""),
                cd,
                suggested,
                headerCid(h, fallbackCid)
        );
    }

    private static String headerCid(HttpHeaders headers, String fallback) {
        return headers.firstValue("X-Correlation-ID").orElse(fallback);
    }

    private static void addParam(StringJoiner joiner, String key, String value) {
        if (value == null || value.isBlank()) return;
        joiner.add(URLEncoder.encode(key, StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(value.trim(), StandardCharsets.UTF_8));
    }

    private static String encodePath(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

        private LedgerEntryDTO parseLedgerEntryCompat(HttpResponse<String> resp, String fallbackCid) throws ApiException {
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw toApiException(resp.statusCode(), resp.body(), headerCid(resp.headers(), fallbackCid));
        }
        JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
        if (obj.has("certificateId") || obj.has("sha256Hex")) {
            return GSON.fromJson(obj, LedgerEntryDTO.class);
        }
        LedgerEntryDTO entry = new LedgerEntryDTO();
        entry.setDocId(getStrOrNull(obj, "docId"));
        entry.setCertificateId(getStrOrNull(obj, "receiptId"));
        entry.setCorrelationId(getStrOrNull(obj, "trackingCode"));
        entry.setFileName(getStrOrNull(obj, "fileName"));
        entry.setFileSizeBytes(getLong(obj, "fileSizeBytes", 0L));
        entry.setAuthor(getStrOrNull(obj, "author"));
        entry.setOwnerClientId(getStrOrNull(obj, "ownerClientId"));
        entry.setSha256Hex(getStrOrNull(obj, "sha256"));
        entry.setRsaSignatureBase64(getStrOrNull(obj, "rsaSignatureBase64"));
        entry.setTimestampIso(getStrOrNull(obj, "submittedAt"));
        String summary = getStr(obj, "summaryStatus");
        entry.setStatus("REVOKED".equalsIgnoreCase(summary) ? CertificateStatus.REVOKED : CertificateStatus.ACTIVE);
        entry.setRevokedAtIso(getStrOrNull(obj, "revokedAtIso"));
        entry.setRevokedBy(getStrOrNull(obj, "revokedBy"));
        entry.setRevocationReason(getStrOrNull(obj, "revocationReason"));
        return entry;
    }

    private static String getStr(JsonObject obj, String key) {
        return (obj.has(key) && !obj.get(key).isJsonNull()) ? obj.get(key).getAsString() : "";
    }

    private static String getStrOrNull(JsonObject obj, String key) {
        return (obj.has(key) && !obj.get(key).isJsonNull()) ? obj.get(key).getAsString() : null;
    }

    private static long getLong(JsonObject obj, String key, long def) {
        if (obj.has(key) && !obj.get(key).isJsonNull()) {
            try { return obj.get(key).getAsLong(); } catch (Exception ignored) {}
        }
        return def;
    }

    private static String probeContentType(Path file) {
        try {
            String probed = Files.probeContentType(file);
            return (probed == null || probed.isBlank()) ? "application/octet-stream" : probed;
        } catch (Exception e) {
            return "application/octet-stream";
        }
    }
}