package com.vku.soa.contract.dto;

import java.io.Serializable;

public class StorageFileMetaDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String docId;
    private String fileName;
    private long byteSize;
    private String storageNodeId;

    public StorageFileMetaDTO() {}

    public StorageFileMetaDTO(String docId, String fileName, long byteSize, String storageNodeId) {
        this.docId = docId;
        this.fileName = fileName;
        this.byteSize = byteSize;
        this.storageNodeId = storageNodeId;
    }

    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public long getByteSize() { return byteSize; }
    public void setByteSize(long byteSize) { this.byteSize = byteSize; }
    public String getStorageNodeId() { return storageNodeId; }
    public void setStorageNodeId(String storageNodeId) { this.storageNodeId = storageNodeId; }
}
