package com.vku.soa.contract.dto;

import java.io.Serializable;

public class RevocationRecordDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String certificateId;
    private String docId;
    private String sha256Hex;
    private String revokedAtIso;

    public RevocationRecordDTO() {}

    public RevocationRecordDTO(String certificateId, String docId,
                               String sha256Hex, String revokedAtIso) {
        this.certificateId = certificateId;
        this.docId = docId;
        this.sha256Hex = sha256Hex;
        this.revokedAtIso = revokedAtIso;
    }

    public String getCertificateId() { return certificateId; }
    public void setCertificateId(String certificateId) { this.certificateId = certificateId; }
    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public String getSha256Hex() { return sha256Hex; }
    public void setSha256Hex(String sha256Hex) { this.sha256Hex = sha256Hex; }
    public String getRevokedAtIso() { return revokedAtIso; }
    public void setRevokedAtIso(String revokedAtIso) { this.revokedAtIso = revokedAtIso; }
}
