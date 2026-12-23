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
        ClientConfig config = ClientConfig.load(
                AuditorApp.class,
                "auditor-1",
                "Trần Thanh Quý",
                "aud-1-v2-key"
        );
        SoaHttpClient apiClient = new SoaHttpClient(config);
        SwingUtilities.invokeLater(() -> {
            AuditorFrame frame = new AuditorFrame(apiClient);
            frame.setVisible(true);
        });
    }
}