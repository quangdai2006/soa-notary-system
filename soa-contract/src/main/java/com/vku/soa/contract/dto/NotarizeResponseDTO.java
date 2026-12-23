package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class NotarizeResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static class StorageSummaryDTO implements Serializable {
        private static final long serialVersionUID = 1L;

        private String storageNodeId;
        private long byteSize;

        public StorageSummaryDTO() {}

        public StorageSummaryDTO(String storageNodeId, long byteSize) {
            this.storageNodeId = storageNodeId;
            this.byteSize = byteSize;
        }

        public String getStorageNodeId() { return storageNodeId; }
        public void setStorageNodeId(String storageNodeId) { this.storageNodeId = storageNodeId; }
        public long getByteSize() { return byteSize; }
        public void setByteSize(long byteSize) { this.byteSize = byteSize; }
    }

    private String status;
    private String txId;
    private String correlationId;
    private String ownerClientId;
    private long fileSizeBytes;
    private long elapsedMs;
    private NotaryReceiptDTO receipt;
    private StorageSummaryDTO storage;
    private List<String> sagaTrace = new ArrayList<>();

    public NotarizeResponseDTO() {}

    public NotarizeResponseDTO(String status, String txId, String correlationId,
                               String ownerClientId, long fileSizeBytes, long elapsedMs,
                               NotaryReceiptDTO receipt, StorageSummaryDTO storage,
                               List<String> sagaTrace) {
        this.status = status;
        this.txId = txId;
        this.correlationId = correlationId;
        this.ownerClientId = ownerClientId;
        this.fileSizeBytes = fileSizeBytes;
        this.elapsedMs = elapsedMs;
        this.receipt = receipt;
        this.storage = storage;
        this.sagaTrace = sagaTrace != null ? new ArrayList<>(sagaTrace) : new ArrayList<>();
    }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTxId() { return txId; }
    public void setTxId(String txId) { this.txId = txId; }
    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public String getOwnerClientId() { return ownerClientId; }
    public void setOwnerClientId(String ownerClientId) { this.ownerClientId = ownerClientId; }
    public long getFileSizeBytes() { return fileSizeBytes; }
    public void setFileSizeBytes(long fileSizeBytes) { this.fileSizeBytes = fileSizeBytes; }
    public long getElapsedMs() { return elapsedMs; }
    public void setElapsedMs(long elapsedMs) { this.elapsedMs = elapsedMs; }
    public NotaryReceiptDTO getReceipt() { return receipt; }
    public void setReceipt(NotaryReceiptDTO receipt) { this.receipt = receipt; }
    public StorageSummaryDTO getStorage() { return storage; }
    public void setStorage(StorageSummaryDTO storage) { this.storage = storage; }
    public List<String> getSagaTrace() { return sagaTrace; }
    public void setSagaTrace(List<String> sagaTrace) { this.sagaTrace = sagaTrace != null ? new ArrayList<>(sagaTrace) : new ArrayList<>(); }
}
