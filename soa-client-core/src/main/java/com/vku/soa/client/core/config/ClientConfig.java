package com.vku.soa.client.core.config;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

public class ClientConfig {
    private final String serverUrl;
    private final String apiKey;
    private final String clientId;
    private final String displayName;
    private final int timeoutMs;
    private final int uploadTimeoutMs;
    private final boolean sseEnabled;
    private final int ssePollIntervalMs;
    private final int sseIdleTimeoutMs;
    private final int sseReconnectBaseMs;
    private final int sseReconnectMaxMs;
    private final Path crlCachePath;
    private final Path publicKeyCachePath;
    private final String loadedFrom;

    private ClientConfig(String serverUrl, String apiKey, String clientId, String displayName,
                         int timeoutMs, int uploadTimeoutMs, boolean sseEnabled,
                         int ssePollIntervalMs, int sseIdleTimeoutMs,
                         int sseReconnectBaseMs, int sseReconnectMaxMs,
                         Path crlCachePath, Path publicKeyCachePath, String loadedFrom) {
        this.serverUrl = serverUrl;
        this.apiKey = apiKey;
        this.clientId = clientId;
        this.displayName = displayName;
        this.timeoutMs = timeoutMs;
        this.uploadTimeoutMs = uploadTimeoutMs;
        this.sseEnabled = sseEnabled;
        this.ssePollIntervalMs = ssePollIntervalMs;
        this.sseIdleTimeoutMs = sseIdleTimeoutMs;
        this.sseReconnectBaseMs = sseReconnectBaseMs;
        this.sseReconnectMaxMs = sseReconnectMaxMs;
        this.crlCachePath = crlCachePath;
        this.publicKeyCachePath = publicKeyCachePath;
        this.loadedFrom = loadedFrom;
    }

    public static ClientConfig load(Class<?> anchorClass, String defaultClientId,
                                    String defaultDisplayName, String defaultApiKey) {
        Properties props = new Properties();
        Path configFile = locateConfigFile(anchorClass);
        Path baseDir = Paths.get("").toAbsolutePath().normalize();
        String loadedFrom = "defaults (khong tim thay client.properties)";

        if (configFile != null && Files.isRegularFile(configFile)) {
            try (InputStreamReader reader = new InputStreamReader(
                    Files.newInputStream(configFile), StandardCharsets.UTF_8)) {
                props.load(reader);
                Path abs = configFile.toAbsolutePath().normalize();
                baseDir = abs.getParent() != null ? abs.getParent() : baseDir;
                loadedFrom = abs.toString();
            } catch (IOException e) {
                loadedFrom = "error loading " + configFile + ": " + e.getMessage();
            }
        }

        String rawUrl = pick(props, "server.url", "soa.client.server.url",
                "SOA_CLIENT_SERVER_URL", "http://127.0.0.1:8080/api/v2");
        String apiKey = pick(props, "api.key", "soa.client.api.key",
                "SOA_CLIENT_API_KEY", defaultApiKey);
        String clientId = pick(props, "client.id", "soa.client.id",
                "SOA_CLIENT_ID", defaultClientId);
        String displayName = pick(props, "display.name", "soa.client.display.name",
                "SOA_CLIENT_DISPLAY_NAME", defaultDisplayName);
        if (displayName == null || displayName.isBlank()) {
            displayName = clientId;
        }

        int timeoutMs = parseInt(props, "timeout.ms", 15_000, 1_000);
        int uploadTimeoutMs = parseInt(props, "upload.timeout.ms", 180_000, 5_000);
        boolean sseEnabled = parseBool(props, "sse.enabled", true);
        int ssePollIntervalMs = parseInt(props, "sse.poll.interval.ms", 3_000, 500);
        int sseIdleTimeoutMs = parseInt(props, "sse.idle.timeout.ms", 25_000, 5_000);
        int sseReconnectBaseMs = parseInt(props, "sse.reconnect.base.ms", 1_500, 300);
        int sseReconnectMaxMs = parseInt(props, "sse.reconnect.max.ms", 15_000, sseReconnectBaseMs);

        Path crlCache = resolvePath(baseDir, props.getProperty("crl.cache.path"), "cache/crl-snapshot.json");
        Path pubKeyCache = resolvePath(baseDir, props.getProperty("public.key.cache.path"), "cache/server-public-key.json");

        return new ClientConfig(
                normalizeApiBaseUrl(rawUrl), apiKey, clientId, displayName,
                timeoutMs, uploadTimeoutMs, sseEnabled,
                ssePollIntervalMs, sseIdleTimeoutMs, sseReconnectBaseMs, sseReconnectMaxMs,
                crlCache, pubKeyCache, loadedFrom
        );
    }

