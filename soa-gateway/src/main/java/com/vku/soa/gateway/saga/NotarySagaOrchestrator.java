package com.vku.soa.gateway.saga;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
import com.vku.soa.contract.dto.FingerprintResultDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.StorageResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.FingerprintRemote;
import com.vku.soa.contract.rmi.NotaryRemote;
import com.vku.soa.contract.rmi.PingableServiceRemote;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.contract.rmi.StorageRemote;
import com.vku.soa.gateway.metrics.GatewayMetrics;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class NotarySagaOrchestrator {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ServiceBrokerRemote broker;
    private final GatewayMetrics metrics;

    public NotarySagaOrchestrator(ServiceBrokerRemote broker, GatewayMetrics metrics) {
        this.broker = broker;
        this.metrics = metrics;
    }

    public static class SagaExecutionResponse {
        public final int httpStatus;
        public final Map<String, Object> body;

        public SagaExecutionResponse(int httpStatus, Map<String, Object> body) {
            this.httpStatus = httpStatus;
            this.body = body;
        }
    }

    public SagaExecutionResponse executeNotarizeSaga(String correlationId, String fileName,
                                                     String author, byte[] fileBytes,
                                                     boolean simulateFailure) {
        long startMs = System.currentTimeMillis();
        String txId = "TX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        List<String> sagaTrace = new ArrayList<>();

        FingerprintRemote fpStub = null;
        StorageRemote storageStub = null;
        NotaryRemote notaryStub = null;

        boolean fpReserved = false;
        boolean fileStored = false;

        try {
            // Tra cứu động các dịch vụ từ SOA Broker (Round-Robin)
            fpStub = resolveService(FingerprintRemote.SERVICE_NAME, FingerprintRemote.class);
            storageStub = resolveService(StorageRemote.SERVICE_NAME, StorageRemote.class);
            notaryStub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);

            // BƯỚC 1: Đặt chỗ mã băm SHA-256 (PENDING)
            DocumentPayloadDTO initialPayload = new DocumentPayloadDTO(
                    txId, correlationId, fileName, author, fileBytes, null, null
            );
            FingerprintResultDTO fpRes = fpStub.reserveHash(initialPayload);
            fpReserved = true;
            String docId = fpRes.getDocId();
            String sha256Hex = fpRes.getSha256Hex();
            sagaTrace.add("STEP_1_FINGERPRINT_RESERVED: docId=" + docId + " (PENDING)");

            // BƯỚC 2: Lưu trữ tệp nhị phân qua GZIP RMI Socket
            DocumentPayloadDTO storagePayload = new DocumentPayloadDTO(
                    txId, correlationId, fileName, author, fileBytes, docId, sha256Hex
            );
            StorageResultDTO storageRes = storageStub.storeFile(storagePayload);
            fileStored = true;
            sagaTrace.add("STEP_2_STORAGE_SAVED: node=" + storageRes.getStorageNodeId()
                    + ", bytes=" + storageRes.getByteSize());

            // BƯỚC 3: Ký số RSA-2048 & ghi sổ cái (có thể giả lập lỗi để test Rollback)
            NotaryReceiptDTO receipt = notaryStub.signAndRecord(
                    txId, correlationId, docId, fileName, author,
                    sha256Hex, storageRes.getStorageNodeId(), simulateFailure
            );
            sagaTrace.add("STEP_3_NOTARY_SIGNED: certId=" + receipt.getCertificateId());

            // XÁC NHẬN HOÀN TẤT BƯỚC 1: PENDING -> COMMITTED
            fpStub.commitHash(txId, correlationId);
            sagaTrace.add("STEP_4_FINGERPRINT_COMMITTED: status=COMMITTED");

            long elapsed = System.currentTimeMillis() - startMs;
            metrics.recordNotarize("COMMITTED", elapsed);
            log(String.format("[SAGA-COMMIT] cid=%s | tx=%s | docId=%s | certId=%s | %d ms",
                    correlationId, txId, docId, receipt.getCertificateId(), elapsed));

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("status", "COMMITTED");
            res.put("txId", txId);
            res.put("correlationId", correlationId);
            res.put("elapsedMs", elapsed);
            res.put("receipt", receipt);
            res.put("storage", storageRes);
            res.put("sagaTrace", sagaTrace);
            return new SagaExecutionResponse(201, res);

        } catch (SagaStepException sse) {
            return handleFailure(sse.getHttpStatusHint(), sse.getErrorCode(), sse.getMessage(),
                    txId, correlationId, startMs, sagaTrace, fpStub, storageStub, fpReserved, fileStored);
        } catch (Exception ex) {
            return handleFailure(502, "REMOTE_SERVICE_ERROR", ex.getMessage(),
                    txId, correlationId, startMs, sagaTrace, fpStub, storageStub, fpReserved, fileStored);
        }
    }

    private SagaExecutionResponse handleFailure(int httpStatus, String errorCode, String reason,
                                                String txId, String correlationId, long startMs,
                                                List<String> sagaTrace,
                                                FingerprintRemote fpStub, StorageRemote storageStub,
                                                boolean fpReserved, boolean fileStored) {
        sagaTrace.add("FAILURE_DETECTED: [" + errorCode + "] " + reason);

        // HOÀN TÁC NGƯỢC CHIỀU (COMPENSATING TRANSACTIONS)
        if (fileStored && storageStub != null) {
            try {
                boolean deleted = storageStub.compensate(txId, correlationId);
                sagaTrace.add("COMPENSATE_STEP_2_STORAGE: deletedFile=" + deleted);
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

        long elapsed = System.currentTimeMillis() - startMs;
        String outcome = (httpStatus == 409) ? "CONFLICT" : "COMPENSATED";
        metrics.recordNotarize(outcome, elapsed);

        log(String.format("[SAGA-%s] cid=%s | tx=%s | code=%s | %d ms",
                outcome, correlationId, txId, errorCode, elapsed));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", outcome);
        body.put("errorCode", errorCode);
        body.put("message", reason);
        body.put("txId", txId);
        body.put("correlationId", correlationId);
        body.put("elapsedMs", elapsed);
        body.put("sagaTrace", sagaTrace);
        return new SagaExecutionResponse(httpStatus, body);
    }

    public Map<String, Object> verifyDocument(String correlationId, byte[] fileBytes) throws Exception {
        metrics.recordVerify();
        FingerprintRemote fpStub = resolveService(FingerprintRemote.SERVICE_NAME, FingerprintRemote.class);
        NotaryRemote notaryStub = resolveService(NotaryRemote.SERVICE_NAME, NotaryRemote.class);

        FingerprintResultDTO fpRes = fpStub.verifyHash(fileBytes, correlationId);
        NotaryReceiptDTO receipt = null;
        if ("COMMITTED".equals(fpRes.getStatus())) {
            receipt = notaryStub.verifySignature(fpRes.getSha256Hex(), correlationId);
        }

        boolean authentic = ("COMMITTED".equals(fpRes.getStatus()) && receipt != null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("authentic", authentic);
        result.put("correlationId", correlationId);
        result.put("sha256Hex", fpRes.getSha256Hex());
        result.put("indexStatus", fpRes.getStatus());
        result.put("docId", fpRes.getDocId());
        result.put("receipt", receipt);
        return result;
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
}