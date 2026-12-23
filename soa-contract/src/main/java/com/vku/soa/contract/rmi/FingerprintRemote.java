package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
import com.vku.soa.contract.dto.FingerprintResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import java.rmi.RemoteException;

public interface FingerprintRemote extends PingableServiceRemote, CompensatableRemote {
    String SERVICE_NAME = "service-fingerprint";

    // --- v1 methods (compatibility) ---
    FingerprintResultDTO reserveHash(DocumentPayloadDTO payload) throws RemoteException, SagaStepException;
    void commitHash(String txId, String correlationId) throws RemoteException;
    FingerprintResultDTO verifyHash(byte[] fileBytes, String correlationId) throws RemoteException;

    // --- v2 methods (digest-only, zero large byte[] over RMI) ---
    FingerprintResultDTO reserveHashDigest(String txId, String correlationId, String fileName,
                                           String author, String sha256Hex)
            throws RemoteException, SagaStepException;

    FingerprintResultDTO verifyHashDigest(String sha256Hex, String correlationId) throws RemoteException;
}
