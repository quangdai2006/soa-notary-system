package com.vku.soa.client.notary;

import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;

public class NotaryOfficerFrame extends JFrame {
    private final SoaHttpClient client;
    private final ClientConfig config;

    private final JComboBox<String> statusFilter = new JComboBox<>(new String[]{"ALL", "ACTIVE", "REVOKED"});
    private final JTextField searchField = new JTextField(18);
    private final JButton refreshBtn = new JButton("Tra cứu / Làm mới");
    private final JButton loadSelectedBtn = new JButton("Nạp mã đã chọn");

    private final DefaultTableModel tableModel = new DefaultTableModel(
            new Object[]{"Số chứng thực", "Mã hồ sơ", "Tên tệp", "Người nộp", "Trạng thái", "Thời điểm cấp"}, 0
    ) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable table = new JTable(tableModel);

    private final JTextField receiptField = new JTextField(22);
    private final JTextField reasonField = new JTextField(38);
    private final JButton revokeBtn = new JButton("Thu hồi hiệu lực chứng thực");
    private final JTextArea resultArea = new JTextArea(6, 60);

    public NotaryOfficerFrame(SoaHttpClient client) {
        super("SOA Notary v2.1 - Công chứng viên (" + client.getConfig().getDisplayName() + ")");
        this.client = client;
        this.config = client.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(940, 620);
        setMinimumSize(new Dimension(780, 480));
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

        JPanel lookupPanel = new JPanel(new BorderLayout(6, 6));
        lookupPanel.setBorder(BorderFactory.createTitledBorder("Đối soát hồ sơ phục vụ thu hồi (chỉ đọc)"));

        JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        filterBar.add(new JLabel("Trạng thái:"));
        filterBar.add(statusFilter);
        filterBar.add(new JLabel("Mã/Tên/Người nộp:"));
        filterBar.add(searchField);
        refreshBtn.addActionListener(e -> loadLedger());
        loadSelectedBtn.addActionListener(e -> loadSelectedReceipt());
        filterBar.add(refreshBtn);
        filterBar.add(loadSelectedBtn);
        lookupPanel.add(filterBar, BorderLayout.NORTH);

        table.setRowHeight(24);
        lookupPanel.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Thu hồi chứng thực (API key cô lập — chuẩn SoD)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6, 8, 6, 8);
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

        JPanel bottom = new JPanel(new BorderLayout(6, 6));
        bottom.add(form, BorderLayout.NORTH);
        bottom.add(new JScrollPane(resultArea), BorderLayout.CENTER);

        JPanel center = new JPanel(new BorderLayout(8, 8));
        center.setBorder(new EmptyBorder(8, 12, 10, 12));
        center.add(lookupPanel, BorderLayout.CENTER);
        center.add(bottom, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);

        loadLedger();
    }

    private void loadLedger() {
        refreshBtn.setEnabled(false);
        String status = "ALL".equals(statusFilter.getSelectedItem()) ? null : String.valueOf(statusFilter.getSelectedItem());
        String kw = searchField.getText().trim().toLowerCase();
        new SwingWorker<PageResponse<LedgerEntryDTO>, Void>() {
            @Override protected PageResponse<LedgerEntryDTO> doInBackground() throws Exception {
                return client.queryLedger(status, null, null, null, null, 0, 50);
            }
            @Override protected void done() {
                refreshBtn.setEnabled(true);
                try {
                    PageResponse<LedgerEntryDTO> page = get();
                    tableModel.setRowCount(0);
                    List<LedgerEntryDTO> items = page == null ? null : page.getItems();
                    if (items != null) {
                        for (LedgerEntryDTO item : items) {
                            String cert = FormatUtils.safe(item.getCertificateId());
                            String doc = FormatUtils.safe(item.getDocId());
                            String file = FormatUtils.safe(item.getFileName());
                            String owner = FormatUtils.safe(item.getOwnerClientId());
                            if (!kw.isEmpty() && !(cert.toLowerCase().contains(kw)
                                    || doc.toLowerCase().contains(kw)
                                    || file.toLowerCase().contains(kw)
                                    || owner.toLowerCase().contains(kw))) {
                                continue;
                            }
                            tableModel.addRow(new Object[]{
                                    cert, doc, file, owner,
                                    item.getStatus() == null ? "" : item.getStatus().name(),
                                    FormatUtils.safe(item.getTimestampIso())
                            });
                        }
                    }
                } catch (Exception ex) {
                    resultArea.setText("Lỗi tải sổ đăng ký: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void loadSelectedReceipt() {
        int row = table.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Chọn một dòng hồ sơ trong bảng trước.");
            return;
        }
        receiptField.setText(String.valueOf(tableModel.getValueAt(row, 0)));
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
                    loadLedger();
                } catch (Exception ex) {
                    resultArea.setText("Lỗi: " + ex.getMessage());
                }
            }
        }.execute();
    }
}