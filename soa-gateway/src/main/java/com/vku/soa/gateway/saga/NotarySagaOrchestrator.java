package com.vku.soa.gateway.saga;

import com.vku.soa.contract.dto.ApiErrorDTO;
import com.vku.soa.contract.dto.BatchVerifyRequestDTO;
import com.vku.soa.contract.dto.BatchVerifyResponseDTO;
import com.vku.soa.contract.dto.FingerprintResultDTO;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotarizeResponseDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.SagaTraceDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.contract.dto.StorageFileMetaDTO;
import com.vku.soa.contract.dto.StorageResultDTO;
import com.vku.soa.contract.dto.VerifyResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.FingerprintRemote;
import com.vku.soa.contract.rmi.NotaryRemote;
import com.vku.soa.contract.rmi.PingableServiceRemote;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.contract.rmi.StorageRemote;
import com.vku.soa.gateway.audit.AuditLogStore;
import com.vku.soa.gateway.config.GatewayConfig;
import com.vku.soa.gateway.metrics.GatewayMetrics;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class NotarySagaOrchestrator {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final long CRL_CACHE_TTL_MS = 30_000L;

    public static class SagaExecutionResponse {
        public final int httpStatus;
        public final Object body;
        public final String txId;
        public final String outcome;
        public final String detail;

        public SagaExecutionResponse(int httpStatus, Object body, String txId, String outcome, String detail) {
            this.httpStatus = httpStatus;
            this.body = body;
            this.txId = txId;
            this.outcome = outcome;
            this.detail = detail;
        }
    }

    private final ServiceBrokerRemote broker;
    private final GatewayMetrics metrics;
    private final AuditLogStore auditStore;
    private final AtomicBoolean chaosSagaFailArmed = new AtomicBoolean(false);

    private volatile SignedCrlSnapshotDTO cachedCrl;
    private volatile long cachedCrlAtMs = 0L;
    private volatile String cachedSignerKeyId;

    public NotarySagaOrchestrator(ServiceBrokerRemote broker, GatewayMetrics metrics, AuditLogStore auditStore) {
        this.broker = broker;
        this.metrics = metrics;
        this.auditStore = auditStore;
    }

    public boolean isChaosSagaFailArmed() {
        return chaosSagaFailArmed.get();
    }

    public void setChaosSagaFailMode(String mode) {
        if ("ONCE".equalsIgnoreCase(mode)) {
            chaosSagaFailArmed.set(true);
        } else {
            chaosSagaFailArmed.set(false);
        }
    }

    public SagaExecutionResponse executeNotarizeSagaStream(String correlationId, String path,
                                                           String fileName, String author,
                                                           String ownerClientId, Path tempFile,
                                                           long fileSizeBytes, String sha256Hex) {
        long startMs = System.currentTimeMillis();
        String txId = "TX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        SagaTraceDTO trace = new SagaTraceDTO(txId, correlationId);
        List<String> sagaTrace = trace.getStepLogs();

        FingerprintRemote fpStub = null;
        StorageRemote storageStub = null;
        NotaryRemote notaryStub = null;

        boolean fpReserved = false;
        boolean storageStarted = false;
        boolean simulateFail = chaosSagaFailArmed.compareAndSet(true, false);

        try {
            fpStub = resolveService(FingerprintRemote.SERVICE_NAME, FingerprintRemote.class);
            storageStub = resolveService(StorageRemote.SERVICE_NAME, StorageRemote.class);
            notaryStub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);

            // STEP 1: Reserve hash digest only (zero large byte[] over RMI)
            FingerprintResultDTO fpRes = fpStub.reserveHashDigest(txId, correlationId, fileName, author, sha256Hex);
            fpReserved = true;
            String docId = fpRes.getDocId();
            sagaTrace.add("STEP_1_FINGERPRINT_RESERVED: docId=" + docId + " (PENDING)");

            // STEP 2: Stream file in 512 KiB chunks over existing GZIP RMI Socket
            storageStub.beginUpload(txId, correlationId, docId, fileName, fileSizeBytes, sha256Hex);
            storageStarted = true;
            try (InputStream in = new BufferedInputStream(Files.newInputStream(tempFile), GatewayConfig.STREAM_CHUNK_BYTES)) {
                byte[] buf = new byte[GatewayConfig.STREAM_CHUNK_BYTES];
                long offset = 0L;
                int read;
                while ((read = in.read(buf)) != -1) {
                    byte[] chunk = (read == buf.length) ? buf : Arrays.copyOf(buf, read);
                    offset = storageStub.uploadChunk(txId, offset, chunk);
                }
            }
            StorageResultDTO storageRes = storageStub.finishUpload(txId, correlationId);
            sagaTrace.add("STEP_2_STORAGE_SAVED: node=" + storageRes.getStorageNodeId()
                    + ", bytes=" + storageRes.getByteSize());

            // STEP 3: Sign RSA-2048 & persist ledger entry
            LedgerEntryDTO entry = notaryStub.signAndRecordV2(
                    txId, correlationId, docId, fileName, fileSizeBytes,
                    author, ownerClientId, sha256Hex, storageRes.getStorageNodeId(), simulateFail
            );
            sagaTrace.add("STEP_3_NOTARY_SIGNED: certId=" + entry.getCertificateId());

            // STEP 4: Commit fingerprint PENDING -> COMMITTED
            fpStub.commitHash(txId, correlationId);
            sagaTrace.add("STEP_4_FINGERPRINT_COMMITTED: status=COMMITTED");

            trace.setFinalState("COMMITTED");
            auditStore.putSagaTrace(trace);

            long elapsed = System.currentTimeMillis() - startMs;
            metrics.recordNotarize("COMMITTED", elapsed);
            log(String.format("[SAGA-COMMIT] cid=%s | tx=%s | docId=%s | certId=%s | %d ms",
                    correlationId, txId, docId, entry.getCertificateId(), elapsed));

            NotarizeResponseDTO body = new NotarizeResponseDTO(
                    "COMMITTED",
                    txId,
                    correlationId,
                    ownerClientId,
                    fileSizeBytes,
                    elapsed,
                    entry.toNotaryReceiptDTO(),
                    new NotarizeResponseDTO.StorageSummaryDTO(storageRes.getStorageNodeId(), storageRes.getByteSize()),
                    sagaTrace
            );
            return new SagaExecutionResponse(201, body, txId, "NOTARIZE_COMMITTED",
                    "docId=" + docId + " certId=" + entry.getCertificateId() + " txId=" + txId);

        } catch (SagaStepException sse) {
            return handleFailure(sse.getHttpStatusHint(), sse.getErrorCode(), sse.getMessage(),
                    path, txId, correlationId, startMs, trace, fpStub, storageStub, fpReserved, storageStarted);
        } catch (Exception ex) {
            return handleFailure(502, "REMOTE_SERVICE_ERROR", ex.getMessage(),
                    path, txId, correlationId, startMs, trace, fpStub, storageStub, fpReserved, storageStarted);
        }
    }

    private SagaExecutionResponse handleFailure(int httpStatus, String errorCode, String reason,
                                                String path, String txId, String correlationId, long startMs,
                                                SagaTraceDTO trace, FingerprintRemote fpStub, StorageRemote storageStub,
                                                boolean fpReserved, boolean storageStarted) {
        List<String> sagaTrace = trace.getStepLogs();
        sagaTrace.add("FAILURE_DETECTED: [" + errorCode + "] " + reason);

        if (storageStarted && storageStub != null) {
            try {
                boolean deleted = storageStub.compensate(txId, correlationId);
                sagaTrace.add("COMPENSATE_STEP_2_STORAGE: cleaned=" + deleted);
            } catch (Exception e) {
                sagaTrace.add("COMPENSATE_STEP_2_STORAGE_ERROR: " + e.getMessage());
            }
        }
        if (fpReserved && fpStub != null) {
            try {
                boolean removed = fpStub.compensate(txId, correlationId);
                sagaTrace.add("COMPENSATE_STEP_1_FINGERPRINT: removedPending=" + removed);
            } catch (Exception e) {
                sagaTrace.add("COMPENSATE_STEP_1_FINGERPRINT_ERROR: " + e.getMessage());
            }
        }

        String outcome = (httpStatus == 409) ? "CONFLICT" : "COMPENSATED";
        trace.setFinalState(outcome);
        auditStore.putSagaTrace(trace);

        long elapsed = System.currentTimeMillis() - startMs;
        metrics.recordNotarize(outcome, elapsed);
        log(String.format("[SAGA-%s] cid=%s | tx=%s | code=%s | %d ms",
                outcome, correlationId, txId, errorCode, elapsed));

        ApiErrorDTO err = new ApiErrorDTO(errorCode, reason, correlationId, Instant.now().toString(), path);
        return new SagaExecutionResponse(httpStatus, err, txId, "NOTARIZE_" + outcome,
                "txId=" + txId + " errorCode=" + errorCode);
    }

    public VerifyResultDTO verifyByHash(String correlationId, String sha256Hex) throws Exception {
        metrics.recordVerify();
        String norm = sha256Hex.trim().toLowerCase(Locale.ROOT);
        FingerprintRemote fpStub = resolveService(FingerprintRemote.SERVICE_NAME, FingerprintRemote.class);
        NotaryRemote notaryStub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);
        FingerprintResultDTO fpRes = fpStub.verifyHashDigest(norm, correlationId);
        return notaryStub.verifyByHashV2(norm, correlationId, fpRes.getStatus());
    }

    public BatchVerifyResponseDTO verifyBatch(String correlationId, List<BatchVerifyRequestDTO.Item> items)
            throws Exception {
        metrics.recordVerify();
        FingerprintRemote fpStub = resolveService(FingerprintRemote.SERVICE_NAME, FingerprintRemote.class);
        NotaryRemote notaryStub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);

        int valid = 0, revoked = 0, notFound = 0, invalidSig = 0;
        long crlVersion = 0L;
        List<BatchVerifyResponseDTO.ItemResult> results = new ArrayList<>();

        for (BatchVerifyRequestDTO.Item item : items) {
            String norm = item.getSha256Hex().trim().toLowerCase(Locale.ROOT);
            FingerprintResultDTO fpRes = fpStub.verifyHashDigest(norm, correlationId);
            VerifyResultDTO vr = notaryStub.verifyByHashV2(norm, correlationId, fpRes.getStatus());
            crlVersion = Math.max(crlVersion, vr.getCrlVersion());

            switch (vr.getVerificationStatus()) {
                case VALID -> valid++;
                case REVOKED -> revoked++;
                case NOT_FOUND -> notFound++;
                case INVALID_SIGNATURE -> invalidSig++;
                case PENDING_REVIEW, REJECTED -> { }
            }

            String certId = vr.getReceipt() != null ? vr.getReceipt().getCertificateId() : null;
            String revokedAt = vr.getRevocation() != null ? vr.getRevocation().getRevokedAtIso() : null;
            results.add(new BatchVerifyResponseDTO.ItemResult(
                    item.getClientRef(), norm, vr.isAuthentic(),
                    vr.getVerificationStatus(), vr.getDocId(), certId, revokedAt
            ));
        }

        BatchVerifyResponseDTO.Summary summary =
                new BatchVerifyResponseDTO.Summary(items.size(), valid, revoked, notFound, invalidSig);
        return new BatchVerifyResponseDTO(correlationId, crlVersion, summary, results);
    }

    public PublicKeyInfoDTO getPublicKeyInfo() throws Exception {
        PublicKeyInfoDTO info = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class).getPublicKeyInfo();
        if (info != null && info.getKeyId() != null && !info.getKeyId().isBlank()) {
            cachedSignerKeyId = info.getKeyId();
        }
        return info;
    }

    public String getSignerKeyIdSafe() {
        String local = cachedSignerKeyId;
        if (local != null && !local.isBlank()) return local;
        try {
            PublicKeyInfoDTO info = getPublicKeyInfo();
            if (info != null && info.getKeyId() != null && !info.getKeyId().isBlank()) {
                return info.getKeyId();
            }
        } catch (Exception ignored) {
        }
        return "rsa-notary-unknown";
    }

    public SignedCrlSnapshotDTO getCrlSnapshotCached() throws Exception {
        long now = System.currentTimeMillis();
        SignedCrlSnapshotDTO local = cachedCrl;
        if (local != null && (now - cachedCrlAtMs) < CRL_CACHE_TTL_MS) {
            return local;
        }
        SignedCrlSnapshotDTO fresh = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class).getCrlSnapshot();
        cachedCrl = fresh;
        cachedCrlAtMs = now;
        return fresh;
    }

    public void invalidateCrlCache() {
        cachedCrl = null;
        cachedCrlAtMs = 0L;
    }

    public PageResponse<LedgerEntryDTO> queryLedger(String status, String ownerClientId, String sha256Hex,
                                                    String fromIso, String toIso, int page, int size) throws Exception {
        return resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class)
                .queryLedger(status, ownerClientId, sha256Hex, fromIso, toIso, page, size);
    }

    public LedgerEntryDTO findByDocId(String docId) throws Exception {
        return resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class).findByDocId(docId);
    }

    public LedgerEntryDTO findByCertificateId(String certificateId) throws Exception {
        return resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class).findByCertificateId(certificateId);
    }

    public RevokeCertificateResponseDTO revokeCertificate(String certificateId, String revokedBy,
                                                          String reason, String correlationId) throws Exception {
        RevokeCertificateResponseDTO resp = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class)
                .revokeCertificate(certificateId, revokedBy, reason, correlationId);
        if (resp != null && !resp.isAlreadyRevoked()) {
            invalidateCrlCache();
            metrics.recordRevoked();
        }
        return resp;
    }

    public long getCrlVersionSafe() {
        try {
            SignedCrlSnapshotDTO snap = cachedCrl;
            if (snap != null) return snap.getVersion();
            return getCrlSnapshotCached().getVersion();
        } catch (Exception e) {
            return 0L;
        }
    }

    public StorageRemote resolveStorageById(String storageNodeId) throws SagaStepException {
        try {
            PingableServiceRemote stub = broker.lookupServiceById(StorageRemote.SERVICE_NAME, storageNodeId);
            if (stub == null) {
                throw new SagaStepException("STORAGE_NODE_OFFLINE", 503,
                        "Node luu tru '" + storageNodeId + "' hien dang offline");
            }
            return (StorageRemote) stub;
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new SagaStepException("STORAGE_NODE_OFFLINE", 503,
                    "Khong the ket noi node luu tru '" + storageNodeId + "': " + e.getMessage());
        }
    }

    public StorageFileMetaDTO getStorageMeta(StorageRemote storageStub, String docId) throws Exception {
        return storageStub.getFileMeta(docId);
    }

    private <T> T resolveService(String serviceName, Class<T> type) throws SagaStepException {
        try {
            PingableServiceRemote stub = broker.lookupService(serviceName);
            if (stub == null) {
                throw new SagaStepException("SERVICE_UNAVAILABLE", 503,
                        "Khong co node ONLINE nao cho dich vu: " + serviceName);
            }
            return type.cast(stub);
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new SagaStepException("BROKER_LOOKUP_ERROR", 502,
                    "Loi tra cuu dich vu " + serviceName + ": " + e.getMessage());
        }
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "][SAGA] " + msg);
    }

    public boolean approveCertificate(String certificateId, String reviewedBy, String decisionRefNo) throws Exception {
        NotaryRemote stub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);
        return stub.approveCertificate(certificateId, reviewedBy, decisionRefNo);
    }

    public boolean rejectCertificate(String certificateId, String reviewedBy, String rejectionReason, String decisionRefNo) throws Exception {
        NotaryRemote stub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);
        return stub.rejectCertificate(certificateId, reviewedBy, rejectionReason, decisionRefNo);
    }
}

