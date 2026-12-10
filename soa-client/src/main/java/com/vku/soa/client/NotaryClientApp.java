package com.vku.soa.client;

import com.formdev.flatlaf.FlatLightLaf;
import com.vku.soa.client.ui.NotaryClientFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Font;

public class NotaryClientApp {
    public static void main(String[] args) {
        if (args.length >= 1 && !args[0].isBlank()) {
            System.setProperty("gateway.url", args[0].trim());
        }
        FlatLightLaf.setup();
        UIManager.put("Button.arc", 8);
        UIManager.put("Component.arc", 8);
        UIManager.put("TextComponent.arc", 6);
        UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 13));
        SwingUtilities.invokeLater(() -> new NotaryClientFrame().setVisible(true));
    }
}