package com.vku.soa.client.auditor;

import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.crypto.OfflineCryptoVerifier;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.AuditEventDTO;
import com.vku.soa.contract.dto.AuditTrailResponseDTO;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevocationRecordDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.SagaTraceDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;

public class AuditorFrame extends JFrame {
    private final SoaHttpClient client;
    private final ClientConfig config;

    private final JLabel healthBadge = new JLabel("Chưa kiểm tra");
    private final JTabbedPane tabs = new JTabbedPane();

    // Tab 1: Ledger & Revoke
    private final JComboBox<String> statusCombo = new JComboBox<>(new String[]{"ALL", "ACTIVE", "REVOKED"});
    private final JTextField ownerFilter = new JTextField(10);
    private final JTextField shaFilter = new JTextField(16);
    private final JTextField fromFilter = new JTextField(14);
    private final JTextField toFilter = new JTextField(14);
    private final JComboBox<Integer> sizeCombo = new JComboBox<>(new Integer[]{10, 20, 50});
    private final JButton prevBtn = new JButton("Trang trước");
    private final JButton nextBtn = new JButton("Trang sau");
    private final JLabel pageLabel = new JLabel("Trang 0 / 0 (Tổng: 0)");
    private final DefaultTableModel ledgerModel = new DefaultTableModel(
            new String[]{"Certificate ID", "Doc ID", "Tên tệp", "Dung lượng", "Owner", "Author", "Trạng thái", "Thời điểm ký", "CID", "Revoked At"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable ledgerTable = new JTable(ledgerModel);
    private List<LedgerEntryDTO> currentEntries = new ArrayList<>();
    private int currentPage = 0;
    private int totalPages = 0;

    private final JTextField revokeCertField = new JTextField(16);
    private final JTextField revokeReasonField = new JTextField(32);
    private final JLabel reasonCountLabel = new JLabel("0/500");
    private final JLabel revokeResultLabel = new JLabel("Chọn dòng trong bảng hoặc nhập Certificate ID để thu hồi.");

    // Tab 2: Audit Trail
    private final JTextField auditCidField = new JTextField(18);
    private final DefaultTableModel auditModel = new DefaultTableModel(
            new String[]{"Thời điểm", "Client ID", "Role", "Method", "Path", "Status", "Action", "Detail"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTextArea sagaTraceArea = new JTextArea();

    // Tab 3: CRL Snapshot
    private final JLabel crlMetaLabel = new JLabel("Nhấn 'Tải CRL Snapshot mới nhất' để xem.");
    private final DefaultTableModel crlModel = new DefaultTableModel(
            new String[]{"Certificate ID", "Doc ID", "SHA-256", "Revoked At (ISO)"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };

    public AuditorFrame(SoaHttpClient client) {
        super("SOA Notary - Auditor (" + client.getConfig().getDisplayName() + ")");
        this.client = client;
        this.config = client.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1140, 740);
        setMinimumSize(new Dimension(940, 600));
        setLocationRelativeTo(null);

        setLayout(new BorderLayout(8, 8));
        add(buildHeader(), BorderLayout.NORTH);

        tabs.addTab("Sổ cái (Ledger) & Thu hồi", buildLedgerTab());
        tabs.addTab("Truy vết Audit (CID)", buildAuditTab());
        tabs.addTab("Bản chụp CRL", buildCrlTab());
        add(tabs, BorderLayout.CENTER);

        SwingUtilities.invokeLater(this::loadLedger);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(12, 4));
        p.setBorder(new EmptyBorder(10, 14, 8, 14));
        p.setBackground(new Color(252, 244, 240));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JLabel role = new JLabel("AUDITOR");
        role.setOpaque(true);
        role.setBackground(new Color(180, 75, 25));
        role.setForeground(Color.WHITE);
        role.setFont(role.getFont().deriveFont(Font.BOLD, 12f));
        role.setBorder(new EmptyBorder(3, 8, 3, 8));

        JLabel user = new JLabel(config.getDisplayName() + " (" + config.getClientId() + ")  |  " + config.getServerUrl());
        user.setToolTipText("Config: " + config.getLoadedFrom());
        left.add(role);
        left.add(user);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        healthBadge.setOpaque(true);
        healthBadge.setBackground(new Color(220, 224, 230));
        healthBadge.setBorder(new EmptyBorder(3, 8, 3, 8));
        JButton healthBtn = new JButton("Health");
        healthBtn.addActionListener(e -> checkHealth());
        right.add(healthBadge);
        right.add(healthBtn);

        p.add(left, BorderLayout.WEST);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    private JPanel buildLedgerTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel filterPanel = new JPanel(new BorderLayout(0, 2));
        filterPanel.setBorder(BorderFactory.createTitledBorder("Bộ lọc /api/v2/ledger"));
        sizeCombo.setSelectedItem(20);
        fromFilter.setToolTipText("ISO-8601, ví dụ 2026-12-01T00:00:00Z");
        toFilter.setToolTipText("ISO-8601, ví dụ 2026-12-31T23:59:59Z");
        shaFilter.setToolTipText("Đủ 64 ký tự hex (nếu nhập)");

        JButton searchBtn = new JButton("Lọc");
        JButton resetBtn = new JButton("Xóa lọc");
        JPanel filterRow1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filterRow1.add(new JLabel("Trạng thái:")); filterRow1.add(statusCombo);
        filterRow1.add(new JLabel("Owner:")); filterRow1.add(ownerFilter);
        filterRow1.add(new JLabel("SHA-256:")); filterRow1.add(shaFilter);
        filterRow1.add(new JLabel("Size:")); filterRow1.add(sizeCombo);

        JPanel filterRow2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filterRow2.add(new JLabel("From:")); filterRow2.add(fromFilter);
        filterRow2.add(new JLabel("To:")); filterRow2.add(toFilter);
        filterRow2.add(searchBtn);
        filterRow2.add(resetBtn);

        filterPanel.add(filterRow1, BorderLayout.NORTH);
        filterPanel.add(filterRow2, BorderLayout.CENTER);

        ledgerTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        ledgerTable.setAutoCreateRowSorter(true);
        ledgerTable.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            LedgerEntryDTO dto = getSelectedLedgerEntry();
            if (dto != null) {
                revokeCertField.setText(FormatUtils.safe(dto.getCertificateId()));
                auditCidField.setText(FormatUtils.safe(dto.getCorrelationId()));
            }
        });
        JScrollPane tableScroll = new JScrollPane(ledgerTable);

        JPanel bottom = new JPanel(new BorderLayout(8, 8));

        JPanel pagingRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        JButton openAuditBtn = new JButton("Xem chuỗi Audit của dòng chọn");
        pagingRow.add(openAuditBtn);
        pagingRow.add(prevBtn);
        pagingRow.add(pageLabel);
        pagingRow.add(nextBtn);

        JPanel revokeBox = new JPanel(new GridBagLayout());
        revokeBox.setBorder(BorderFactory.createTitledBorder("Thu hồi chứng thư (REVOKED - idempotent)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 6, 4, 6);
        g.fill = GridBagConstraints.HORIZONTAL;

        JButton revokeBtn = new JButton("Thu hồi chứng thư");
        revokeBtn.setBackground(new Color(190, 50, 40));
        revokeBtn.setForeground(Color.WHITE);
        revokeBtn.setFont(revokeBtn.getFont().deriveFont(Font.BOLD));

        g.gridx = 0; g.gridy = 0; g.weightx = 0;
        revokeBox.add(new JLabel("Certificate ID:"), g);
        g.gridx = 1; g.weightx = 0.25;
        revokeBox.add(revokeCertField, g);
        g.gridx = 2; g.weightx = 0;
        revokeBox.add(new JLabel("Lý do (5–500 ký tự):"), g);
        g.gridx = 3; g.weightx = 0.75;
        revokeBox.add(revokeReasonField, g);
        g.gridx = 4; g.weightx = 0;
        revokeBox.add(reasonCountLabel, g);
        g.gridx = 5;
        revokeBox.add(revokeBtn, g);
        g.gridx = 0; g.gridy = 1; g.gridwidth = 6; g.weightx = 1;
        revokeBox.add(revokeResultLabel, g);

        revokeReasonField.getDocument().addDocumentListener(new DocumentListener() {
            private void upd() { reasonCountLabel.setText(revokeReasonField.getText().trim().length() + "/500"); }
            @Override public void insertUpdate(DocumentEvent e) { upd(); }
            @Override public void removeUpdate(DocumentEvent e) { upd(); }
            @Override public void changedUpdate(DocumentEvent e) { upd(); }
        });

        bottom.add(pagingRow, BorderLayout.NORTH);
        bottom.add(revokeBox, BorderLayout.CENTER);

        searchBtn.addActionListener(e -> { currentPage = 0; loadLedger(); });
        resetBtn.addActionListener(e -> {
            statusCombo.setSelectedIndex(0);
            ownerFilter.setText("");
            shaFilter.setText("");
            fromFilter.setText("");
            toFilter.setText("");
            currentPage = 0;
            loadLedger();
        });
        prevBtn.addActionListener(e -> { if (currentPage > 0) { currentPage--; loadLedger(); } });
        nextBtn.addActionListener(e -> { if (currentPage + 1 < totalPages) { currentPage++; loadLedger(); } });
        revokeBtn.addActionListener(e -> runRevoke());
        openAuditBtn.addActionListener(e -> {
            LedgerEntryDTO dto = getSelectedLedgerEntry();
            if (dto == null) {
                JOptionPane.showMessageDialog(this, "Vui lòng chọn một dòng trong bảng.");
                return;
            }
            auditCidField.setText(FormatUtils.safe(dto.getCorrelationId()));
            tabs.setSelectedIndex(1);
            loadAuditTrail();
        });

        panel.add(filterPanel, BorderLayout.NORTH);
        panel.add(tableScroll, BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildAuditTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        top.add(new JLabel("X-Correlation-ID:"));
        top.add(auditCidField);
        JButton lookupBtn = new JButton("Tra cứu Audit");
        top.add(lookupBtn);
        lookupBtn.addActionListener(e -> loadAuditTrail());

        JTable auditTable = new JTable(auditModel);
        JScrollPane auditScroll = new JScrollPane(auditTable);
        auditScroll.setBorder(BorderFactory.createTitledBorder("Chuỗi Audit Events"));

        sagaTraceArea.setEditable(false);
        sagaTraceArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        sagaTraceArea.setRows(9);
        JScrollPane sagaScroll = new JScrollPane(sagaTraceArea);
        sagaScroll.setBorder(BorderFactory.createTitledBorder("Saga Trace (nếu có)"));

        panel.add(top, BorderLayout.NORTH);
        panel.add(auditScroll, BorderLayout.CENTER);
        panel.add(sagaScroll, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildCrlTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel(new BorderLayout(10, 4));
        JButton loadBtn = new JButton("Tải CRL Snapshot mới nhất");
        loadBtn.addActionListener(e -> loadCrlSnapshot());
        top.add(crlMetaLabel, BorderLayout.CENTER);
        top.add(loadBtn, BorderLayout.EAST);

        JTable crlTable = new JTable(crlModel);
        crlTable.setAutoCreateRowSorter(true);
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(crlTable), BorderLayout.CENTER);
        return panel;
    }

    private void checkHealth() {
        healthBadge.setText("...");
        new SwingWorker<SoaHttpClient.HealthInfo, Void>() {
            @Override protected SoaHttpClient.HealthInfo doInBackground() throws Exception {
                return client.checkHealth();
            }
            @Override protected void done() {
                try {
                    SoaHttpClient.HealthInfo info = get();
                    healthBadge.setText(info.status() + " v" + info.apiVersion());
                    healthBadge.setBackground(new Color(204, 240, 214));
                } catch (Exception ex) {
                    healthBadge.setText("OFFLINE");
                    healthBadge.setBackground(new Color(250, 210, 210));
                }
            }
        }.execute();
    }

    private void loadLedger() {
        String st = "ALL".equals(statusCombo.getSelectedItem()) ? null : String.valueOf(statusCombo.getSelectedItem());
        String owner = ownerFilter.getText().trim();
        String sha = shaFilter.getText().trim();
        String from = fromFilter.getText().trim();
        String to = toFilter.getText().trim();
        int size = (Integer) sizeCombo.getSelectedItem();

        new SwingWorker<PageResponse<LedgerEntryDTO>, Void>() {
            @Override protected PageResponse<LedgerEntryDTO> doInBackground() throws Exception {
                return client.queryLedger(st, owner, sha, from, to, currentPage, size);
            }
            @Override protected void done() {
                try {
                    PageResponse<LedgerEntryDTO> page = get();
                    currentEntries = page.getItems() != null ? page.getItems() : new ArrayList<>();
                    totalPages = page.getTotalPages();
                    ledgerModel.setRowCount(0);
                    for (LedgerEntryDTO e : currentEntries) {
                        ledgerModel.addRow(new Object[]{
                                e.getCertificateId(),
                                e.getDocId(),
                                e.getFileName(),
                                FormatUtils.formatBytes(e.getFileSizeBytes()),
                                e.getOwnerClientId(),
                                e.getAuthor(),
                                e.getStatus() != null ? e.getStatus().name() : "",
                                e.getTimestampIso(),
                                e.getCorrelationId(),
                                FormatUtils.safe(e.getRevokedAtIso())
                        });
                    }
                    int shown = totalPages == 0 ? 0 : currentPage + 1;
                    pageLabel.setText("Trang " + shown + " / " + totalPages + " (Tổng: " + page.getTotalElements() + ")");
                    prevBtn.setEnabled(currentPage > 0);
                    nextBtn.setEnabled(currentPage + 1 < totalPages);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(AuditorFrame.this, ex.getMessage(), "Lỗi tải Ledger", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private LedgerEntryDTO getSelectedLedgerEntry() {
        int row = ledgerTable.getSelectedRow();
        if (row < 0) return null;
        int modelRow = ledgerTable.convertRowIndexToModel(row);
        if (modelRow < 0 || modelRow >= currentEntries.size()) return null;
        return currentEntries.get(modelRow);
    }

    private void runRevoke() {
        String certId = revokeCertField.getText().trim();
        String reason = revokeReasonField.getText().trim();
        if (certId.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập hoặc chọn Certificate ID.", "Thiếu thông tin", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (reason.length() < 5 || reason.length() > 500) {
            JOptionPane.showMessageDialog(this, "Lý do thu hồi phải dài từ 5 đến 500 ký tự.", "Sai độ dài", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Xác nhận thu hồi chứng thư:\n  Certificate ID: " + certId + "\n  Lý do: " + reason + "\n\nThao tác này sẽ tăng phiên bản CRL và ghi log audit.",
                "Xác nhận thu hồi",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) return;

        revokeResultLabel.setText("Đang thu hồi " + certId + "...");
        new SwingWorker<RevokeCertificateResponseDTO, Void>() {
            @Override protected RevokeCertificateResponseDTO doInBackground() throws Exception {
                return client.revokeCertificate(certId, reason);
            }
            @Override protected void done() {
                try {
                    RevokeCertificateResponseDTO resp = get();
                    String tag = resp.isAlreadyRevoked() ? "ĐÃ THU HỒI TRƯỚC ĐÓ (idempotent)" : "THU HỒI THÀNH CÔNG";
                    revokeResultLabel.setText(tag + " | certId=" + resp.getCertificateId()
                            + " | crlV=" + resp.getCrlVersion()
                            + " | revokedAt=" + resp.getRevokedAtIso()
                            + " | by=" + resp.getRevokedBy());
                    loadLedger();
                } catch (Exception ex) {
                    revokeResultLabel.setText("Lỗi thu hồi: " + ex.getMessage());
                    JOptionPane.showMessageDialog(AuditorFrame.this, ex.getMessage(), "Lỗi thu hồi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void loadAuditTrail() {
        String cid = auditCidField.getText().trim();
        if (cid.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập X-Correlation-ID.", "Thiếu CID", JOptionPane.WARNING_MESSAGE);
            return;
        }
        new SwingWorker<AuditTrailResponseDTO, Void>() {
            @Override protected AuditTrailResponseDTO doInBackground() throws Exception {
                return client.getAuditTrail(cid);
            }
            @Override protected void done() {
                try {
                    AuditTrailResponseDTO trail = get();
                    auditModel.setRowCount(0);
                    if (trail.getEvents() != null) {
                        for (AuditEventDTO ev : trail.getEvents()) {
                            auditModel.addRow(new Object[]{
                                    ev.getTimestampIso(),
                                    ev.getClientId(),
                                    ev.getRole() != null ? ev.getRole().name() : "",
                                    ev.getMethod(),
                                    ev.getPath(),
                                    ev.getHttpStatus(),
                                    ev.getAction(),
                                    ev.getDetail()
                            });
                        }
                    }
                    SagaTraceDTO st = trail.getSagaTrace();
                    if (st != null) {
                        StringBuilder sb = new StringBuilder();
                        sb.append("TX ID       : ").append(FormatUtils.safe(st.getTxId())).append('\n');
                        sb.append("Final State : ").append(FormatUtils.safe(st.getFinalState())).append('\n');
                        if (st.getStepLogs() != null) {
                            for (String step : st.getStepLogs()) {
                                sb.append("  • ").append(step).append('\n');
                            }
                        }
                        sagaTraceArea.setText(sb.toString());
                    } else {
                        sagaTraceArea.setText("(Không có SagaTrace gắn với CID này.)");
                    }
                } catch (Exception ex) {
                    auditModel.setRowCount(0);
                    sagaTraceArea.setText("Lỗi tra cứu audit: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void loadCrlSnapshot() {
        crlMetaLabel.setText("Đang tải CRL snapshot...");
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                SignedCrlSnapshotDTO snap = client.getCrlSnapshot();
                PublicKeyInfoDTO pub = client.getPublicKey();
                boolean sigOk = OfflineCryptoVerifier.verifyCrlSnapshot(pub, snap);
                return new Object[]{snap, sigOk};
            }
            @Override protected void done() {
                try {
                    Object[] pair = get();
                    SignedCrlSnapshotDTO snap = (SignedCrlSnapshotDTO) pair[0];
                    boolean sigOk = (Boolean) pair[1];
                    crlModel.setRowCount(0);
                    int count = 0;
                    if (snap.getEntries() != null) {
                        count = snap.getEntries().size();
                        for (RevocationRecordDTO r : snap.getEntries()) {
                            crlModel.addRow(new Object[]{
                                    r.getCertificateId(),
                                    r.getDocId(),
                                    r.getSha256Hex(),
                                    r.getRevokedAtIso()
                            });
                        }
                    }
                    crlMetaLabel.setText("CRL v" + snap.getVersion()
                            + " | keyId=" + FormatUtils.safe(snap.getKeyId())
                            + " | issuedAtIso=" + FormatUtils.safe(snap.getIssuedAtIso())
                            + " | entries=" + count
                            + " | chữ ký=" + (sigOk ? "HỢP LỆ" : "KHÔNG HỢP LỆ"));
                } catch (Exception ex) {
                    crlMetaLabel.setText("Lỗi tải CRL: " + ex.getMessage());
                }
            }
        }.execute();
    }
}