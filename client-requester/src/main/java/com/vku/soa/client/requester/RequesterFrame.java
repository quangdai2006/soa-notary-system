package com.vku.soa.client.requester;

import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.crypto.OfflineCryptoVerifier;
import com.vku.soa.client.core.http.ApiException;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotarizeResponseDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PageResponse;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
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
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class RequesterFrame extends JFrame {
    private final SoaHttpClient client;
    private final ClientConfig config;

    private final JLabel healthBadge = new JLabel("Chưa kiểm tra");

    // Tab 1: Upload / Notarize
    private Path selectedFile;
    private final JTextField filePathField = new JTextField();
    private final JLabel fileSizeLabel = new JLabel("Kích thước: -");
    private final JTextField authorField = new JTextField();
    private final JButton chooseFileBtn = new JButton("Chọn tệp...");
    private final JButton notarizeBtn = new JButton("Nộp hồ sơ & Cấp chứng thực");
    private final JButton saveLastReceiptBtn = new JButton("Lưu biên lai (.json)");
    private final JButton copyShaBtn = new JButton("Copy SHA-256");
    private final JButton copyCidBtn = new JButton("Copy CID");
    private final JProgressBar uploadBar = new JProgressBar(0, 100);
    private final JLabel uploadStatusLabel = new JLabel("Sẵn sàng.");
    private final JTextArea notarizeResultArea = new JTextArea();
    private NotaryReceiptDTO lastReceipt;
    private String lastCorrelationId;

    // Tab 2: My Documents
    private final JComboBox<String> statusFilter = new JComboBox<>(new String[]{"ALL", "ACTIVE", "REVOKED"});
    private final JComboBox<Integer> pageSizeCombo = new JComboBox<>(new Integer[]{10, 20, 50});
    private final JButton refreshDocsBtn = new JButton("Làm mới");
    private final JButton prevPageBtn = new JButton("Trang trước");
    private final JButton nextPageBtn = new JButton("Trang sau");
    private final JLabel pageInfoLabel = new JLabel("Trang 0 / 0 (Tổng: 0)");
    private final JProgressBar downloadBar = new JProgressBar(0, 100);
    private final JLabel downloadStatusLabel = new JLabel(" ");
    private final DefaultTableModel docsModel = new DefaultTableModel(
            new String[]{"Mã hồ sơ", "Số chứng thực", "Tên tệp", "Dung lượng", "Trạng thái", "Thời điểm cấp", "Mã tra cứu (CID)", "SHA-256"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable docsTable = new JTable(docsModel);
    private List<LedgerEntryDTO> currentEntries = new ArrayList<>();
    private int currentPage = 0;
    private int totalPages = 0;

    public RequesterFrame(SoaHttpClient client) {
        super("SOA Notary v2.1 - Nộp hồ sơ (" + client.getConfig().getDisplayName() + ")");
        this.client = client;
        this.config = client.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1080, 700);
        setMinimumSize(new Dimension(900, 560));
        setLocationRelativeTo(null);

        setLayout(new BorderLayout(8, 8));
        add(buildHeader(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Nộp hồ sơ & Cấp chứng thực", buildNotarizeTab());
        tabs.addTab("Tài liệu của tôi & Tải về", buildDocumentsTab());
        add(tabs, BorderLayout.CENTER);

        SwingUtilities.invokeLater(this::refreshDocuments);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(12, 4));
        p.setBorder(new EmptyBorder(10, 14, 8, 14));
        p.setBackground(new Color(242, 246, 252));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JLabel role = new JLabel("REQUESTER");
        role.setOpaque(true);
        role.setBackground(new Color(30, 102, 208));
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
        JButton healthBtn = new JButton("Kiểm tra Health");
        healthBtn.addActionListener(e -> checkHealth());
        right.add(healthBadge);
        right.add(healthBtn);

        p.add(left, BorderLayout.WEST);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    private JPanel buildNotarizeTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Thông tin hồ sơ cần cấp chứng thực (tối đa 50 MiB, streaming multipart)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 6, 5, 6);
        g.fill = GridBagConstraints.HORIZONTAL;

        filePathField.setEditable(false);
        authorField.setText(config.getClientId());

        g.gridx = 0; g.gridy = 0; g.weightx = 0;
        form.add(new JLabel("Tệp tài liệu:"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(filePathField, g);
        g.gridx = 2; g.weightx = 0;
        form.add(chooseFileBtn, g);
        g.gridx = 3;
        form.add(fileSizeLabel, g);

        g.gridx = 0; g.gridy = 1; g.weightx = 0;
        form.add(new JLabel("Tác giả (author):"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(authorField, g);
        g.gridx = 2; g.gridwidth = 2; g.weightx = 0;
        JLabel note = new JLabel("Không chứa '|', tối đa 120 ký tự");
        note.setForeground(new Color(100, 108, 120));
        form.add(note, g);

        g.gridx = 0; g.gridy = 2; g.gridwidth = 4; g.weightx = 1;
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        notarizeBtn.setFont(notarizeBtn.getFont().deriveFont(Font.BOLD));
        saveLastReceiptBtn.setEnabled(false);
        copyShaBtn.setEnabled(false);
        copyCidBtn.setEnabled(false);
        btnRow.add(notarizeBtn);
        btnRow.add(saveLastReceiptBtn);
        btnRow.add(copyShaBtn);
        btnRow.add(copyCidBtn);
        form.add(btnRow, g);

        g.gridx = 0; g.gridy = 3; g.gridwidth = 3; g.weightx = 1;
        uploadBar.setStringPainted(true);
        form.add(uploadBar, g);
        g.gridx = 3; g.gridwidth = 1; g.weightx = 0;
        form.add(uploadStatusLabel, g);

        chooseFileBtn.addActionListener(e -> pickFile());
        notarizeBtn.addActionListener(e -> runNotarize());
        saveLastReceiptBtn.addActionListener(e -> {
            if (lastReceipt != null) saveReceiptDialog(lastReceipt);
        });
        copyShaBtn.addActionListener(e -> {
            if (lastReceipt != null) copyToClipboard(lastReceipt.getSha256Hex());
        });
        copyCidBtn.addActionListener(e -> {
            if (lastCorrelationId != null) copyToClipboard(lastCorrelationId);
        });

        notarizeResultArea.setEditable(false);
        notarizeResultArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(notarizeResultArea);
        scroll.setBorder(BorderFactory.createTitledBorder("Kết quả nộp hồ sơ & Biên lai chứng thực"));

        panel.add(form, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildDocumentsTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        top.add(new JLabel("Trạng thái:"));
        top.add(statusFilter);
        top.add(new JLabel("Cỡ trang:"));
        pageSizeCombo.setSelectedItem(20);
        top.add(pageSizeCombo);
        top.add(refreshDocsBtn);

        docsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        docsTable.setAutoCreateRowSorter(true);
        JScrollPane tableScroll = new JScrollPane(docsTable);

        JPanel bottom = new JPanel(new BorderLayout(8, 6));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        JButton headBtn = new JButton("Kiểm tra HEAD");
        JButton downloadBtn = new JButton("Tải tệp (GET + Kiểm SHA-256)");
        JButton saveReceiptBtn = new JButton("Lưu biên lai (.json)");
        JButton detailBtn = new JButton("Xem chi tiết");
        actions.add(headBtn);
        actions.add(downloadBtn);
        actions.add(saveReceiptBtn);
        JButton shareBtn = new JButton("Tạo mã chia sẻ (Share Code)");
        actions.add(detailBtn);
        actions.add(shareBtn);
        shareBtn.addActionListener(e -> {
            int row = docsTable.getSelectedRow();
            if (row < 0) {
                JOptionPane.showMessageDialog(this, "Vui lòng chọn một hồ sơ trong bảng trước.", "Chưa chọn hồ sơ", JOptionPane.WARNING_MESSAGE);
                return;
            }
            String docId = String.valueOf(docsTable.getValueAt(row, 0));
            shareBtn.setEnabled(false);
            new javax.swing.SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    String url = client.getConfig().getServerUrl() + "/documents/" + docId + "/share-token";
                    java.net.http.HttpRequest httpReq = java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create(url))
                            .header("X-Api-Key", client.getConfig().getApiKey())
                            .header("Content-Type", "application/json")
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"ttlSeconds\":900}"))
                            .build();
                    java.net.http.HttpResponse<String> resp = java.net.http.HttpClient.newHttpClient()
                            .send(httpReq, java.net.http.HttpResponse.BodyHandlers.ofString());
                    if (resp.statusCode() != 200) {
                        throw new RuntimeException("HTTP " + resp.statusCode() + ": " + resp.body());
                    }
                    return resp.body();
                }

                @Override
                protected void done() {
                    shareBtn.setEnabled(true);
                    try {
                        String body = get();
                        com.google.gson.JsonObject obj = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
                        String code = obj.get("shareCode").getAsString();
                        String exp = obj.get("expiresAtIso").getAsString();
                        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                                .setContents(new java.awt.datatransfer.StringSelection(code), null);
                        JOptionPane.showMessageDialog(
                                RequesterFrame.this,
                                "Đã tạo mã chia sẻ cho " + docId + " (đã tự copy vào clipboard):\n\n"
                                        + "Mã chia sẻ: " + code + "\n"
                                        + "Hết hạn lúc: " + exp + " (15 phút)\n\n"
                                        + "Gửi mã này cho Verifier để tra cứu và tải bản lưu có ủy quyền.",
                                "Mã chia sẻ (Share Code)",
                                JOptionPane.INFORMATION_MESSAGE
                        );
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(RequesterFrame.this, ex.getMessage(), "Lỗi tạo mã chia sẻ", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        });

        JPanel paging = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        paging.add(prevPageBtn);
        paging.add(pageInfoLabel);
        paging.add(nextPageBtn);

        JPanel barRow = new JPanel(new BorderLayout(8, 0));
        downloadBar.setStringPainted(true);
        downloadBar.setPreferredSize(new Dimension(260, 22));
        barRow.add(downloadBar, BorderLayout.WEST);
        barRow.add(downloadStatusLabel, BorderLayout.CENTER);

        bottom.add(actions, BorderLayout.WEST);
        bottom.add(paging, BorderLayout.EAST);
        bottom.add(barRow, BorderLayout.SOUTH);

        refreshDocsBtn.addActionListener(e -> { currentPage = 0; refreshDocuments(); });
        statusFilter.addActionListener(e -> { currentPage = 0; refreshDocuments(); });
        pageSizeCombo.addActionListener(e -> { currentPage = 0; refreshDocuments(); });
        prevPageBtn.addActionListener(e -> {
            if (currentPage > 0) { currentPage--; refreshDocuments(); }
        });
        nextPageBtn.addActionListener(e -> {
            if (currentPage + 1 < totalPages) { currentPage++; refreshDocuments(); }
        });
        headBtn.addActionListener(e -> runHeadSelected());
        downloadBtn.addActionListener(e -> runDownloadSelected());
        saveReceiptBtn.addActionListener(e -> {
            LedgerEntryDTO eDto = getSelectedEntry();
            if (eDto != null) saveReceiptDialog(eDto.toNotaryReceiptDTO());
        });
        detailBtn.addActionListener(e -> showEntryDetail(getSelectedEntry()));

        panel.add(top, BorderLayout.NORTH);
        panel.add(tableScroll, BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        return panel;
    }

    private void checkHealth() {
        healthBadge.setText("Đang kiểm tra...");
        healthBadge.setBackground(new Color(220, 232, 250));
        new SwingWorker<SoaHttpClient.HealthInfo, Void>() {
            @Override protected SoaHttpClient.HealthInfo doInBackground() throws Exception {
                return client.checkHealth();
            }
            @Override protected void done() {
                try {
                    SoaHttpClient.HealthInfo info = get();
                    healthBadge.setText(info.status() + " v" + info.apiVersion());
                    healthBadge.setBackground(new Color(204, 240, 214));
                    healthBadge.setToolTipText("CID=" + info.correlationId() + " | " + info.timestampIso());
                } catch (Exception ex) {
                    healthBadge.setText("LỖI KẾT NỐI");
                    healthBadge.setBackground(new Color(250, 210, 210));
                    healthBadge.setToolTipText(ex.getMessage());
                }
            }
        }.execute();
    }

    private void pickFile() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            selectedFile = fc.getSelectedFile().toPath();
            filePathField.setText(selectedFile.toString());
            try {
                long size = Files.size(selectedFile);
                fileSizeLabel.setText("Kích thước: " + FormatUtils.formatBytes(size) + " (" + size + " B)");
            } catch (Exception ex) {
                fileSizeLabel.setText("Kích thước: lỗi đọc");
            }
        }
    }

    private void runNotarize() {
        if (selectedFile == null || !Files.isRegularFile(selectedFile)) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn tệp hợp lệ trước.", "Thiếu tệp", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String author = authorField.getText().trim();
        if (author.contains("|") || author.length() > 120) {
            JOptionPane.showMessageDialog(this, "author không được chứa '|' và tối đa 120 ký tự.", "Dữ liệu không hợp lệ", JOptionPane.WARNING_MESSAGE);
            return;
        }

        notarizeBtn.setEnabled(false);
        chooseFileBtn.setEnabled(false);
        saveLastReceiptBtn.setEnabled(false);
        copyShaBtn.setEnabled(false);
        copyCidBtn.setEnabled(false);
        uploadBar.setValue(0);
        uploadStatusLabel.setText("Đang upload...");
        notarizeResultArea.setText("Đang stream tệp lên Gateway...\n");

        new SwingWorker<SoaHttpClient.NotarizeCallResult, Void>() {
            @Override protected SoaHttpClient.NotarizeCallResult doInBackground() throws Exception {
                return client.notarizeFile(selectedFile, author, (done, total) -> {
                    int pct = total > 0 ? (int) Math.min(100, (done * 100L) / total) : 0;
                    SwingUtilities.invokeLater(() -> {
                        uploadBar.setValue(pct);
                        uploadStatusLabel.setText(FormatUtils.formatBytes(done) + " / " + FormatUtils.formatBytes(total));
                    });
                });
            }

            @Override protected void done() {
                notarizeBtn.setEnabled(true);
                chooseFileBtn.setEnabled(true);
                try {
                    SoaHttpClient.NotarizeCallResult res = get();
                    lastCorrelationId = res.correlationId();
                    copyCidBtn.setEnabled(lastCorrelationId != null);
                    StringBuilder sb = new StringBuilder();
                    sb.append("HTTP Status    : ").append(res.httpStatus()).append('\n');
                    sb.append("Correlation ID : ").append(FormatUtils.safe(res.correlationId())).append('\n');
                    if (res.response() != null) {
                        NotarizeResponseDTO body = res.response();
                        sb.append("Trạng thái     : ").append(FormatUtils.safe(body.getStatus())).append('\n');
                        sb.append("Dung lượng     : ").append(FormatUtils.formatBytes(body.getFileSizeBytes())).append('\n');
                        if (body.getReceipt() != null) {
                            lastReceipt = body.getReceipt();
                            saveLastReceiptBtn.setEnabled(true);
                            copyShaBtn.setEnabled(true);
                            sb.append("\n--- BIÊN LAI CHỨNG THỰC (RSA-2048) ---\n");
                            sb.append("Số chứng thực  : ").append(FormatUtils.safe(lastReceipt.getCertificateId())).append('\n');
                            sb.append("Mã hồ sơ       : ").append(FormatUtils.safe(lastReceipt.getDocId())).append('\n');
                            sb.append("Tên tệp        : ").append(FormatUtils.safe(lastReceipt.getFileName())).append('\n');
                            sb.append("Tác giả        : ").append(FormatUtils.safe(lastReceipt.getAuthor())).append('\n');
                            sb.append("Thời điểm cấp  : ").append(FormatUtils.safe(lastReceipt.getTimestampIso())).append('\n');
                            sb.append("SHA-256        : ").append(FormatUtils.safe(lastReceipt.getSha256Hex())).append('\n');
                            sb.append("Chữ ký RSA B64 : ").append(FormatUtils.safe(lastReceipt.getRsaSignatureBase64())).append('\n');
                        } else {
                            lastReceipt = null;
                        }
                        uploadStatusLabel.setText(res.isSuccess() ? "Thành công (" + body.getStatus() + ")" : "HTTP " + res.httpStatus() + " (" + body.getStatus() + ")");
                        if (res.isSuccess()) {
                            uploadBar.setValue(100);
                            currentPage = 0;
                            refreshDocuments();
                        }
                    } else if (res.error() != null) {
                        lastReceipt = null;
                        sb.append("Mã lỗi         : ").append(FormatUtils.safe(res.error().getErrorCode())).append('\n');
                        sb.append("Thông báo      : ").append(FormatUtils.safe(res.error().getMessage())).append('\n');
                        uploadStatusLabel.setText("Lỗi HTTP " + res.httpStatus() + " (" + res.error().getErrorCode() + ")");
                    } else {
                        lastReceipt = null;
                        sb.append("\nRaw Body:\n").append(FormatUtils.safe(res.rawBody()));
                        uploadStatusLabel.setText("HTTP " + res.httpStatus());
                    }
                    notarizeResultArea.setText(sb.toString());
                    notarizeResultArea.setCaretPosition(0);
                } catch (Exception ex) {
                    uploadStatusLabel.setText("Lỗi kết nối");
                    notarizeResultArea.setText("Lỗi khi nộp hồ sơ: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void refreshDocuments() {
        String st = "ALL".equals(statusFilter.getSelectedItem()) ? null : String.valueOf(statusFilter.getSelectedItem());
        int size = (Integer) pageSizeCombo.getSelectedItem();
        refreshDocsBtn.setEnabled(false);

        new SwingWorker<PageResponse<LedgerEntryDTO>, Void>() {
            @Override protected PageResponse<LedgerEntryDTO> doInBackground() throws Exception {
                return client.listMyDocuments(st, currentPage, size);
            }

            @Override protected void done() {
                refreshDocsBtn.setEnabled(true);
                try {
                    PageResponse<LedgerEntryDTO> page = get();
                    currentEntries = page.getItems() != null ? page.getItems() : new ArrayList<>();
                    totalPages = page.getTotalPages();
                    docsModel.setRowCount(0);
                    for (LedgerEntryDTO e : currentEntries) {
                        docsModel.addRow(new Object[]{
                                e.getDocId(),
                                e.getCertificateId(),
                                e.getFileName(),
                                FormatUtils.formatBytes(e.getFileSizeBytes()),
                                e.getStatus() != null ? e.getStatus().name() : "",
                                e.getTimestampIso(),
                                e.getCorrelationId(),
                                FormatUtils.shortHash(e.getSha256Hex())
                        });
                    }
                    int shownPage = totalPages == 0 ? 0 : (currentPage + 1);
                    pageInfoLabel.setText("Trang " + shownPage + " / " + totalPages + " (Tổng: " + page.getTotalElements() + ")");
                    prevPageBtn.setEnabled(currentPage > 0);
                    nextPageBtn.setEnabled(currentPage + 1 < totalPages);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(RequesterFrame.this, ex.getMessage(), "Lỗi tải danh sách", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private LedgerEntryDTO getSelectedEntry() {
        int viewRow = docsTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một tài liệu trong bảng.", "Chưa chọn", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        int modelRow = docsTable.convertRowIndexToModel(viewRow);
        if (modelRow < 0 || modelRow >= currentEntries.size()) return null;
        return currentEntries.get(modelRow);
    }

    private void runHeadSelected() {
        LedgerEntryDTO entry = getSelectedEntry();
        if (entry == null) return;
        downloadStatusLabel.setText("Đang gọi HEAD " + entry.getDocId() + "...");
        new SwingWorker<SoaHttpClient.HeadDownloadInfo, Void>() {
            @Override protected SoaHttpClient.HeadDownloadInfo doInBackground() throws Exception {
                return client.headDownload(entry.getDocId());
            }
            @Override protected void done() {
                try {
                    SoaHttpClient.HeadDownloadInfo h = get();
                    downloadStatusLabel.setText("HEAD OK: " + FormatUtils.formatBytes(h.contentLength()));
                    String msg = "Document ID   : " + h.docId()
                            + "\nTrạng thái CT : " + h.certificateStatus()
                            + "\nContent-Length: " + h.contentLength() + " B (" + FormatUtils.formatBytes(h.contentLength()) + ")"
                            + "\nETag          : " + h.etag()
                            + "\nX-File-SHA256 : " + h.sha256Hex()
                            + "\nTên gợi ý     : " + h.suggestedFileName()
                            + "\nDisposition   : " + h.contentDisposition()
                            + "\nCID           : " + h.correlationId();
                    JOptionPane.showMessageDialog(RequesterFrame.this, msg, "HEAD Metadata - " + h.docId(), JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    downloadStatusLabel.setText("Lỗi HEAD");
                    JOptionPane.showMessageDialog(RequesterFrame.this, ex.getMessage(), "Lỗi HEAD", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void runDownloadSelected() {
        LedgerEntryDTO entry = getSelectedEntry();
        if (entry == null) return;
        String suggested = FormatUtils.sanitizeLocalFileName(entry.getFileName(), entry.getDocId() + ".bin");
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(suggested));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path dest = fc.getSelectedFile().toPath();

        downloadBar.setValue(0);
        downloadStatusLabel.setText("Đang tải " + entry.getDocId() + "...");

        new SwingWorker<SoaHttpClient.DownloadResult, Void>() {
            @Override protected SoaHttpClient.DownloadResult doInBackground() throws Exception {
                return client.downloadDocument(entry.getDocId(), dest, (done, total) -> {
                    int pct = total > 0 ? (int) Math.min(100, (done * 100L) / total) : 0;
                    SwingUtilities.invokeLater(() -> {
                        downloadBar.setValue(pct);
                        downloadStatusLabel.setText("Đang tải: " + FormatUtils.formatBytes(done)
                                + (total > 0 ? " / " + FormatUtils.formatBytes(total) : ""));
                    });
                });
            }
            @Override protected void done() {
                try {
                    SoaHttpClient.DownloadResult res = get();
                    downloadBar.setValue(100);
                    String status = res.hashMatched() ? "KHỚP SHA-256" : "CẢNH BÁO: LỆCH SHA-256";
                    downloadStatusLabel.setText("Hoàn tất - " + status);
                    String msg = "Đã lưu tệp    : " + res.savedPath()
                            + "\nDung lượng    : " + FormatUtils.formatBytes(res.bytesWritten())
                            + "\nSHA-256 server: " + res.info().sha256Hex()
                            + "\nSHA-256 local : " + res.computedSha256()
                            + "\nKiểm toàn vẹn : " + status;
                    JOptionPane.showMessageDialog(RequesterFrame.this, msg, "Kết quả tải về",
                            res.hashMatched() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                } catch (Exception ex) {
                    downloadStatusLabel.setText("Lỗi tải về");
                    JOptionPane.showMessageDialog(RequesterFrame.this, ex.getMessage(), "Lỗi tải tệp", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void showEntryDetail(LedgerEntryDTO e) {
        if (e == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append("Số chứng thực  : ").append(FormatUtils.safe(e.getCertificateId())).append('\n');
        sb.append("Mã hồ sơ       : ").append(FormatUtils.safe(e.getDocId())).append('\n');
        sb.append("Mã tra cứu CID : ").append(FormatUtils.safe(e.getCorrelationId())).append('\n');
        sb.append("Tên tệp        : ").append(FormatUtils.safe(e.getFileName())).append('\n');
        sb.append("Dung lượng     : ").append(FormatUtils.formatBytes(e.getFileSizeBytes())).append('\n');
        sb.append("Tác giả        : ").append(FormatUtils.safe(e.getAuthor())).append('\n');
        sb.append("Trạng thái     : ").append(e.getStatus()).append('\n');
        sb.append("Thời điểm ký   : ").append(FormatUtils.safe(e.getTimestampIso())).append('\n');
        sb.append("SHA-256        : ").append(FormatUtils.safe(e.getSha256Hex())).append('\n');
        sb.append("Signature B64  : ").append(FormatUtils.safe(e.getRsaSignatureBase64())).append('\n');
        if (e.getRevokedAtIso() != null) {
            sb.append("\n--- THU HỒI ---\n");
            sb.append("Revoked At     : ").append(e.getRevokedAtIso()).append('\n');
            sb.append("Revoked By     : ").append(FormatUtils.safe(e.getRevokedBy())).append('\n');
            sb.append("Lý do          : ").append(FormatUtils.safe(e.getRevocationReason())).append('\n');
        }
        JTextArea ta = new JTextArea(sb.toString(), 18, 68);
        ta.setEditable(false);
        ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JOptionPane.showMessageDialog(this, new JScrollPane(ta), "Chi tiết - " + e.getDocId(), JOptionPane.INFORMATION_MESSAGE);
    }

    private void saveReceiptDialog(NotaryReceiptDTO receipt) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(FormatUtils.sanitizeLocalFileName(receipt.getCertificateId() + ".receipt.json", "receipt.json")));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            OfflineCryptoVerifier.saveReceiptFile(fc.getSelectedFile().toPath(), receipt);
            JOptionPane.showMessageDialog(this, "Đã lưu biên lai tại:\n" + fc.getSelectedFile().getAbsolutePath(),
                    "Lưu thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi lưu biên lai", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void copyToClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }
}

