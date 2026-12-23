package com.vku.soa.client.verifier;

import com.formdev.flatlaf.FlatLightLaf;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;

import javax.swing.SwingUtilities;

public class VerifierApp {
    public static void main(String[] args) {
        try {
            FlatLightLaf.setup();
        } catch (Throwable ignored) {
        }
        ClientConfig config = ClientConfig.load(
                VerifierApp.class,
                "Phuc20",
                "Phuc20",
                "vrf-phuc20-v2-key"
        );
        SoaHttpClient apiClient = new SoaHttpClient(config);
        SwingUtilities.invokeLater(() -> {
            VerifierFrame frame = new VerifierFrame(apiClient);
            frame.setVisible(true);
        });
    }
}