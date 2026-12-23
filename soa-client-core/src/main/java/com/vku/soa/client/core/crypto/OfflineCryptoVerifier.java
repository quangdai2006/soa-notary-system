package com.vku.soa.client.core.crypto;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vku.soa.client.core.http.ProgressListener;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevocationRecordDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.contract.dto.VerificationStatus;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

public final class OfflineCryptoVerifier {
    private static final int HASH_BUFFER_BYTES = 64 * 1024;
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public record OfflineVerifyReport(
            VerificationStatus status,
            boolean hashMatched,
            boolean receiptSignatureValid,
            boolean crlAvailable,
            boolean crlSignatureValid,
            boolean revoked,
            String computedSha256,
            Long crlVersion,
            String crlIssuedAtIso,
            String revokedAtIso,
            String message
    ) {}

    private OfflineCryptoVerifier() {}

    public static String sha256Hex(Path file, ProgressListener listener) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long total = Files.size(file);
            long read = 0;
            long lastReported = -1;
            byte[] buf = new byte[HASH_BUFFER_BYTES];
            try (InputStream in = Files.newInputStream(file)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    md.update(buf, 0, n);
                    read += n;
                    if (listener != null && (lastReported < 0 || read - lastReported >= HASH_BUFFER_BYTES)) {
                        lastReported = read;
                        listener.onProgress(read, total);
                    }
                }
            }
            if (listener != null) {
                listener.onProgress(read, total);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Khong the tinh SHA-256", e);
        }
    }

    public static PublicKey parsePublicKey(PublicKeyInfoDTO info) {
        if (info == null) {
            throw new IllegalArgumentException("PublicKeyInfoDTO bi null");
        }
        String b64 = info.getPublicKeyBase64();
        if ((b64 == null || b64.isBlank()) && info.getPublicKeyPem() != null) {
            b64 = info.getPublicKeyPem()
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
        }
        if (b64 == null || b64.isBlank()) {
            throw new IllegalArgumentException("Thieu publicKeyBase64 / publicKeyPem");
        }
        try {
            byte[] der = Base64.getMimeDecoder().decode(b64.trim());
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalArgumentException("Public key RSA khong hop le: " + e.getMessage(), e);
        }
    }

    public static boolean verifySignatureBase64(PublicKey publicKey,
                                                String canonicalPayload,
                                                String signatureBase64) {
        if (publicKey == null || canonicalPayload == null || signatureBase64 == null || signatureBase64.isBlank()) {
            return false;
        }
        try {
            byte[] sigBytes = Base64.getMimeDecoder().decode(signatureBase64.trim());
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(publicKey);
            sig.update(canonicalPayload.getBytes(StandardCharsets.UTF_8));
            return sig.verify(sigBytes);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean verifyReceipt(PublicKey publicKey, NotaryReceiptDTO receipt) {
        if (publicKey == null || receipt == null) {
            return false;
        }
        String canonical = LedgerEntryDTO.canonicalReceiptPayload(
                receipt.getDocId(),
                receipt.getSha256Hex(),
                receipt.getAuthor(),
                receipt.getTimestampIso()
        );
        return verifySignatureBase64(publicKey, canonical, receipt.getRsaSignatureBase64());
    }

    public static boolean verifyCrlSnapshot(PublicKeyInfoDTO pubInfo, SignedCrlSnapshotDTO snapshot) {
        if (pubInfo == null || snapshot == null) {
            return false;
        }
        if (pubInfo.getKeyId() != null && !pubInfo.getKeyId().isBlank()
                && snapshot.getKeyId() != null && !snapshot.getKeyId().isBlank()
                && !pubInfo.getKeyId().equals(snapshot.getKeyId())) {
            return false;
        }
        PublicKey publicKey = parsePublicKey(pubInfo);
        return verifySignatureBase64(publicKey, snapshot.toCanonicalPayload(), snapshot.getSignatureBase64());
    }

    public static OfflineVerifyReport verifyFileOffline(Path file,
                                                        NotaryReceiptDTO receipt,
                                                        PublicKeyInfoDTO pubInfo,
                                                        SignedCrlSnapshotDTO crl,
                                                        ProgressListener listener) throws IOException {
        String computedHex = sha256Hex(file, listener).toLowerCase(Locale.ROOT);
        String expectedHex = receipt.getSha256Hex() == null
                ? "" : receipt.getSha256Hex().toLowerCase(Locale.ROOT);
        boolean hashMatched = !expectedHex.isEmpty() && computedHex.equals(expectedHex);

        PublicKey pubKey = parsePublicKey(pubInfo);
        boolean receiptSigValid = verifyReceipt(pubKey, receipt);

        boolean crlAvailable = crl != null;
        boolean crlSigValid = crlAvailable && verifyCrlSnapshot(pubInfo, crl);
        Long crlVersion = crlAvailable ? crl.getVersion() : null;
        String crlIssuedAt = crlAvailable ? crl.getIssuedAtIso() : null;

        RevocationRecordDTO matchedRevocation = null;
        if (crlAvailable && crlSigValid && crl.getEntries() != null) {
            for (RevocationRecordDTO entry : crl.getEntries()) {
                boolean certMatch = receipt.getCertificateId() != null
                        && receipt.getCertificateId().equals(entry.getCertificateId());
                boolean hashMatch = entry.getSha256Hex() != null
                        && entry.getSha256Hex().equalsIgnoreCase(expectedHex);
                if (certMatch || hashMatch) {
                    matchedRevocation = entry;
                    break;
                }
            }
        }

        if (!hashMatched) {
            return new OfflineVerifyReport(
                    VerificationStatus.INVALID_SIGNATURE, false, receiptSigValid,
                    crlAvailable, crlSigValid, matchedRevocation != null,
                    computedHex, crlVersion, crlIssuedAt,
                    matchedRevocation != null ? matchedRevocation.getRevokedAtIso() : null,
                    "File da bi thay doi: SHA-256 khong khop bien lai."
            );
        }
        if (!receiptSigValid) {
            return new OfflineVerifyReport(
                    VerificationStatus.INVALID_SIGNATURE, true, false,
                    crlAvailable, crlSigValid, matchedRevocation != null,
                    computedHex, crlVersion, crlIssuedAt,
                    matchedRevocation != null ? matchedRevocation.getRevokedAtIso() : null,
                    "Chu ky RSA-2048 tren bien lai KHONG hop le."
            );
        }
        if (!crlAvailable) {
            return new OfflineVerifyReport(
                    VerificationStatus.VALID, true, true,
                    false, false, false,
                    computedHex, null, null, null,
                    "File va chu ky hop le (CHUA co cache CRL de kiem tra thu hoi)."
            );
        }
        if (!crlSigValid) {
            return new OfflineVerifyReport(
                    VerificationStatus.INVALID_SIGNATURE, true, true,
                    true, false, false,
                    computedHex, crlVersion, crlIssuedAt, null,
                    "CANH BAO: Chu ky so cua cache CRL khong hop le (nghi bi sua doi)."
            );
        }
        if (matchedRevocation != null) {
            return new OfflineVerifyReport(
                    VerificationStatus.REVOKED, true, true,
                    true, true, true,
                    computedHex, crlVersion, crlIssuedAt, matchedRevocation.getRevokedAtIso(),
                    "Chung thu DA BI THU HOI theo CRL v" + crlVersion + " (phat hanh: " + crlIssuedAt + ")."
            );
        }
        return new OfflineVerifyReport(
                VerificationStatus.VALID, true, true,
                true, true, false,
                computedHex, crlVersion, crlIssuedAt, null,
                "HOP LE OFFLINE theo CRL v" + crlVersion + " (phat hanh: " + crlIssuedAt + ")."
        );
    }

    public static void savePublicKeyCache(Path path, PublicKeyInfoDTO info) throws IOException {
        saveJsonAtomic(path, info);
    }

    public static PublicKeyInfoDTO loadPublicKeyCache(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) return null;
        return GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), PublicKeyInfoDTO.class);
    }

    public static void saveCrlCache(Path path, SignedCrlSnapshotDTO snapshot) throws IOException {
        saveJsonAtomic(path, snapshot);
    }

    public static SignedCrlSnapshotDTO loadCrlCache(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) return null;
        return GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), SignedCrlSnapshotDTO.class);
    }

    public static NotaryReceiptDTO loadReceiptFile(Path path) throws IOException {
        return GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), NotaryReceiptDTO.class);
    }

    public static void saveReceiptFile(Path path, NotaryReceiptDTO receipt) throws IOException {
        saveJsonAtomic(path, receipt);
    }

    private static void saveJsonAtomic(Path path, Object value) throws IOException {
        Path parent = path.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = path.resolveSibling(path.getFileName().toString() + ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(value), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}