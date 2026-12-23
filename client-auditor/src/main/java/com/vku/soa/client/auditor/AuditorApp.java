package com.vku.soa.client.auditor;

import com.formdev.flatlaf.FlatLightLaf;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;

import javax.swing.SwingUtilities;

public class AuditorApp {
    public static void main(String[] args) {
        try {
            FlatLightLaf.setup();
        } catch (Throwable ignored) {
        }

        // Phien 1: AUDITOR (chi doc so dang ky, nhat ky nghiep vu, CRL)
        ClientConfig auditorConfig = ClientConfig.load(
                AuditorApp.class,
                "auditor-1",
                "Trần Thanh Quý",
                "aud-1-v2-key"
        );

        // Phien 2: NOTARY_OFFICER (doc lap, chuyen thuc thi thu hoi chung thuc - SoD)
        String notaryClientId = pickOverride("soa.notary.client.id", "SOA_NOTARY_CLIENT_ID", "notary-1");
        String notaryDisplayName = pickOverride("soa.notary.display.name", "SOA_NOTARY_DISPLAY_NAME", "Công chứng viên (notary-1)");
        String notaryApiKey = pickOverride("soa.notary.api.key", "SOA_NOTARY_API_KEY", "notary-1-v2-key");
        ClientConfig notaryConfig = auditorConfig.withIdentity(notaryClientId, notaryDisplayName, notaryApiKey);

        SoaHttpClient auditorClient = new SoaHttpClient(auditorConfig);
        SoaHttpClient notaryOfficerClient = new SoaHttpClient(notaryConfig);
        SwingUtilities.invokeLater(() -> {
            AuditorFrame frame = new AuditorFrame(auditorClient, notaryOfficerClient);
            frame.setVisible(true);
        });
    }

    private static String pickOverride(String sysProp, String envKey, String fallback) {
        String v = System.getProperty(sysProp);
        if (v == null || v.isBlank()) v = System.getenv(envKey);
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }
}