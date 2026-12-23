package com.vku.soa.contract.dto;

import java.io.Serializable;

public class RevokeCertificateResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String certificateId;
    private String docId;
    private CertificateStatus status;
    private String revokedAtIso;
    private String revokedBy;
    private String revocationReason;
    private long crlVersion;
    private boolean alreadyRevoked;

    public RevokeCertificateResponseDTO() {}

    public RevokeCertificateResponseDTO(String certificateId, String docId, CertificateStatus status,
                                        String revokedAtIso, String revokedBy, String revocationReason,
                                        long crlVersion, boolean alreadyRevoked) {
        this.certificateId = certificateId;
        this.docId = docId;
        this.status = status;
        this.revokedAtIso = revokedAtIso;
        this.revokedBy = revokedBy;
        this.revocationReason = revocationReason;
        this.crlVersion = crlVersion;
        this.alreadyRevoked = alreadyRevoked;
    }

    public String getCertificateId() { return certificateId; }
    public void setCertificateId(String certificateId) { this.certificateId = certificateId; }
    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public CertificateStatus getStatus() { return status; }
    public void setStatus(CertificateStatus status) { this.status = status; }
    public String getRevokedAtIso() { return revokedAtIso; }
    public void setRevokedAtIso(String revokedAtIso) { this.revokedAtIso = revokedAtIso; }
    public String getRevokedBy() { return revokedBy; }
    public void setRevokedBy(String revokedBy) { this.revokedBy = revokedBy; }
    public String getRevocationReason() { return revocationReason; }
    public void setRevocationReason(String revocationReason) { this.revocationReason = revocationReason; }
    public long getCrlVersion() { return crlVersion; }
    public void setCrlVersion(long crlVersion) { this.crlVersion = crlVersion; }
    public boolean isAlreadyRevoked() { return alreadyRevoked; }
    public void setAlreadyRevoked(boolean alreadyRevoked) { this.alreadyRevoked = alreadyRevoked; }
}
