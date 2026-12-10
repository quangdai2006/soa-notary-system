package com.vku.soa.notary.crypto;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

public class RsaCryptoManager {
    private final PrivateKey privateKey;
    private final PublicKey publicKey;

    public RsaCryptoManager(Path keyDir) throws Exception {
        Files.createDirectories(keyDir);
        Path pubPath = keyDir.resolve("notary_public.key");
        Path privPath = keyDir.resolve("notary_private.key");

        if (Files.exists(pubPath) && Files.exists(privPath)) {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            this.publicKey = kf.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pubPath)));
            this.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privPath)));
        } else {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            KeyPair kp = kpg.generateKeyPair();
            this.publicKey = kp.getPublic();
            this.privateKey = kp.getPrivate();
            Files.write(pubPath, publicKey.getEncoded());
            Files.write(privPath, privateKey.getEncoded());
        }
    }

    public String signCanonical(String docId, String sha256Hex, String author, String timestampIso) throws Exception {
        String canonical = docId + "|" + sha256Hex + "|" + author + "|" + timestampIso;
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(privateKey);
        signer.update(canonical.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    public boolean verifyCanonical(String docId, String sha256Hex, String author,
                                   String timestampIso, String signatureBase64) throws Exception {
        String canonical = docId + "|" + sha256Hex + "|" + author + "|" + timestampIso;
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(publicKey);
        verifier.update(canonical.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(Base64.getDecoder().decode(signatureBase64));
    }
}