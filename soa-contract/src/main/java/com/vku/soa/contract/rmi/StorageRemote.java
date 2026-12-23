package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
import com.vku.soa.contract.dto.StorageFileMetaDTO;
import com.vku.soa.contract.dto.StorageResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import java.rmi.RemoteException;

public interface StorageRemote extends PingableServiceRemote, CompensatableRemote {
    String SERVICE_NAME = "service-storage";

    // --- v1 method (compatibility) ---
    StorageResultDTO storeFile(DocumentPayloadDTO payload) throws RemoteException, SagaStepException;

    // --- v2 chunked streaming methods (over existing GZIP Socket) ---
    void beginUpload(String txId, String correlationId, String docId, String fileName,
                     long expectedSize, String expectedSha256Hex)
            throws RemoteException, SagaStepException;

    long uploadChunk(String txId, long offset, byte[] data)
            throws RemoteException, SagaStepException;

    StorageResultDTO finishUpload(String txId, String correlationId)
            throws RemoteException, SagaStepException;

    StorageFileMetaDTO getFileMeta(String docId) throws RemoteException;

    byte[] readChunk(String docId, long offset, int maxLength) throws RemoteException;
}
