package com.vku.soa.fingerprint.service;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
import com.vku.soa.contract.dto.FingerprintResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.FingerprintRemote;
import com.vku.soa.contract.transport.CustomRMIClientSocketFactory;
import com.vku.soa.contract.transport.CustomRMIServerSocketFactory;
import com.vku.soa.fingerprint.repository.FingerprintRepository;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;

public class FingerprintServiceImpl extends UnicastRemoteObject implements FingerprintRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String nodeId;
    private final FingerprintRepository repository;

    public FingerprintServiceImpl(int port, String nodeId, FingerprintRepository repository) throws RemoteException {
        super(
                port,
                new CustomRMIClientSocketFactory(3000, 10000, false),
                new CustomRMIServerSocketFactory(false)
        );
        this.nodeId = nodeId;
        this.repository = repository;
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    @Override
    public FingerprintResultDTO reserveHash(DocumentPayloadDTO payload) throws RemoteException, SagaStepException {
        try {
            String sha256 = computeSha256Hex(payload.getFileBytes());
            String docId = "DOC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            FingerprintResultDTO res = repository.reserve(
                    payload.getTxId(), docId, sha256, payload.getFileName(), payload.getAuthor()
            );
            log(String.format("[RESERVE] cid=%s | tx=%s | docId=%s | sha256=%s... -> PENDING",
                    payload.getCorrelationId(), payload.getTxId(), docId, sha256.substring(0, 12)));
            return res;
        } catch (SagaStepException sse) {
            log(String.format("[CONFLICT] cid=%s | tx=%s -> %s",
                    payload.getCorrelationId(), payload.getTxId(), sse.getMessage()));
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi xu ly FingerprintService (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public void commitHash(String txId, String correlationId) throws RemoteException {
        try {
            repository.commit(txId);
            log(String.format("[COMMIT] cid=%s | tx=%s -> COMMITTED", correlationId, txId));
        } catch (Exception e) {
            throw new RemoteException("Loi commitHash: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean compensate(String txId, String correlationId) throws RemoteException {
        try {
            boolean removed = repository.compensate(txId);
            log(String.format("[COMPENSATE] cid=%s | tx=%s | deletedPending=%s", correlationId, txId, removed));
            return removed;
        } catch (Exception e) {
            throw new RemoteException("Loi compensate Fingerprint: " + e.getMessage(), e);
        }
    }

    @Override
    public FingerprintResultDTO verifyHash(byte[] fileBytes, String correlationId) throws RemoteException {
        try {
            String sha256 = computeSha256Hex(fileBytes);
            FingerprintResultDTO result = repository.findByHash(sha256);
            log(String.format("[VERIFY] cid=%s | sha256=%s... -> %s",
                    correlationId, sha256.substring(0, 12), result.getStatus()));
            return result;
        } catch (Exception e) {
            throw new RemoteException("Loi verifyHash: " + e.getMessage(), e);
        }
    }

    private String computeSha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashBytes = digest.digest(data);
        return HexFormat.of().formatHex(hashBytes);
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "][" + nodeId + "] " + msg);
    }
}