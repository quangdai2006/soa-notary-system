package com.vku.soa.gateway.share;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ShareTokenStore {
    public record ShareTokenEntry(
            String tokenHash,
            String docId,
            String ownerClientId,
            String createdAtIso,
            Instant expiresAt
    ) {
        public boolean isExpired(Instant now) {
            return now.isAfter(expiresAt);
        }
    }

    public record IssuedShareToken(
            String shareCode,
            String docId,
            String ownerClientId,
            String createdAtIso,
            String expiresAtIso,
            long ttlSeconds
    ) {}

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RNG = new SecureRandom();
    private final Map<String, ShareTokenEntry> byHash = new ConcurrentHashMap<>();

    public IssuedShareToken issue(String docId, String ownerClientId, long ttlSeconds) {
        long safeTtl = Math.max(60L, Math.min(ttlSeconds, 86_400L)); // 1 phut -> 24 gio
        String code = generateCode();
        String hash = sha256Hex(code);
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(safeTtl);
        byHash.put(hash, new ShareTokenEntry(hash, docId, ownerClientId, now.toString(), exp));
        purgeExpired(now);
        return new IssuedShareToken(code, docId, ownerClientId, now.toString(), exp.toString(), safeTtl);
    }

    public ShareTokenEntry resolveValid(String shareCode) {
        if (shareCode == null || shareCode.isBlank()) {
            return null;
        }
        String hash = sha256Hex(shareCode.trim().toUpperCase());
        ShareTokenEntry entry = byHash.get(hash);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(Instant.now())) {
            byHash.remove(hash);
            return null;
        }
        return entry;
    }

    private void purgeExpired(Instant now) {
        byHash.entrySet().removeIf(e -> e.getValue().isExpired(now));
    }

    private static String generateCode() {
        StringBuilder sb = new StringBuilder(14);
        sb.append("SH-");
        for (int i = 0; i < 4; i++) sb.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
        sb.append("-");
        for (int i = 0; i < 4; i++) sb.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(dig);
        } catch (Exception e) {
            throw new IllegalStateException("Khong the bam SHA-256 cho share token", e);
        }
    }
}
