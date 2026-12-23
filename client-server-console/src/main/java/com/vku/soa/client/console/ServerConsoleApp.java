package com.vku.soa.client.console;

import com.formdev.flatlaf.FlatLightLaf;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;

import javax.swing.SwingUtilities;

public class ServerConsoleApp {
    public static void main(String[] args) {
        try {
            FlatLightLaf.setup();
        } catch (Throwable ignored) {
        }
        ClientConfig config = ClientConfig.load(
                ServerConsoleApp.class,
                "admin-1",
                "Đinh Quang Đại",
                "adm-1-v2-key"
        );
        SoaHttpClient apiClient = new SoaHttpClient(config);
        SwingUtilities.invokeLater(() -> {
            ServerConsoleFrame frame = new ServerConsoleFrame(apiClient);
            frame.setVisible(true);
        });
    }
}