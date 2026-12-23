package com.vku.soa.storage.service;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
import com.vku.soa.contract.dto.StorageFileMetaDTO;
import com.vku.soa.contract.dto.StorageResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.StorageRemote;
import com.vku.soa.contract.transport.CustomRMIClientSocketFactory;
import com.vku.soa.contract.transport.CustomRMIServerSocketFactory;
import com.vku.soa.storage.repository.StorageRepository;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class StorageServiceImpl extends UnicastRemoteObject implements StorageRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String nodeId;
    private final StorageRepository repository;

    public StorageServiceImpl(int port, String nodeId, StorageRepository repository) throws RemoteException {
        super(
                port,
                new CustomRMIClientSocketFactory(3000, 15000, true),
                new CustomRMIServerSocketFactory(true)
        );
        this.nodeId = nodeId;
        this.repository = repository;
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    @Override
    public StorageResultDTO storeFile(DocumentPayloadDTO payload) throws RemoteException, SagaStepException {
        try {
            if (payload == null || payload.getFileBytes() == null || payload.getFileBytes().length == 0) {
                throw new SagaStepException("EMPTY_FILE", 400, "Noi dung tep rong, khong the luu tru");
            }
            StorageResultDTO result = repository.saveFile(
                    payload.getTxId(), payload.getDocId(), payload.getFileName(), payload.getFileBytes()
            );
            log(String.format("[STORE-GZIP] cid=%s | tx=%s | docId=%s | size=%d B -> %s",
                    safe(payload.getCorrelationId()), safe(payload.getTxId()), safe(payload.getDocId()),
                    result.getByteSize(), result.getSavedPath()));
            return result;
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi luu tru tep (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public void beginUpload(String txId, String correlationId, String docId, String fileName,
                            long expectedSize, String expectedSha256Hex)
            throws RemoteException, SagaStepException {
        try {
            repository.beginUpload(txId, correlationId, docId, fileName, expectedSize, expectedSha256Hex);
            log(String.format("[UPLOAD-BEGIN] cid=%s | tx=%s | docId=%s | expected=%d B",
                    safe(correlationId), safe(txId), safe(docId), expectedSize));
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi beginUpload (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public long uploadChunk(String txId, long offset, byte[] data)
            throws RemoteException, SagaStepException {
        try {
            return repository.uploadChunk(txId, offset, data);
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi uploadChunk (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public StorageResultDTO finishUpload(String txId, String correlationId)
            throws RemoteException, SagaStepException {
        try {
            StorageResultDTO result = repository.finishUpload(txId, correlationId);
            log(String.format("[UPLOAD-COMMIT-GZIP] cid=%s | tx=%s | size=%d B -> %s",
                    safe(correlationId), safe(txId), result.getByteSize(), result.getSavedPath()));
            return result;
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi finishUpload (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public StorageFileMetaDTO getFileMeta(String docId) throws RemoteException {
        try {
            return repository.getFileMeta(docId);
        } catch (Exception e) {
            throw new RemoteException("Loi getFileMeta (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public byte[] readChunk(String docId, long offset, int maxLength) throws RemoteException {
        try {
            return repository.readChunk(docId, offset, maxLength);
        } catch (Exception e) {
            throw new RemoteException("Loi readChunk (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public boolean compensate(String txId, String correlationId) throws RemoteException {
        try {
            boolean deleted = repository.compensate(txId);
            log(String.format("[COMPENSATE] cid=%s | tx=%s | cleaned=%s",
                    safe(correlationId), safe(txId), deleted));
            return deleted;
        } catch (Exception e) {
            throw new RemoteException("Loi compensate Storage: " + e.getMessage(), e);
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "][" + nodeId + "] " + msg);
    }
}
