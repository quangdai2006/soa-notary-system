package com.vku.soa.client.core.util;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FormatUtils {
    private static final Pattern FILENAME_STAR = Pattern.compile("filename\\*\\s*=\\s*UTF-8''([^;]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FILENAME_QUOTED = Pattern.compile("filename\\s*=\\s*\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    private FormatUtils() {}

    public static String formatBytes(long bytes) {
        if (bytes < 0) return "N/A";
        if (bytes < 1024) return bytes + " B";
        double kib = bytes / 1024.0;
        if (kib < 1024) return String.format(Locale.US, "%.1f KiB", kib);
        double mib = kib / 1024.0;
        if (mib < 1024) return String.format(Locale.US, "%.2f MiB", mib);
        return String.format(Locale.US, "%.2f GiB", mib / 1024.0);
    }

    public static String shortHash(String hex) {
        if (hex == null || hex.isBlank()) return "";
        return hex.length() <= 16 ? hex : hex.substring(0, 12) + "...";
    }

    public static String safe(String value) {
        return value == null ? "" : value;
    }

    public static String extractFileNameFromContentDisposition(String header, String fallback) {
        if (header != null && !header.isBlank()) {
            Matcher star = FILENAME_STAR.matcher(header);
            if (star.find()) {
                try {
                    return sanitizeLocalFileName(URLDecoder.decode(star.group(1).trim(), StandardCharsets.UTF_8), fallback);
                } catch (Exception ignored) {
                }
            }
            Matcher quoted = FILENAME_QUOTED.matcher(header);
            if (quoted.find()) {
                return sanitizeLocalFileName(quoted.group(1).trim(), fallback);
            }
        }
        return sanitizeLocalFileName(fallback, "document.bin");
    }

    public static String sanitizeLocalFileName(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String base = raw.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.replaceAll("[<>:\"/\\\\|?*\\x00-\\x1F]", "_").trim();
        if (base.isEmpty() || ".".equals(base) || "..".equals(base)) {
            return fallback;
        }
        return base;
    }
}