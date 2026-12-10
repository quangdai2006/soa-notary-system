package com.vku.soa.storage.service;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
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
            if (payload.getFileBytes() == null || payload.getFileBytes().length == 0) {
                throw new SagaStepException("EMPTY_FILE", 400, "Noi dung tep rong, khong the luu tru");
            }
            StorageResultDTO result = repository.saveFile(
                    payload.getTxId(), payload.getDocId(), payload.getFileName(), payload.getFileBytes()
            );
            log(String.format("[STORE-GZIP] cid=%s | tx=%s | docId=%s | size=%d B -> %s",
                    payload.getCorrelationId(), payload.getTxId(), payload.getDocId(),
                    result.getByteSize(), result.getSavedPath()));
            return result;
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi luu tru tep (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public boolean compensate(String txId, String correlationId) throws RemoteException {
        try {
            boolean deleted = repository.compensate(txId);
            log(String.format("[COMPENSATE] cid=%s | tx=%s | deletedVaultFile=%s", correlationId, txId, deleted));
            return deleted;
        } catch (Exception e) {
            throw new RemoteException("Loi compensate Storage: " + e.getMessage(), e);
        }
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "][" + nodeId + "] " + msg);
    }
}