package com.vku.soa.contract.dto;

import java.io.Serializable;

public class FingerprintResultDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String docId;
    private final String sha256Hex;
    private final String status;

    public FingerprintResultDTO(String docId, String sha256Hex, String status) {
        this.docId = docId;
        this.sha256Hex = sha256Hex;
        this.status = status;
    }

    public String getDocId() { return docId; }
    public String getSha256Hex() { return sha256Hex; }
    public String getStatus() { return status; }
}