    private static Path locateConfigFile(Class<?> anchorClass) {
        String explicit = System.getProperty("soa.client.config");
        if (explicit != null && !explicit.isBlank()) {
            return Paths.get(explicit.trim());
        }
        Path cwd = Paths.get("client.properties");
        if (Files.isRegularFile(cwd)) {
            return cwd;
        }
        if (anchorClass != null) {
            try {
                URI location = anchorClass.getProtectionDomain().getCodeSource().getLocation().toURI();
                Path locPath = Paths.get(location);
                Path jarDir = Files.isDirectory(locPath) ? locPath : locPath.getParent();
                if (jarDir != null) {
                    Path nextToJar = jarDir.resolve("client.properties");
                    if (Files.isRegularFile(nextToJar)) {
                        return nextToJar;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static String normalizeApiBaseUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return "http://127.0.0.1:8080/api/v2";
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.endsWith("/api/v2") ? trimmed : trimmed + "/api/v2";
    }

    private static Path resolvePath(Path baseDir, String raw, String def) {
        String value = (raw == null || raw.isBlank()) ? def : raw.trim();
        Path p = Paths.get(value);
        return p.isAbsolute() ? p : baseDir.resolve(p).normalize();
    }

    private static String pick(Properties props, String propKey, String sysProp,
                               String envKey, String fallback) {
        String v = System.getProperty(sysProp);
        if (v == null || v.isBlank()) v = System.getenv(envKey);
        if (v == null || v.isBlank()) v = props.getProperty(propKey);
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }

    private static int parseInt(Properties props, String key, int def, int min) {
        String v = props.getProperty(key);
        if (v == null || v.isBlank()) return def;
        try {
            return Math.max(Integer.parseInt(v.trim()), min);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean parseBool(Properties props, String key, boolean def) {
        String v = props.getProperty(key);
        return (v == null || v.isBlank()) ? def : Boolean.parseBoolean(v.trim());
    }

    public ClientConfig withIdentity(String newClientId, String newDisplayName, String newApiKey) {
        String id = (newClientId == null || newClientId.isBlank()) ? this.clientId : newClientId.trim();
        String name = (newDisplayName == null || newDisplayName.isBlank()) ? id : newDisplayName.trim();
        String key = (newApiKey == null || newApiKey.isBlank()) ? this.apiKey : newApiKey.trim();
        return new ClientConfig(
                this.serverUrl, key, id, name,
                this.timeoutMs, this.uploadTimeoutMs, this.sseEnabled,
                this.ssePollIntervalMs, this.sseIdleTimeoutMs,
                this.sseReconnectBaseMs, this.sseReconnectMaxMs,
                this.crlCachePath, this.publicKeyCachePath, this.loadedFrom
        );
    }

    public String getServerUrl() { return serverUrl; }
    public String getApiKey() { return apiKey; }
    public String getClientId() { return clientId; }
    public String getDisplayName() { return displayName; }
    public int getTimeoutMs() { return timeoutMs; }
    public int getUploadTimeoutMs() { return uploadTimeoutMs; }
    public boolean isSseEnabled() { return sseEnabled; }
    public int getSsePollIntervalMs() { return ssePollIntervalMs; }
    public int getSseIdleTimeoutMs() { return sseIdleTimeoutMs; }
    public int getSseReconnectBaseMs() { return sseReconnectBaseMs; }
    public int getSseReconnectMaxMs() { return sseReconnectMaxMs; }
    public Path getCrlCachePath() { return crlCachePath; }
    public Path getPublicKeyCachePath() { return publicKeyCachePath; }
    public String getLoadedFrom() { return loadedFrom; }
}