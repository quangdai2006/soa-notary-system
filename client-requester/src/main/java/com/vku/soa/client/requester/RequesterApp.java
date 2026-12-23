package com.vku.soa.client.requester;

import com.formdev.flatlaf.FlatLightLaf;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;

import javax.swing.SwingUtilities;

public class RequesterApp {
    public static void main(String[] args) {
        try {
            FlatLightLaf.setup();
        } catch (Throwable ignored) {
        }
        ClientConfig config = ClientConfig.load(
                RequesterApp.class,
                "hoangdesamac",
                "hoangdesamac",
                "req-hoangdesamac-v2-key"
        );
        SoaHttpClient apiClient = new SoaHttpClient(config);
        SwingUtilities.invokeLater(() -> {
            RequesterFrame frame = new RequesterFrame(apiClient);
            frame.setVisible(true);
        });
    }
}