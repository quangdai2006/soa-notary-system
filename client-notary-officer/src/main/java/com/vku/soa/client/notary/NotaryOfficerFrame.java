package com.vku.soa.client.notary;

import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

public class NotaryOfficerFrame extends JFrame {
    private final SoaHttpClient client;
    private final ClientConfig config;
    private final JTextField receiptField = new JTextField(22);
    private final JTextField reasonField = new JTextField(38);
    private final JButton revokeBtn = new JButton("Thu hồi hiệu lực chứng thực");
    private final JTextArea resultArea = new JTextArea(8, 60);

    public NotaryOfficerFrame(SoaHttpClient client) {
        super("SOA Notary v2.1 - Công chứng viên (" + client.getConfig().getDisplayName() + ")");
        this.client = client;
        this.config = client.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(820, 480);
        setMinimumSize(new Dimension(700, 400));
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(8, 8));

        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        header.setBackground(new Color(238, 236, 250));
        JLabel badge = new JLabel("NOTARY_OFFICER");
        badge.setOpaque(true);
        badge.setBackground(new Color(74, 63, 155));
        badge.setForeground(Color.WHITE);
        badge.setFont(badge.getFont().deriveFont(Font.BOLD, 12f));
        badge.setBorder(new EmptyBorder(3, 8, 3, 8));
        header.add(badge);
        header.add(new JLabel(config.getDisplayName() + " (" + config.getClientId() + ") | " + config.getServerUrl()));
        add(header, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Thu hồi chứng thực (API key cô lập — chuẩn SoD)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(8, 8, 8, 8);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; form.add(new JLabel("Số chứng thực (receiptId):"), g);
        g.gridx = 1; g.weightx = 1; form.add(receiptField, g);
        g.gridx = 0; g.gridy = 1; g.weightx = 0; form.add(new JLabel("Lý do (5–500 ký tự):"), g);
        g.gridx = 1; g.weightx = 1; form.add(reasonField, g);
        revokeBtn.setBackground(new Color(185, 48, 40));
        revokeBtn.setForeground(Color.WHITE);
        revokeBtn.addActionListener(e -> runRevoke());
        g.gridx = 1; g.gridy = 2; form.add(revokeBtn, g);

        resultArea.setEditable(false);
        resultArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JPanel center = new JPanel(new BorderLayout(8, 8));
        center.setBorder(new EmptyBorder(10, 12, 10, 12));
        center.add(form, BorderLayout.NORTH);
        center.add(new JScrollPane(resultArea), BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);
    }

    private void runRevoke() {
        String id = receiptField.getText().trim();
        String reason = reasonField.getText().trim();
        if (id.isEmpty() || reason.length() < 5 || reason.length() > 500) {
            JOptionPane.showMessageDialog(this, "Nhập receiptId và lý do từ 5 đến 500 ký tự.");
            return;
        }
        revokeBtn.setEnabled(false);
        new SwingWorker<RevokeCertificateResponseDTO, Void>() {
            @Override protected RevokeCertificateResponseDTO doInBackground() throws Exception {
                return client.revokeCertificate(id, reason);
            }
            @Override protected void done() {
                revokeBtn.setEnabled(true);
                try {
                    RevokeCertificateResponseDTO resp = get();
                    resultArea.setText("THÀNH CÔNG | receiptId=" + FormatUtils.safe(resp.getCertificateId())
                            + "\nCRL v" + resp.getCrlVersion()
                            + "\nrevokedBy=" + FormatUtils.safe(resp.getRevokedBy()));
                } catch (Exception ex) {
                    resultArea.setText("Lỗi: " + ex.getMessage());
                }
            }
        }.execute();
    }
}