package com.vku.soa.contract.dto;

import java.io.Serializable;

public class LedgerEntryDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String certificateId;
    private String txId;
    private String correlationId;
    private String docId;
    private String fileName;
    private long fileSizeBytes;
    private String author;
    private String ownerClientId;
    private String sha256Hex;
    private String rsaSignatureBase64;
    private String timestampIso;
    private String storageNodeId;
    private CertificateStatus status;
    private String revokedAtIso;
    private String revokedBy;
    private String revocationReason;
    private String signerKeyId;
    private String docCategory = "KHAC";
    private String workflowStatus = "PENDING_REVIEW";
    private String reviewedBy;
    private String reviewedAtIso;
    private String rejectionReason;
    private String decisionRefNo;

    public LedgerEntryDTO() {}

    public LedgerEntryDTO(String certificateId, String txId, String correlationId,
                          String docId, String fileName, long fileSizeBytes,
                          String author, String ownerClientId, String sha256Hex,
                          String rsaSignatureBase64, String timestampIso,
                          String storageNodeId, CertificateStatus status,
                          String revokedAtIso, String revokedBy, String revocationReason) {
        this.certificateId = certificateId;
        this.txId = txId;
        this.correlationId = correlationId;
        this.docId = docId;
        this.fileName = fileName;
        this.fileSizeBytes = fileSizeBytes;
        this.author = author;
        this.ownerClientId = ownerClientId;
        this.sha256Hex = sha256Hex;
        this.rsaSignatureBase64 = rsaSignatureBase64;
        this.timestampIso = timestampIso;
        this.storageNodeId = storageNodeId;
        this.status = status;
        this.revokedAtIso = revokedAtIso;
        this.revokedBy = revokedBy;
        this.revocationReason = revocationReason;
    }

    public NotaryReceiptDTO toNotaryReceiptDTO() {
        return new NotaryReceiptDTO(
                certificateId, docId, fileName, author,
                sha256Hex, rsaSignatureBase64, timestampIso, storageNodeId
        );
    }

    public static String canonicalReceiptPayload(String docId, String sha256Hex,
                                                 String author, String timestampIso) {
        return docId + "|" + sha256Hex + "|" + author + "|" + timestampIso;
    }

    public String getCertificateId() { return certificateId; }
    public void setCertificateId(String certificateId) { this.certificateId = certificateId; }
    public String getTxId() { return txId; }
    public void setTxId(String txId) { this.txId = txId; }
    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public long getFileSizeBytes() { return fileSizeBytes; }
    public void setFileSizeBytes(long fileSizeBytes) { this.fileSizeBytes = fileSizeBytes; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public String getOwnerClientId() { return ownerClientId; }
    public void setOwnerClientId(String ownerClientId) { this.ownerClientId = ownerClientId; }
    public String getSha256Hex() { return sha256Hex; }
    public void setSha256Hex(String sha256Hex) { this.sha256Hex = sha256Hex; }
    public String getRsaSignatureBase64() { return rsaSignatureBase64; }
    public void setRsaSignatureBase64(String rsaSignatureBase64) { this.rsaSignatureBase64 = rsaSignatureBase64; }
    public String getTimestampIso() { return timestampIso; }
    public void setTimestampIso(String timestampIso) { this.timestampIso = timestampIso; }
    public String getStorageNodeId() { return storageNodeId; }
    public void setStorageNodeId(String storageNodeId) { this.storageNodeId = storageNodeId; }
    public CertificateStatus getStatus() { return status; }
    public void setStatus(CertificateStatus status) { this.status = status; }
    public String getRevokedAtIso() { return revokedAtIso; }
    public void setRevokedAtIso(String revokedAtIso) { this.revokedAtIso = revokedAtIso; }
    public String getRevokedBy() { return revokedBy; }
    public void setRevokedBy(String revokedBy) { this.revokedBy = revokedBy; }
    public String getRevocationReason() { return revocationReason; }
    public void setRevocationReason(String revocationReason) { this.revocationReason = revocationReason; }
    public String getSignerKeyId() { return signerKeyId; }
    public void setSignerKeyId(String signerKeyId) { this.signerKeyId = signerKeyId; }
    public String getDocCategory() { return docCategory; }
    public void setDocCategory(String docCategory) { this.docCategory = docCategory; }
    public String getWorkflowStatus() { return workflowStatus; }
    public void setWorkflowStatus(String workflowStatus) { this.workflowStatus = workflowStatus; }
    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }
    public String getReviewedAtIso() { return reviewedAtIso; }
    public void setReviewedAtIso(String reviewedAtIso) { this.reviewedAtIso = reviewedAtIso; }
    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
    public String getDecisionRefNo() { return decisionRefNo; }
    public void setDecisionRefNo(String decisionRefNo) { this.decisionRefNo = decisionRefNo; }
}
