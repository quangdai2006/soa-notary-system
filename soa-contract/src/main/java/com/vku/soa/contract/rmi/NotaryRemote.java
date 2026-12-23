package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.contract.dto.VerifyResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import java.rmi.RemoteException;

public interface NotaryRemote extends PingableServiceRemote, CompensatableRemote {
    String SERVICE_NAME = "service-notary";

    // --- v1 methods (compatibility) ---
    NotaryReceiptDTO signAndRecord(String txId, String correlationId, String docId,
                                   String fileName, String author, String sha256Hex,
                                   String storageNodeId, boolean simulateFailure)
            throws RemoteException, SagaStepException;

    NotaryReceiptDTO verifySignature(String sha256Hex, String correlationId) throws RemoteException;

    // --- v2 methods ---
    PublicKeyInfoDTO getPublicKeyInfo() throws RemoteException;

    LedgerEntryDTO signAndRecordV2(String txId, String correlationId, String docId,
                                   String fileName, long fileSizeBytes, String author,
                                   String ownerClientId, String sha256Hex,
                                   String storageNodeId, boolean simulateFailure)
            throws RemoteException, SagaStepException;

    VerifyResultDTO verifyByHashV2(String sha256Hex, String correlationId, String indexStatus)
            throws RemoteException;

    PageResponse<LedgerEntryDTO> queryLedger(String status, String ownerClientId,
                                             String sha256Hex, String fromIso, String toIso,
                                             int page, int size)
            throws RemoteException;

    LedgerEntryDTO findByCertificateId(String certificateId) throws RemoteException;

    LedgerEntryDTO findByDocId(String docId) throws RemoteException;

    RevokeCertificateResponseDTO revokeCertificate(String certificateId, String revokedBy,
                                                   String reason, String correlationId)
            throws RemoteException;

    SignedCrlSnapshotDTO getCrlSnapshot() throws RemoteException;

    long countRevoked() throws RemoteException;

    boolean approveCertificate(String certificateId, String reviewedBy, String decisionRefNo) throws RemoteException;

    boolean rejectCertificate(String certificateId, String reviewedBy, String rejectionReason, String decisionRefNo) throws RemoteException;
}

