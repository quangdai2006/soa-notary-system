package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class BatchVerifyResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static class Summary implements Serializable {
        private static final long serialVersionUID = 1L;

        private int total;
        private int valid;
        private int revoked;
        private int notFound;
        private int invalidSignature;

        public Summary() {}

        public Summary(int total, int valid, int revoked, int notFound, int invalidSignature) {
            this.total = total;
            this.valid = valid;
            this.revoked = revoked;
            this.notFound = notFound;
            this.invalidSignature = invalidSignature;
        }

        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public int getValid() { return valid; }
        public void setValid(int valid) { this.valid = valid; }
        public int getRevoked() { return revoked; }
        public void setRevoked(int revoked) { this.revoked = revoked; }
        public int getNotFound() { return notFound; }
        public void setNotFound(int notFound) { this.notFound = notFound; }
        public int getInvalidSignature() { return invalidSignature; }
        public void setInvalidSignature(int invalidSignature) { this.invalidSignature = invalidSignature; }
    }

    public static class ItemResult implements Serializable {
        private static final long serialVersionUID = 1L;

        private String clientRef;
        private String sha256Hex;
        private boolean authentic;
        private VerificationStatus verificationStatus;
        private String docId;
        private String certificateId;
        private String revokedAtIso;

        public ItemResult() {}

        public ItemResult(String clientRef, String sha256Hex, boolean authentic,
                          VerificationStatus verificationStatus, String docId,
                          String certificateId, String revokedAtIso) {
            this.clientRef = clientRef;
            this.sha256Hex = sha256Hex;
            this.authentic = authentic;
            this.verificationStatus = verificationStatus;
            this.docId = docId;
            this.certificateId = certificateId;
            this.revokedAtIso = revokedAtIso;
        }

        public String getClientRef() { return clientRef; }
        public void setClientRef(String clientRef) { this.clientRef = clientRef; }
        public String getSha256Hex() { return sha256Hex; }
        public void setSha256Hex(String sha256Hex) { this.sha256Hex = sha256Hex; }
        public boolean isAuthentic() { return authentic; }
        public void setAuthentic(boolean authentic) { this.authentic = authentic; }
        public VerificationStatus getVerificationStatus() { return verificationStatus; }
        public void setVerificationStatus(VerificationStatus verificationStatus) { this.verificationStatus = verificationStatus; }
        public String getDocId() { return docId; }
        public void setDocId(String docId) { this.docId = docId; }
        public String getCertificateId() { return certificateId; }
        public void setCertificateId(String certificateId) { this.certificateId = certificateId; }
        public String getRevokedAtIso() { return revokedAtIso; }
        public void setRevokedAtIso(String revokedAtIso) { this.revokedAtIso = revokedAtIso; }
    }

    private String correlationId;
    private long crlVersion;
    private Summary summary;
    private List<ItemResult> results = new ArrayList<>();

    public BatchVerifyResponseDTO() {}

    public BatchVerifyResponseDTO(String correlationId, long crlVersion,
                                  Summary summary, List<ItemResult> results) {
        this.correlationId = correlationId;
        this.crlVersion = crlVersion;
        this.summary = summary;
        this.results = results != null ? new ArrayList<>(results) : new ArrayList<>();
    }

    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public long getCrlVersion() { return crlVersion; }
    public void setCrlVersion(long crlVersion) { this.crlVersion = crlVersion; }
    public Summary getSummary() { return summary; }
    public void setSummary(Summary summary) { this.summary = summary; }
    public List<ItemResult> getResults() { return results; }
    public void setResults(List<ItemResult> results) { this.results = results != null ? new ArrayList<>(results) : new ArrayList<>(); }
}
