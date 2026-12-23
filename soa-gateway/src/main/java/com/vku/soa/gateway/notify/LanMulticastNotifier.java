package com.vku.soa.gateway.notify;

import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Phat thong bao ngan qua nhom Multicast lop D (239.1.1.10:9876, TTL=2).
 * Client ngoai LAN (Tailscale/Internet) se fallback sang SSE /api/v2/admin/events.
 */
public final class LanMulticastNotifier {
    public static final String DEFAULT_GROUP = "239.1.1.10";
    public static final int DEFAULT_PORT = 9876;

    private LanMulticastNotifier() {}

    public static void broadcast(String type, String docId, long crlVersion) {
        String safeType = (type == null) ? "EVENT" : type.replace("\"", "");
        String safeDoc = (docId == null) ? "" : docId.replace("\"", "");
        String json = "{\"type\":\"" + safeType + "\",\"docId\":\"" + safeDoc
                + "\",\"crlVersion\":" + crlVersion
                + ",\"ts\":\"" + Instant.now() + "\"}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        try (MulticastSocket ms = new MulticastSocket()) {
            ms.setTimeToLive(2);
            InetAddress group = InetAddress.getByName(DEFAULT_GROUP);
            ms.send(new DatagramPacket(bytes, bytes.length, group, DEFAULT_PORT));
        } catch (Exception ignored) {
            // Khong lam vo luong HTTP/RMI neu moi truong khong ho tro multicast
        }
    }
}