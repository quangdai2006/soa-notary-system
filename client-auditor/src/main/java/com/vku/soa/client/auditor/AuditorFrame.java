package com.vku.soa.client.auditor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.crypto.OfflineCryptoVerifier;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.RevocationRecordDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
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
    private static final int TAB_LEDGER = 0;
    private static final int TAB_REVOKE = 1;
    private static final int TAB_AUDIT = 2;

    private final SoaHttpClient auditorClient;
    private final SoaHttpClient notaryOfficerClient;
    private final ClientConfig auditorConfig;
    private final ClientConfig notaryConfig;

    private final JLabel roleBadge = new JLabel("AUDITOR");
    private final JLabel userLabel = new JLabel();
    private final JLabel healthBadge = new JLabel("Chưa kiểm tra");
    private final JTabbedPane tabs = new JTabbedPane();

    // Tab 0: So dang ky ho so (AUDITOR - chi doc)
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
            new String[]{"Số chứng thực", "Mã hồ sơ", "Tên tệp", "Dung lượng", "Người nộp", "Tác giả", "Trạng thái", "Thời điểm cấp", "Mã tra cứu (CID)", "Thời điểm thu hồi"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable ledgerTable = new JTable(ledgerModel);
    private List<LedgerEntryDTO> currentEntries = new ArrayList<>();
    private int currentPage = 0;
    private int totalPages = 0;

    // Tab 1: Thu hoi chung thuc (NOTARY_OFFICER - phien API key doc lap)
    private final JTextField revokeReceiptField = new JTextField(20);
    private final JTextField revokeReasonField = new JTextField(38);
    private final JLabel reasonCountLabel = new JLabel("0/500");
    private final JButton revokeBtn = new JButton("Thu hồi hiệu lực chứng thực");
    private final JTextArea revokeResultArea = new JTextArea(6, 60);

    // Tab 2: Nhat ky Kiem toan nghiep vu (AUDITOR - GET /api/v2/audit/{cid})
    private final JTextField auditCidField = new JTextField(18);
    private final DefaultTableModel auditModel = new DefaultTableModel(
            new String[]{"Thời điểm", "Người thực hiện", "Vai trò", "Hành động nghiệp vụ", "Mã hồ sơ", "Số chứng thực", "Kết quả", "Lý do"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable auditTable = new JTable(auditModel);
    private final JTextArea auditSummaryArea = new JTextArea();
    private List<String[]> currentAuditRows = new ArrayList<>();

    // Tab 3: Danh sach thu hoi CRL (AUDITOR)
    private final JLabel crlMetaLabel = new JLabel("Nhấn 'Tải danh sách CRL mới nhất' để xem.");
    private final DefaultTableModel crlModel = new DefaultTableModel(
            new String[]{"Số chứng thực (receiptId)", "Mã hồ sơ (docId)", "Mã băm SHA-256", "Thời điểm thu hồi"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };

    public AuditorFrame(SoaHttpClient auditorClient, SoaHttpClient notaryOfficerClient) {
        super("SOA Notary v2.1 - Sổ đăng ký & Kiểm toán (" + auditorClient.getConfig().getDisplayName() + ")");
        this.auditorClient = auditorClient;
        this.notaryOfficerClient = notaryOfficerClient;
        this.auditorConfig = auditorClient.getConfig();
        this.notaryConfig = notaryOfficerClient.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1160, 750);
        setMinimumSize(new Dimension(960, 620));
        setLocationRelativeTo(null);

        setLayout(new BorderLayout(8, 8));
        add(buildHeader(), BorderLayout.NORTH);

        tabs.addTab("Sổ đăng ký hồ sơ (AUDITOR)", buildLedgerTab());
        tabs.addTab("Thu hồi chứng thực (NOTARY_OFFICER)", buildRevokeTab());
        tabs.addTab("Nhật ký Kiểm toán (AUDITOR)", buildAuditTab());
        tabs.addTab("Danh sách thu hồi CRL (AUDITOR)", buildCrlTab());
        tabs.addChangeListener(e -> updateHeaderForActiveTab());
        add(tabs, BorderLayout.CENTER);

        updateHeaderForActiveTab();
        SwingUtilities.invokeLater(this::loadLedger);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(12, 4));
        p.setBorder(new EmptyBorder(10, 14, 8, 14));
        p.setBackground(new Color(248, 244, 240));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        roleBadge.setOpaque(true);
        roleBadge.setForeground(Color.WHITE);
        roleBadge.setFont(roleBadge.getFont().deriveFont(Font.BOLD, 12f));
        roleBadge.setBorder(new EmptyBorder(3, 8, 3, 8));

        userLabel.setToolTipText("Config: " + auditorConfig.getLoadedFrom());
        left.add(roleBadge);
        left.add(userLabel);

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

    private void updateHeaderForActiveTab() {
        if (tabs.getSelectedIndex() == TAB_REVOKE) {
            roleBadge.setText("NOTARY_OFFICER");
            roleBadge.setBackground(new Color(74, 63, 155));
            userLabel.setText(notaryConfig.getDisplayName() + " (" + notaryConfig.getClientId() + ")  |  " + notaryConfig.getServerUrl());
        } else {
            roleBadge.setText("AUDITOR");
            roleBadge.setBackground(new Color(180, 75, 25));
            userLabel.setText(auditorConfig.getDisplayName() + " (" + auditorConfig.getClientId() + ")  |  " + auditorConfig.getServerUrl());
        }
    }

    private JPanel buildLedgerTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel filterPanel = new JPanel(new BorderLayout(0, 2));
        filterPanel.setBorder(BorderFactory.createTitledBorder("Bộ lọc Sổ đăng ký hồ sơ (chỉ đọc — /api/v2/ledger)"));
        sizeCombo.setSelectedItem(20);
        fromFilter.setToolTipText("ISO-8601, ví dụ 2026-12-01T00:00:00Z");
        toFilter.setToolTipText("ISO-8601, ví dụ 2026-12-31T23:59:59Z");
        shaFilter.setToolTipText("Đủ 64 ký tự hex (nếu nhập)");

        JButton searchBtn = new JButton("Lọc");
        JButton resetBtn = new JButton("Xóa lọc");
        JPanel filterRow1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filterRow1.add(new JLabel("Trạng thái:")); filterRow1.add(statusCombo);
        filterRow1.add(new JLabel("Người nộp:")); filterRow1.add(ownerFilter);
        filterRow1.add(new JLabel("SHA-256:")); filterRow1.add(shaFilter);
        filterRow1.add(new JLabel("Số dòng:")); filterRow1.add(sizeCombo);

        JPanel filterRow2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        filterRow2.add(new JLabel("Từ:")); filterRow2.add(fromFilter);
        filterRow2.add(new JLabel("Đến:")); filterRow2.add(toFilter);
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
                revokeReceiptField.setText(FormatUtils.safe(dto.getCertificateId()));
                auditCidField.setText(FormatUtils.safe(dto.getCorrelationId()));
            }
        });
        JScrollPane tableScroll = new JScrollPane(ledgerTable);

        JPanel actionRow = new JPanel(new BorderLayout(8, 2));
        JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        JButton openAuditBtn = new JButton("Xem Nhật ký nghiệp vụ (CID)");
        JButton sendToRevokeBtn = new JButton("Chuyển sang tab Thu hồi (NOTARY_OFFICER)");
        leftBtns.add(openAuditBtn);
        leftBtns.add(sendToRevokeBtn);

        JPanel pagingRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        pagingRow.add(prevBtn);
        pagingRow.add(pageLabel);
        pagingRow.add(nextBtn);

        actionRow.add(leftBtns, BorderLayout.WEST);
        actionRow.add(pagingRow, BorderLayout.EAST);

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
        openAuditBtn.addActionListener(e -> {
            LedgerEntryDTO dto = getSelectedLedgerEntry();
            if (dto == null) {
                JOptionPane.showMessageDialog(this, "Vui lòng chọn một hồ sơ trong bảng.");
                return;
            }
            auditCidField.setText(FormatUtils.safe(dto.getCorrelationId()));
            tabs.setSelectedIndex(TAB_AUDIT);
            loadBusinessAudit();
        });
        sendToRevokeBtn.addActionListener(e -> {
            LedgerEntryDTO dto = getSelectedLedgerEntry();
            if (dto == null) {
                JOptionPane.showMessageDialog(this, "Vui lòng chọn một hồ sơ trong bảng.");
                return;
            }
            revokeReceiptField.setText(FormatUtils.safe(dto.getCertificateId()));
            tabs.setSelectedIndex(TAB_REVOKE);
            revokeReasonField.requestFocusInWindow();
        });

        panel.add(filterPanel, BorderLayout.NORTH);
        panel.add(tableScroll, BorderLayout.CENTER);
        panel.add(actionRow, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildRevokeTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel notice = new JPanel(new BorderLayout());
        notice.setBackground(new Color(238, 236, 250));
        notice.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 4, 0, 0, new Color(74, 63, 155)),
                new EmptyBorder(10, 12, 10, 12)
        ));
        JLabel noticeText = new JLabel(
                "<html><b>Tách quyền nghiệp vụ (SoD — API v2.1):</b> Tab này sử dụng phiên API key độc lập "
                        + "<b>" + notaryConfig.getClientId() + " (NOTARY_OFFICER)</b>, hoàn toàn tách khỏi quyền chỉ đọc "
                        + "<b>" + auditorConfig.getClientId() + " (AUDITOR)</b>. "
                        + "Nếu gửi yêu cầu thu hồi bằng khóa AUDITOR, server sẽ từ chối HTTP 403.</html>"
        );
        notice.add(noticeText, BorderLayout.CENTER);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Thu hồi hiệu lực chứng thực (POST /api/v2/certificates/{receiptId}/revoke — idempotent)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(8, 8, 8, 8);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;

        revokeBtn.setBackground(new Color(185, 48, 40));
        revokeBtn.setForeground(Color.WHITE);
        revokeBtn.setFont(revokeBtn.getFont().deriveFont(Font.BOLD));
        JButton clearBtn = new JButton("Xóa trắng");

        g.gridx = 0; g.gridy = 0; g.weightx = 0;
        form.add(new JLabel("Số chứng thực (receiptId):"), g);
        g.gridx = 1; g.weightx = 1; g.gridwidth = 2;
        form.add(revokeReceiptField, g);

        g.gridx = 0; g.gridy = 1; g.weightx = 0; g.gridwidth = 1;
        form.add(new JLabel("Lý do thu hồi (5–500 ký tự):"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(revokeReasonField, g);
        g.gridx = 2; g.weightx = 0;
        form.add(reasonCountLabel, g);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btnRow.add(revokeBtn);
        btnRow.add(clearBtn);
        g.gridx = 1; g.gridy = 2; g.gridwidth = 2; g.weightx = 1;
        form.add(btnRow, g);

        revokeReasonField.getDocument().addDocumentListener(new DocumentListener() {
            private void upd() { reasonCountLabel.setText(revokeReasonField.getText().trim().length() + "/500"); }
            @Override public void insertUpdate(DocumentEvent e) { upd(); }
            @Override public void removeUpdate(DocumentEvent e) { upd(); }
            @Override public void changedUpdate(DocumentEvent e) { upd(); }
        });
        revokeBtn.addActionListener(e -> runRevoke());
        clearBtn.addActionListener(e -> {
            revokeReceiptField.setText("");
            revokeReasonField.setText("");
            revokeResultArea.setText("Nhập số chứng thực (receiptId) hoặc chọn từ tab 'Sổ đăng ký hồ sơ (AUDITOR)'.");
        });

        revokeResultArea.setEditable(false);
        revokeResultArea.setLineWrap(true);
        revokeResultArea.setWrapStyleWord(true);
        revokeResultArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        revokeResultArea.setText("Nhập số chứng thực (receiptId) hoặc chọn từ tab 'Sổ đăng ký hồ sơ (AUDITOR)'.");
        JScrollPane resultScroll = new JScrollPane(revokeResultArea);
        resultScroll.setBorder(BorderFactory.createTitledBorder("Kết quả thu hồi"));

        JPanel top = new JPanel(new BorderLayout(0, 10));
        top.add(notice, BorderLayout.NORTH);
        top.add(form, BorderLayout.CENTER);

        panel.add(top, BorderLayout.NORTH);
        panel.add(resultScroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildAuditTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        top.add(new JLabel("Mã tra cứu (Tracking Code / CID):"));
        top.add(auditCidField);
        JButton lookupBtn = new JButton("Tra cứu Nhật ký");
        top.add(lookupBtn);
        JLabel hint = new JLabel("(Bản nghiệp vụ tiếng Việt — GET /api/v2/audit/{cid})");
        hint.setForeground(new Color(95, 102, 112));
        top.add(hint);

        lookupBtn.addActionListener(e -> loadBusinessAudit());
        auditCidField.addActionListener(e -> loadBusinessAudit());

        auditTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        auditTable.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            updateSelectedAuditSummary();
        });
        JScrollPane auditScroll = new JScrollPane(auditTable);
        auditScroll.setBorder(BorderFactory.createTitledBorder("Danh sách sự kiện nghiệp vụ"));

        auditSummaryArea.setEditable(false);
        auditSummaryArea.setLineWrap(true);
        auditSummaryArea.setWrapStyleWord(true);
        auditSummaryArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        auditSummaryArea.setRows(6);
        auditSummaryArea.setText("Nhập mã tra cứu (ví dụ: CID-3AA9A692) để xem lịch sử xử lý hồ sơ bằng tiếng Việt.");
        JScrollPane summaryScroll = new JScrollPane(auditSummaryArea);
        summaryScroll.setBorder(BorderFactory.createTitledBorder("Tóm tắt sự kiện được chọn"));

        panel.add(top, BorderLayout.NORTH);
        panel.add(auditScroll, BorderLayout.CENTER);
        panel.add(summaryScroll, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildCrlTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel(new BorderLayout(10, 4));
        JButton loadBtn = new JButton("Tải danh sách CRL mới nhất");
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
                return auditorClient.checkHealth();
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
                return auditorClient.queryLedger(st, owner, sha, from, to, currentPage, size);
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
                    JOptionPane.showMessageDialog(AuditorFrame.this, ex.getMessage(), "Lỗi tải Sổ đăng ký", JOptionPane.ERROR_MESSAGE);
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
        String receiptId = revokeReceiptField.getText().trim();
        String reason = revokeReasonField.getText().trim();
        if (receiptId.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập hoặc chọn số chứng thực (receiptId).", "Thiếu thông tin", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (reason.length() < 5 || reason.length() > 500) {
            JOptionPane.showMessageDialog(this, "Lý do thu hồi phải dài từ 5 đến 500 ký tự.", "Sai độ dài", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Xác nhận thu hồi hiệu lực chứng thực bằng vai trò NOTARY_OFFICER (" + notaryConfig.getClientId() + "):\n"
                        + "  Số chứng thực (receiptId): " + receiptId + "\n"
                        + "  Lý do: " + reason + "\n\n"
                        + "Thao tác này sẽ tăng phiên bản CRL và ghi vào Nhật ký Kiểm toán.",
                "Xác nhận thu hồi (NOTARY_OFFICER)",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) return;

        revokeBtn.setEnabled(false);
        revokeResultArea.setText("Đang thực hiện thu hồi " + receiptId + " qua phiên NOTARY_OFFICER (" + notaryConfig.getClientId() + ")...");
        new SwingWorker<RevokeCertificateResponseDTO, Void>() {
            @Override protected RevokeCertificateResponseDTO doInBackground() throws Exception {
                return notaryOfficerClient.revokeCertificate(receiptId, reason);
            }
            @Override protected void done() {
                revokeBtn.setEnabled(true);
                try {
                    RevokeCertificateResponseDTO resp = get();
                    String tag = resp.isAlreadyRevoked()
                            ? "ĐÃ THU HỒI TRƯỚC ĐÓ (lũy đẳng — giữ nguyên phiên bản CRL)"
                            : "THU HỒI THÀNH CÔNG";
                    revokeResultArea.setText(
                            tag + "\n"
                                    + "Số chứng thực (receiptId) : " + FormatUtils.safe(resp.getCertificateId()) + "\n"
                                    + "Phiên bản CRL             : v" + resp.getCrlVersion() + "\n"
                                    + "Thời điểm thu hồi         : " + FormatUtils.safe(resp.getRevokedAtIso()) + "\n"
                                    + "Người thực hiện           : " + FormatUtils.safe(resp.getRevokedBy()) + " (NOTARY_OFFICER)\n"
                                    + "Lý do                     : " + reason
                    );
                    loadLedger();
                } catch (Exception ex) {
                    revokeResultArea.setText("Lỗi thu hồi: " + ex.getMessage());
                    JOptionPane.showMessageDialog(AuditorFrame.this, ex.getMessage(), "Lỗi thu hồi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void loadBusinessAudit() {
        String cid = auditCidField.getText().trim();
        if (cid.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập mã tra cứu (CID).", "Thiếu mã tra cứu", JOptionPane.WARNING_MESSAGE);
            return;
        }
        auditSummaryArea.setText("Đang tra cứu Nhật ký nghiệp vụ cho " + cid + " ...");
        new SwingWorker<JsonObject, Void>() {
            @Override protected JsonObject doInBackground() throws Exception {
                return auditorClient.getBusinessAudit(cid);
            }
            @Override protected void done() {
                try {
                    JsonObject obj = get();
                    String trackingCode = jsonStr(obj, "trackingCode");
                    auditModel.setRowCount(0);
                    currentAuditRows.clear();

                    if (obj.has("events") && obj.get("events").isJsonArray()) {
                        JsonArray arr = obj.getAsJsonArray("events");
                        for (JsonElement el : arr) {
                            if (!el.isJsonObject()) continue;
                            JsonObject ev = el.getAsJsonObject();
                            String[] row = new String[]{
                                    jsonStr(ev, "time"),
                                    jsonStr(ev, "actorName"),
                                    jsonStr(ev, "actorRole"),
                                    jsonStr(ev, "action"),
                                    jsonStr(ev, "docId"),
                                    jsonStr(ev, "receiptNo"),
                                    jsonStr(ev, "result"),
                                    jsonStr(ev, "reason")
                            };
                            currentAuditRows.add(row);
                            auditModel.addRow(row);
                        }
                    }

                    if (currentAuditRows.isEmpty()) {
                        auditSummaryArea.setText("Mã tra cứu: " + trackingCode + "\nKhông có sự kiện nghiệp vụ nào gắn với mã này.");
                    } else {
                        auditTable.setRowSelectionInterval(0, 0);
                        updateSelectedAuditSummary(trackingCode);
                    }
                } catch (Exception ex) {
                    auditModel.setRowCount(0);
                    currentAuditRows.clear();
                    auditSummaryArea.setText("Lỗi tra cứu Nhật ký nghiệp vụ: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void updateSelectedAuditSummary() {
        updateSelectedAuditSummary(auditCidField.getText().trim());
    }

    private void updateSelectedAuditSummary(String trackingCode) {
        int row = auditTable.getSelectedRow();
        if (row < 0 || row >= currentAuditRows.size()) return;
        String[] r = currentAuditRows.get(row);
        StringBuilder sb = new StringBuilder();
        sb.append("Mã tra cứu: ").append(trackingCode)
                .append("  |  Tổng số sự kiện: ").append(currentAuditRows.size()).append('\n');
        sb.append("• Thời điểm: ").append(r[0]).append('\n');
        sb.append("• Ai thực hiện: ").append(r[1]).append(" (").append(r[2]).append(")\n");
        sb.append("• Hành động: ").append(r[3]).append("  —  Kết quả: ").append(r[6]).append('\n');
        sb.append("• Mã hồ sơ: ").append(r[4]).append("  |  Số chứng thực: ").append(r[5]);
        if (r[7] != null && !r[7].isBlank()) {
            sb.append("\n• Lý do: ").append(r[7]);
        }
        auditSummaryArea.setText(sb.toString());
        auditSummaryArea.setCaretPosition(0);
    }

    private void loadCrlSnapshot() {
        crlMetaLabel.setText("Đang tải danh sách CRL...");
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                SignedCrlSnapshotDTO snap = auditorClient.getCrlSnapshot();
                PublicKeyInfoDTO pub = auditorClient.getPublicKey();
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
                            + " | signerKeyId=" + FormatUtils.safe(snap.getKeyId())
                            + " | issuedAt=" + FormatUtils.safe(snap.getIssuedAtIso())
                            + " | số lượng=" + count
                            + " | chữ ký=" + (sigOk ? "HỢP LỆ" : "KHÔNG HỢP LỆ"));
                } catch (Exception ex) {
                    crlMetaLabel.setText("Lỗi tải CRL: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private static String jsonStr(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return "";
        return obj.get(key).getAsString();
    }
}