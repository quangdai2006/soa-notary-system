package com.vku.soa.contract.dto;

import java.io.Serializable;

public class StorageResultDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String storageNodeId;
    private final String savedPath;
    private final long byteSize;

    public StorageResultDTO(String storageNodeId, String savedPath, long byteSize) {
        this.storageNodeId = storageNodeId;
        this.savedPath = savedPath;
        this.byteSize = byteSize;
    }

    public String getStorageNodeId() { return storageNodeId; }
    public String getSavedPath() { return savedPath; }
    public long getByteSize() { return byteSize; }
}