package com.vku.soa.gateway.config;

import com.vku.soa.contract.dto.ClientRole;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class GatewayConfig {
    public record ApiClient(String clientId, ClientRole role, String displayName) {}

    public static final String SERVER_API_VERSION = "2.1";
    public static final int STREAM_CHUNK_BYTES = 512 * 1024; // 512 KiB

    private final long maxFileBytes;
    private final boolean chaosEnabled;
    private final boolean legacyV1Enabled;
    private final Path tempDir;
    private final Path auditLogPath;
    private final Path sagaTraceLogPath;
    private final Map<String, ApiClient> keyHashToClient = new ConcurrentHashMap<>();
    private final Map<String, String> clientDisplayNames = new ConcurrentHashMap<>();

    public GatewayConfig() {
        this.maxFileBytes = readLong("soa.maxFileBytes", "SOA_MAX_FILE_BYTES", 50L * 1024 * 1024);
        this.chaosEnabled = readBool("soa.chaos.enabled", "SOA_CHAOS_ENABLED", false);
        this.legacyV1Enabled = readBool("soa.legacyV1.enabled", "SOA_LEGACY_V1_ENABLED", false);
        this.tempDir = Paths.get(System.getProperty("java.io.tmpdir"), "soa-gateway-uploads");
        this.auditLogPath = Paths.get("logs", "audit.jsonl");
        this.sagaTraceLogPath = Paths.get("logs", "saga-traces.jsonl");

        registerKey(readStr("soa.key.requester", "SOA_KEY_REQUESTER", "req-hoangdesamac-v2-key"),
                "hoangdesamac", ClientRole.REQUESTER,
                readStr("soa.name.requester", "SOA_NAME_REQUESTER", "hoangdesamac"));
        registerKey(readStr("soa.key.verifier", "SOA_KEY_VERIFIER", "vrf-phuc20-v2-key"),
                "Phuc20", ClientRole.VERIFIER,
                readStr("soa.name.verifier", "SOA_NAME_VERIFIER", "Phuc20"));
        registerKey(readStr("soa.key.notary", "SOA_KEY_NOTARY", "notary-1-v2-key"),
                "notary-1", ClientRole.NOTARY_OFFICER,
                readStr("soa.name.notary", "SOA_NAME_NOTARY", "Công chứng viên (notary-1)"));
        registerKey(readStr("soa.key.auditor", "SOA_KEY_AUDITOR", "aud-1-v2-key"),
                "auditor-1", ClientRole.AUDITOR,
                readStr("soa.name.auditor", "SOA_NAME_AUDITOR", "Kiểm toán viên (auditor-1)"));
        registerKey(readStr("soa.key.admin", "SOA_KEY_ADMIN", "adm-1-v2-key"),
                "admin-1", ClientRole.ADMIN,
                readStr("soa.name.admin", "SOA_NAME_ADMIN", "Quản trị hệ thống (admin-1)"));
    }

    public void registerKey(String rawKey, String clientId, ClientRole role) {
        registerKey(rawKey, clientId, role, clientId);
    }

    public void registerKey(String rawKey, String clientId, ClientRole role, String displayName) {
        if (rawKey == null || rawKey.isBlank()) return;
        String safeName = (displayName == null || displayName.isBlank()) ? clientId : displayName.trim();
        keyHashToClient.put(sha256Hex(rawKey.trim()), new ApiClient(clientId, role, safeName));
        if (clientId != null && !clientId.isBlank()) {
            clientDisplayNames.put(clientId, safeName);
        }
    }

    public ApiClient authenticate(String rawApiKey) {
        if (rawApiKey == null || rawApiKey.isBlank()) return null;
        return keyHashToClient.get(sha256Hex(rawApiKey.trim()));
    }

    public String resolveDisplayName(String clientId) {
        if (clientId == null || clientId.isBlank()) return "Không xác định";
        return clientDisplayNames.getOrDefault(clientId, clientId);
    }

    public long getMaxFileBytes() { return maxFileBytes; }
    public boolean isChaosEnabled() { return chaosEnabled; }
    public boolean isLegacyV1Enabled() { return legacyV1Enabled; }
    public Path getTempDir() { return tempDir; }
    public Path getAuditLogPath() { return auditLogPath; }
    public Path getSagaTraceLogPath() { return sagaTraceLogPath; }

    public static String sha256Hex(String input) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) {
            throw new IllegalStateException("Khong the khoi tao SHA-256", e);
        }
    }

    private static String readStr(String prop, String env, String def) {
        String v = System.getProperty(prop);
        if (v == null || v.isBlank()) v = System.getenv(env);
        return (v == null || v.isBlank()) ? def : v.trim();
    }

    private static long readLong(String prop, String env, long def) {
        String v = readStr(prop, env, null);
        if (v == null) return def;
        try {
            long p = Long.parseLong(v);
            return p > 0 ? p : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean readBool(String prop, String env, boolean def) {
        String v = readStr(prop, env, null);
        return v == null ? def : Boolean.parseBoolean(v);
    }
}