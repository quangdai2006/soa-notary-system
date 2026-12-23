package com.vku.soa.contract.dto;

import java.io.Serializable;

public class VerifyResultDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private boolean authentic;
    private VerificationStatus verificationStatus;
    private String correlationId;
    private String sha256Hex;
    private String indexStatus;
    private boolean signatureValid;
    private boolean revoked;
    private long crlVersion;
    private String docId;
    private NotaryReceiptDTO receipt;
    private RevocationRecordDTO revocation;

    public VerifyResultDTO() {}

    public VerifyResultDTO(boolean authentic, VerificationStatus verificationStatus,
                           String correlationId, String sha256Hex, String indexStatus,
                           boolean signatureValid, boolean revoked, long crlVersion,
                           String docId, NotaryReceiptDTO receipt, RevocationRecordDTO revocation) {
        this.authentic = authentic;
        this.verificationStatus = verificationStatus;
        this.correlationId = correlationId;
        this.sha256Hex = sha256Hex;
        this.indexStatus = indexStatus;
        this.signatureValid = signatureValid;
        this.revoked = revoked;
        this.crlVersion = crlVersion;
        this.docId = docId;
        this.receipt = receipt;
        this.revocation = revocation;
    }

    public boolean isAuthentic() { return authentic; }
    public void setAuthentic(boolean authentic) { this.authentic = authentic; }
    public VerificationStatus getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(VerificationStatus verificationStatus) { this.verificationStatus = verificationStatus; }
    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public String getSha256Hex() { return sha256Hex; }
    public void setSha256Hex(String sha256Hex) { this.sha256Hex = sha256Hex; }
    public String getIndexStatus() { return indexStatus; }
    public void setIndexStatus(String indexStatus) { this.indexStatus = indexStatus; }
    public boolean isSignatureValid() { return signatureValid; }
    public void setSignatureValid(boolean signatureValid) { this.signatureValid = signatureValid; }
    public boolean isRevoked() { return revoked; }
    public void setRevoked(boolean revoked) { this.revoked = revoked; }
    public long getCrlVersion() { return crlVersion; }
    public void setCrlVersion(long crlVersion) { this.crlVersion = crlVersion; }
    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public NotaryReceiptDTO getReceipt() { return receipt; }
    public void setReceipt(NotaryReceiptDTO receipt) { this.receipt = receipt; }
    public RevocationRecordDTO getRevocation() { return revocation; }
    public void setRevocation(RevocationRecordDTO revocation) { this.revocation = revocation; }
}
