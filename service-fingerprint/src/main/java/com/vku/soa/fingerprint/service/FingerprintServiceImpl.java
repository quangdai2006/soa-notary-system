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
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public class FingerprintServiceImpl extends UnicastRemoteObject implements FingerprintRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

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
        if (payload == null || payload.getFileBytes() == null) {
            throw new SagaStepException("EMPTY_FILE", 400, "Noi dung tep khong duoc null");
        }
        try {
            String sha256 = computeSha256Hex(payload.getFileBytes());
            return reserveHashDigest(
                    payload.getTxId(),
                    payload.getCorrelationId(),
                    payload.getFileName(),
                    payload.getAuthor(),
                    sha256
            );
        } catch (SagaStepException sse) {
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi xu ly FingerprintService (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public FingerprintResultDTO reserveHashDigest(String txId, String correlationId, String fileName,
                                                    String author, String sha256Hex)
            throws RemoteException, SagaStepException {
        if (txId == null || txId.isBlank()) {
            throw new SagaStepException("INVALID_TX_ID", 400, "txId khong duoc rong");
        }
        String normalized = normalizeHash(sha256Hex);
        if (!SHA256_PATTERN.matcher(normalized).matches()) {
            throw new SagaStepException("INVALID_HASH", 400, "sha256Hex phai gom dung 64 ky tu hex");
        }

        String cleanFileName = (fileName == null || fileName.isBlank()) ? "unknown" : fileName;
        String cleanAuthor = (author == null || author.isBlank()) ? "Anonymous" : author;
        String cleanCid = safe(correlationId);

        try {
            String docId = "DOC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            FingerprintResultDTO res = repository.reserve(txId.trim(), docId, normalized, cleanFileName, cleanAuthor);
            log(String.format("[RESERVE] cid=%s | tx=%s | docId=%s | sha256=%s... -> PENDING",
                    cleanCid, txId, docId, shortHash(normalized)));
            return res;
        } catch (SagaStepException sse) {
            log(String.format("[CONFLICT] cid=%s | tx=%s -> %s", cleanCid, txId, sse.getMessage()));
            throw sse;
        } catch (Exception e) {
            throw new RemoteException("Loi xu ly FingerprintService (" + nodeId + "): " + e.getMessage(), e);
        }
    }

    @Override
    public void commitHash(String txId, String correlationId) throws RemoteException {
        try {
            repository.commit(txId);
            log(String.format("[COMMIT] cid=%s | tx=%s -> COMMITTED", safe(correlationId), safe(txId)));
        } catch (Exception e) {
            throw new RemoteException("Loi commitHash: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean compensate(String txId, String correlationId) throws RemoteException {
        try {
            boolean removed = repository.compensate(txId);
            log(String.format("[COMPENSATE] cid=%s | tx=%s | deletedPending=%s",
                    safe(correlationId), safe(txId), removed));
            return removed;
        } catch (Exception e) {
            throw new RemoteException("Loi compensate Fingerprint: " + e.getMessage(), e);
        }
    }

    @Override
    public FingerprintResultDTO verifyHash(byte[] fileBytes, String correlationId) throws RemoteException {
        if (fileBytes == null) {
            return new FingerprintResultDTO(null, "", "NOT_FOUND");
        }
        try {
            String sha256 = computeSha256Hex(fileBytes);
            return verifyHashDigest(sha256, correlationId);
        } catch (Exception e) {
            throw new RemoteException("Loi verifyHash: " + e.getMessage(), e);
        }
    }

    @Override
    public FingerprintResultDTO verifyHashDigest(String sha256Hex, String correlationId) throws RemoteException {
        try {
            String normalized = normalizeHash(sha256Hex);
            FingerprintResultDTO result = repository.findByHash(normalized);
            log(String.format("[VERIFY] cid=%s | sha256=%s... -> %s",
                    safe(correlationId), shortHash(normalized), result.getStatus()));
            return result;
        } catch (Exception e) {
            throw new RemoteException("Loi verifyHashDigest: " + e.getMessage(), e);
        }
    }

    private String computeSha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashBytes = digest.digest(data);
        return HexFormat.of().formatHex(hashBytes);
    }

    private static String normalizeHash(String sha256Hex) {
        return sha256Hex == null ? "" : sha256Hex.trim().toLowerCase(Locale.ROOT);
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
}
