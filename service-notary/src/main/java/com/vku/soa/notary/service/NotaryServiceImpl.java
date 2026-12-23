package com.vku.soa.notary.service;

import com.vku.soa.contract.dto.CertificateStatus;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevocationRecordDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.contract.dto.VerificationStatus;
import com.vku.soa.contract.dto.VerifyResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.NotaryRemote;
import com.vku.soa.contract.transport.CustomRMIClientSocketFactory;
import com.vku.soa.contract.transport.CustomRMIServerSocketFactory;
import com.vku.soa.notary.crypto.RsaCryptoManager;
import com.vku.soa.notary.repository.NotaryRepository;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

public class NotaryServiceImpl extends UnicastRemoteObject implements NotaryRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String nodeId;
    private final RsaCryptoManager cryptoManager;
    private final NotaryRepository repository;

    public NotaryServiceImpl(int port, String nodeId, RsaCryptoManager cryptoManager, NotaryRepository repository)
            throws RemoteException {
        super(
                port,
                new CustomRMIClientSocketFactory(3000, 10000, false),
                new CustomRMIServerSocketFactory(false)
        );
        this.nodeId = nodeId;
        this.cryptoManager = cryptoManager;
        this.repository = repository;
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    @Override
    public boolean compensate(String txId, String correlationId) throws RemoteException {
        if (txId == null || txId.isBlank()) {
            return true;
        }
        try {
            int deleted = repository.deleteByTxId(txId);
            if (deleted > 0) {
                log(String.format("[COMPENSATE-DELETE] cid=%s | tx=%s -> Da xoa %d ban ghi ledger",
                        safe(correlationId), txId, deleted));
            } else {
                log(String.format("[COMPENSATE-NOOP] cid=%s | tx=%s -> Khong co ban ghi can xoa",
                        safe(correlationId), txId));
            }
            return true;
        } catch (Exception e) {
            throw new RemoteException("Loi compensate NotaryService (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public NotaryReceiptDTO signAndRecord(String txId, String correlationId, String docId,
                                          String fileName, String author, String sha256Hex,
                                          String storageNodeId, boolean simulateFailure)
            throws RemoteException, SagaStepException {
        return signAndRecordV2(
                txId, correlationId, docId, fileName, 0L,
                author, "legacy-v1", sha256Hex, storageNodeId, simulateFailure
        ).toNotaryReceiptDTO();
    }

    @Override
    public LedgerEntryDTO signAndRecordV2(String txId, String correlationId, String docId,
                                          String fileName, long fileSizeBytes, String author,
                                          String ownerClientId, String sha256Hex,
                                          String storageNodeId, boolean simulateFailure)
            throws RemoteException, SagaStepException {
        if (simulateFailure) {
            log(String.format("[SIMULATED-FAULT] cid=%s | tx=%s -> Gia lap su co ky so RSA!",
                    safe(correlationId), txId));
            throw new SagaStepException(
                    "NOTARY_SIGNING_FAILED",
                    503,
                    "Notary Service (" + nodeId + ") gap su co gia lap khi ky so RSA-2048"
            );
        }

        if (sha256Hex == null || sha256Hex.isBlank()) {
            throw new SagaStepException("INVALID_HASH", 400, "sha256Hex khong duoc rong");
        }

        String normalizedHash = sha256Hex.trim().toLowerCase(Locale.ROOT);
        String cleanFileName = (fileName == null || fileName.isBlank()) ? "unknown" : fileName;
        String cleanAuthor = (author == null || author.isBlank()) ? "unknown" : author;
        String cleanOwner = (ownerClientId == null || ownerClientId.isBlank()) ? "unknown" : ownerClientId.trim();
        String cleanCid = safe(correlationId);
        String cleanStorage = (storageNodeId == null || storageNodeId.isBlank()) ? "unknown" : storageNodeId;

        try {
            String certId = "CERT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            String timestampIso = Instant.now().toString();
            String signatureBase64 = cryptoManager.signCanonical(docId, normalizedHash, cleanAuthor, timestampIso);

            LedgerEntryDTO entry = new LedgerEntryDTO(
                    certId,
                    txId,
                    cleanCid,
                    docId,
                    cleanFileName,
                    Math.max(0L, fileSizeBytes),
                    cleanAuthor,
                    cleanOwner,
                    normalizedHash,
                    signatureBase64,
                    timestampIso,
                    cleanStorage,
                    CertificateStatus.ACTIVE,
                    null,
                    null,
                    null
            );
            repository.insertEntry(entry);

            log(String.format("[NOTARIZED] cid=%s | tx=%s | certId=%s | docId=%s | owner=%s -> RSA-2048 SIGNED",
                    cleanCid, txId, certId, docId, cleanOwner));
            return entry;
        } catch (SQLException se) {
            if (isUniqueConstraint(se)) {
                String msg = se.getMessage() == null ? "" : se.getMessage();
                if (msg.contains("sha256_hex")) {
                    throw new SagaStepException(
                            "DUPLICATE_DOCUMENT",
                            409,
                            "Tai lieu voi SHA-256 nay da duoc cong chung truoc do"
                    );
                }
                throw new SagaStepException(
                        "DUPLICATE_TRANSACTION",
                        409,
                        "Ma giao dich cong chung da ton tai: " + txId
                );
            }
            throw new RemoteException("Loi luu so cai NotaryService (" + nodeId + "): " + se.getMessage(), se);
        } catch (Exception e) {
            throw new RemoteException("Loi ky so NotaryService (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public NotaryReceiptDTO verifySignature(String sha256Hex, String correlationId) throws RemoteException {
        if (sha256Hex == null || sha256Hex.isBlank()) {
            return null;
        }
        String normalizedHash = sha256Hex.trim().toLowerCase(Locale.ROOT);
        try {
            LedgerEntryDTO entry = repository.findEntryByHash(normalizedHash);
            if (entry == null) {
                log(String.format("[VERIFY-MISS] cid=%s | sha256=%s... -> Khong tim thay chung thu",
                        safe(correlationId), shortHash(normalizedHash)));
                return null;
            }
            boolean valid = cryptoManager.verifyCanonical(
                    entry.getDocId(),
                    entry.getSha256Hex(),
                    entry.getAuthor(),
                    entry.getTimestampIso(),
                    entry.getRsaSignatureBase64()
            );
            if (!valid) {
                log(String.format("[VERIFY-RSA] cid=%s | certId=%s -> signatureValid=false",
                        safe(correlationId), entry.getCertificateId()));
                return null;
            }
            if (entry.getStatus() == CertificateStatus.REVOKED) {
                log(String.format("[VERIFY-REVOKED] cid=%s | certId=%s -> Chung thu da bi thu hoi",
                        safe(correlationId), entry.getCertificateId()));
                return null;
            }
            log(String.format("[VERIFY-RSA] cid=%s | certId=%s -> signatureValid=true",
                    safe(correlationId), entry.getCertificateId()));
            return entry.toNotaryReceiptDTO();
        } catch (Exception e) {
            throw new RemoteException("Loi xac thuc chu ky RSA: " + e.getMessage(), e);
        }
    }

    @Override
    public VerifyResultDTO verifyByHashV2(String sha256Hex, String correlationId, String indexStatus)
            throws RemoteException {
        String cleanCid = safe(correlationId);
        String normalizedHash = sha256Hex == null ? "" : sha256Hex.trim().toLowerCase(Locale.ROOT);
        try {
            NotaryRepository.EntryWithCrl result = repository.findEntryWithCrlByHash(normalizedHash);
            LedgerEntryDTO entry = result.entry();
            long crlVersion = result.crlVersion();

            String resolvedIndex = (indexStatus != null && !indexStatus.isBlank())
                    ? indexStatus
                    : (entry == null ? "NOT_FOUND" : "SKIPPED");

            if (entry == null) {
                log(String.format("[VERIFY-V2-MISS] cid=%s | sha256=%s... | crlV=%d",
                        cleanCid, shortHash(normalizedHash), crlVersion));
                return new VerifyResultDTO(
                        false,
                        VerificationStatus.NOT_FOUND,
                        cleanCid,
                        normalizedHash,
                        resolvedIndex,
                        false,
                        false,
                        crlVersion,
                        null,
                        null,
                        null
                );
            }

            boolean sigValid = cryptoManager.verifyCanonical(
                    entry.getDocId(),
                    entry.getSha256Hex(),
                    entry.getAuthor(),
                    entry.getTimestampIso(),
                    entry.getRsaSignatureBase64()
            );
            boolean isRevoked = entry.getStatus() == CertificateStatus.REVOKED;
            RevocationRecordDTO revRecord = isRevoked
                    ? new RevocationRecordDTO(
                            entry.getCertificateId(),
                            entry.getDocId(),
                            entry.getSha256Hex(),
                            entry.getRevokedAtIso()
                    )
                    : null;

            VerificationStatus status;
            boolean authentic;
            if (entry.getStatus() == CertificateStatus.PENDING_REVIEW) {
                status = VerificationStatus.PENDING_REVIEW;
                authentic = false;
            } else if (entry.getStatus() == CertificateStatus.REJECTED) {
                status = VerificationStatus.REJECTED;
                authentic = false;
            } else if (!sigValid) {
                status = VerificationStatus.INVALID_SIGNATURE;
                authentic = false;
            } else if (isRevoked) {
                status = VerificationStatus.REVOKED;
                authentic = false;
            } else {
                status = VerificationStatus.VALID;
                authentic = true;
            }

            log(String.format("[VERIFY-V2] cid=%s | certId=%s | status=%s | sigValid=%s | revoked=%s | crlV=%d",
                    cleanCid, entry.getCertificateId(), status, sigValid, isRevoked, crlVersion));

            return new VerifyResultDTO(
                    authentic,
                    status,
                    cleanCid,
                    entry.getSha256Hex(),
                    resolvedIndex,
                    sigValid,
                    isRevoked,
                    crlVersion,
                    entry.getDocId(),
                    entry.toNotaryReceiptDTO(),
                    revRecord
            );
        } catch (Exception e) {
            throw new RemoteException("Loi verifyByHashV2: " + e.getMessage(), e);
        }
    }

    @Override
    public PublicKeyInfoDTO getPublicKeyInfo() throws RemoteException {
        return cryptoManager.getPublicKeyInfo();
    }

    @Override
    public PageResponse<LedgerEntryDTO> queryLedger(String status, String ownerClientId,
                                                    String sha256Hex, String fromIso, String toIso,
                                                    int page, int size) throws RemoteException {
        try {
            return repository.queryLedger(status, ownerClientId, sha256Hex, fromIso, toIso, page, size);
        } catch (Exception e) {
            throw new RemoteException("Loi queryLedger: " + e.getMessage(), e);
        }
    }

    @Override
    public LedgerEntryDTO findByCertificateId(String certificateId) throws RemoteException {
        try {
            return repository.findByCertificateId(certificateId);
        } catch (Exception e) {
            throw new RemoteException("Loi findByCertificateId: " + e.getMessage(), e);
        }
    }

    @Override
    public LedgerEntryDTO findByDocId(String docId) throws RemoteException {
        try {
            return repository.findByDocId(docId);
        } catch (Exception e) {
            throw new RemoteException("Loi findByDocId: " + e.getMessage(), e);
        }
    }

    @Override
    public RevokeCertificateResponseDTO revokeCertificate(String certificateId, String revokedBy,
                                                          String reason, String correlationId)
            throws RemoteException {
        try {
            RevokeCertificateResponseDTO resp = repository.revokeByCertificateId(certificateId, revokedBy, reason);
            if (resp == null) {
                log(String.format("[REVOKE-MISS] cid=%s | certId=%s -> Khong tim thay",
                        safe(correlationId), safe(certificateId)));
                return null;
            }
            if (resp.isAlreadyRevoked()) {
                log(String.format("[REVOKE-IDEMPOTENT] cid=%s | certId=%s | crlV=%d -> Da thu hoi truoc do",
                        safe(correlationId), resp.getCertificateId(), resp.getCrlVersion()));
            } else {
                log(String.format("[REVOKED] cid=%s | certId=%s | by=%s | crlV=%d",
                        safe(correlationId), resp.getCertificateId(), resp.getRevokedBy(), resp.getCrlVersion()));
            }
            return resp;
        } catch (Exception e) {
            throw new RemoteException("Loi revokeCertificate: " + e.getMessage(), e);
        }
    }

    @Override
    public SignedCrlSnapshotDTO getCrlSnapshot() throws RemoteException {
        try {
            NotaryRepository.CrlState state = repository.readCrlState();
            String issuedAtIso = Instant.now().toString();
            String keyId = cryptoManager.getKeyId();
            String canonical = SignedCrlSnapshotDTO.buildCanonicalPayload(
                    state.version(), issuedAtIso, keyId, state.entries()
            );
            String sig = cryptoManager.signText(canonical);
            return new SignedCrlSnapshotDTO(state.version(), issuedAtIso, keyId, state.entries(), sig);
        } catch (Exception e) {
            throw new RemoteException("Loi getCrlSnapshot: " + e.getMessage(), e);
        }
    }

    @Override
    public long countRevoked() throws RemoteException {
        try {
            return repository.countRevoked();
        } catch (Exception e) {
            throw new RemoteException("Loi countRevoked: " + e.getMessage(), e);
        }
    }

    private static boolean isUniqueConstraint(SQLException se) {
        String msg = se.getMessage() == null ? "" : se.getMessage().toUpperCase(Locale.ROOT);
        return se.getErrorCode() == 19 || msg.contains("UNIQUE") || msg.contains("CONSTRAINT");
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isEmpty()) {
            return "";
        }
        return hash.length() <= 12 ? hash : hash.substring(0, 12);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "][" + nodeId + "] " + msg);
    }

    @Override
    public boolean approveCertificate(String certificateId, String reviewedBy, String decisionRefNo) throws RemoteException {
        try {
            return repository.approveByCertificateId(certificateId, reviewedBy, decisionRefNo);
        } catch (Exception e) {
            throw new RemoteException("Loi duyet ho so: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean rejectCertificate(String certificateId, String reviewedBy, String rejectionReason, String decisionRefNo) throws RemoteException {
        try {
            return repository.rejectByCertificateId(certificateId, reviewedBy, rejectionReason, decisionRefNo);
        } catch (Exception e) {
            throw new RemoteException("Loi tu choi ho so: " + e.getMessage(), e);
        }
    }
}
