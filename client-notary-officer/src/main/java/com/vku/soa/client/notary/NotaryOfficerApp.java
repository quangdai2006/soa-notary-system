package com.vku.soa.client.notary;

import com.formdev.flatlaf.FlatLightLaf;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;

import javax.swing.SwingUtilities;

public class NotaryOfficerApp {
    public static void main(String[] args) {
        try {
            FlatLightLaf.setup();
        } catch (Throwable ignored) {
        }

        ClientConfig notaryConfig = ClientConfig.load(
                NotaryOfficerApp.class,
                "notary-1",
                "Công chứng viên (notary-1)",
                "notary-1-v2-key"
        );
        SoaHttpClient notaryClient = new SoaHttpClient(notaryConfig);
        SwingUtilities.invokeLater(() -> {
            NotaryOfficerFrame frame = new NotaryOfficerFrame(notaryClient);
            frame.setVisible(true);
        });
    }
}