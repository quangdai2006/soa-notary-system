package com.vku.soa.contract.dto;

import java.io.Serializable;

public class DocumentPayloadDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String txId;
    private final String correlationId;
    private final String fileName;
    private final String author;
    private final byte[] fileBytes;
    private final String docId;
    private final String sha256Hex;

    public DocumentPayloadDTO(String txId, String correlationId, String fileName,
                              String author, byte[] fileBytes, String docId, String sha256Hex) {
        this.txId = txId;
        this.correlationId = correlationId;
        this.fileName = fileName;
        this.author = author;
        this.fileBytes = fileBytes;
        this.docId = docId;
        this.sha256Hex = sha256Hex;
    }

    public String getTxId() { return txId; }
    public String getCorrelationId() { return correlationId; }
    public String getFileName() { return fileName; }
    public String getAuthor() { return author; }
    public byte[] getFileBytes() { return fileBytes; }
    public String getDocId() { return docId; }
    public String getSha256Hex() { return sha256Hex; }
}