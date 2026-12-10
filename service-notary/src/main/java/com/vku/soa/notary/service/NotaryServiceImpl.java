package com.vku.soa.notary.service;

import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.vku.soa.contract.rmi.NotaryRemote;
import com.vku.soa.contract.transport.CustomRMIClientSocketFactory;
import com.vku.soa.contract.transport.CustomRMIServerSocketFactory;
import com.vku.soa.notary.crypto.RsaCryptoManager;
import com.vku.soa.notary.repository.NotaryRepository;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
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
    public NotaryReceiptDTO signAndRecord(String txId, String correlationId, String docId,
                                          String fileName, String author, String sha256Hex,
                                          String storageNodeId, boolean simulateFailure)
            throws RemoteException, SagaStepException {
        if (simulateFailure) {
            log(String.format("[SIMULATED-FAULT] cid=%s | tx=%s -> Gia lap su co ky so RSA!", correlationId, txId));
            throw new SagaStepException(
                    "NOTARY_SIGNING_FAILED",
                    503,
                    "Notary Service (" + nodeId + ") gap su co gia lap khi ky so RSA-2048"
            );
        }

        try {
            String certId = "CERT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            String timestampIso = Instant.now().toString();
            String signatureBase64 = cryptoManager.signCanonical(docId, sha256Hex, author, timestampIso);

            NotaryReceiptDTO receipt = new NotaryReceiptDTO(
                    certId, docId, fileName, author, sha256Hex, signatureBase64, timestampIso, storageNodeId
            );
            repository.insertReceipt(txId, receipt);

            log(String.format("[NOTARIZED] cid=%s | tx=%s | certId=%s | docId=%s -> RSA-2048 SIGNED",
                    correlationId, txId, certId, docId));
            return receipt;
        } catch (Exception e) {
            throw new RemoteException("Loi ky so NotaryService (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public NotaryReceiptDTO verifySignature(String sha256Hex, String correlationId) throws RemoteException {
        try {
            NotaryReceiptDTO receipt = repository.findByHash(sha256Hex);
            if (receipt == null) {
                log(String.format("[VERIFY-MISS] cid=%s | sha256=%s... -> Khong tim thay chung thu",
                        correlationId, sha256Hex.substring(0, 12)));
                return null;
            }
            boolean valid = cryptoManager.verifyCanonical(
                    receipt.getDocId(),
                    receipt.getSha256Hex(),
                    receipt.getAuthor(),
                    receipt.getTimestampIso(),
                    receipt.getRsaSignatureBase64()
            );
            log(String.format("[VERIFY-RSA] cid=%s | certId=%s -> signatureValid=%s",
                    correlationId, receipt.getCertificateId(), valid));
            return valid ? receipt : null;
        } catch (Exception e) {
            throw new RemoteException("Loi xac thuc chu ky RSA: " + e.getMessage(), e);
        }
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "][" + nodeId + "] " + msg);
    }
}