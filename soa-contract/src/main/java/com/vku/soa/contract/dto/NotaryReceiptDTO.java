package com.vku.soa.contract.dto;

import java.io.Serializable;

public class NotaryReceiptDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String certificateId;
    private final String docId;
    private final String fileName;
    private final String author;
    private final String sha256Hex;
    private final String rsaSignatureBase64;
    private final String timestampIso;
    private final String storageNodeId;

    public NotaryReceiptDTO(String certificateId, String docId, String fileName, String author,
                            String sha256Hex, String rsaSignatureBase64, String timestampIso, String storageNodeId) {
        this.certificateId = certificateId;
        this.docId = docId;
        this.fileName = fileName;
        this.author = author;
        this.sha256Hex = sha256Hex;
        this.rsaSignatureBase64 = rsaSignatureBase64;
        this.timestampIso = timestampIso;
        this.storageNodeId = storageNodeId;
    }

    public String getCertificateId() { return certificateId; }
    public String getDocId() { return docId; }
    public String getFileName() { return fileName; }
    public String getAuthor() { return author; }
    public String getSha256Hex() { return sha256Hex; }
    public String getRsaSignatureBase64() { return rsaSignatureBase64; }
    public String getTimestampIso() { return timestampIso; }
    public String getStorageNodeId() { return storageNodeId; }
}