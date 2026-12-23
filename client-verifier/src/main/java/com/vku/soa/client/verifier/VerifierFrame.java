package com.vku.soa.client.verifier;

import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.crypto.OfflineCryptoVerifier;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.BatchVerifyRequestDTO;
import com.vku.soa.contract.dto.BatchVerifyResponseDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;
import com.vku.soa.contract.dto.SignedCrlSnapshotDTO;
import com.vku.soa.contract.dto.VerificationStatus;
import com.vku.soa.contract.dto.VerifyResultDTO;

import javax.swing.BorderFactory;
import javax.swing.JButton;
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
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class VerifierFrame extends JFrame {
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");

    private final SoaHttpClient client;
    private final ClientConfig config;

    private final JLabel healthBadge = new JLabel("Chưa kiểm tra");
    private final JLabel crlBannerLabel = new JLabel("CRL Cache: đang nạp...");
    private final JLabel offlineCrlMetaLabel = new JLabel("Chưa có dữ liệu CRL cache.");
    private final JLabel offlinePubKeyMetaLabel = new JLabel("Chưa có Public Key cache.");

    private PublicKeyInfoDTO cachedPubKey;
    private SignedCrlSnapshotDTO cachedCrl;

    // Tab 1: Single Online Verify
    private Path onlineFile;
    private final JTextField onlineFileField = new JTextField();
    private final JTextField onlineHashField = new JTextField();
    private final JProgressBar onlineBar = new JProgressBar(0, 100);
    private final JLabel onlineVerdictBadge = new JLabel("CHỜ XÁC MINH");
    private final JTextArea onlineResultArea = new JTextArea();
    private final JButton saveOnlineReceiptBtn = new JButton("Lưu biên lai (.json)");
    private NotaryReceiptDTO lastVerifiedReceipt;

    // Tab 2: Batch Verify
    private final List<BatchVerifyRequestDTO.Item> batchItems = new ArrayList<>();
    private final DefaultTableModel batchInputModel = new DefaultTableModel(new String[]{"Nhãn (clientRef)", "SHA-256"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel batchResultModel = new DefaultTableModel(
            new String[]{"Nhãn", "SHA-256", "Trạng thái", "Authentic", "Doc ID", "Certificate ID", "Revoked At"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JLabel batchSummaryLabel = new JLabel("Danh sách: 0 mục (tối đa 100)");
    private final JProgressBar batchBar = new JProgressBar(0, 100);
    private BatchVerifyResponseDTO lastBatchResponse;

    // Tab 3: Offline Verify
    private Path offlineFile;
    private Path offlineReceiptFile;
    private final JTextField offlineFileField = new JTextField();
    private final JTextField offlineReceiptField = new JTextField();
    private final JProgressBar offlineBar = new JProgressBar(0, 100);
    private final JLabel offlineVerdictBadge = new JLabel("CHỜ XÁC MINH OFFLINE");
    private final JTextArea offlineResultArea = new JTextArea();

    public VerifierFrame(SoaHttpClient client) {
        super("SOA Notary - Verifier (" + client.getConfig().getDisplayName() + ")");
        this.client = client;
        this.config = client.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1100, 720);
        setMinimumSize(new Dimension(920, 580));
        setLocationRelativeTo(null);

        setLayout(new BorderLayout(8, 8));
        JPanel north = new JPanel(new BorderLayout());
        north.add(buildHeader(), BorderLayout.NORTH);
        north.add(buildCrlBanner(), BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Xác minh đơn (Online)", buildOnlineTab());
        tabs.addTab("Xác minh hàng loạt (Batch)", buildBatchTab());
        tabs.addTab("Xác minh Offline (Public Key + CRL)", buildOfflineTab());
        tabs.addTab("Tra cứu bằng Share Code", buildShareCodeTab());
        add(tabs, BorderLayout.CENTER);

        loadLocalCaches();
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(12, 4));
        p.setBorder(new EmptyBorder(10, 14, 6, 14));
        p.setBackground(new Color(240, 248, 244));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JLabel role = new JLabel("VERIFIER");
        role.setOpaque(true);
        role.setBackground(new Color(24, 134, 75));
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

    private JPanel buildCrlBanner() {
        JPanel p = new JPanel(new BorderLayout(10, 2));
        p.setBorder(new EmptyBorder(5, 14, 6, 14));
        p.setBackground(new Color(252, 247, 232));

        crlBannerLabel.setFont(crlBannerLabel.getFont().deriveFont(Font.BOLD, 12f));
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btns.setOpaque(false);
        JButton syncBtn = new JButton("Đồng bộ Public Key & CRL");
        JButton openCacheBtn = new JButton("Mở thư mục cache");
        syncBtn.addActionListener(e -> syncKeyAndCrl());
        openCacheBtn.addActionListener(e -> openCacheDir());
        btns.add(syncBtn);
        btns.add(openCacheBtn);

        p.add(crlBannerLabel, BorderLayout.CENTER);
        p.add(btns, BorderLayout.EAST);
        return p;
    }

    private JPanel buildOnlineTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Kiểm tra Online qua Gateway (/api/v2/verify)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 6, 5, 6);
        g.fill = GridBagConstraints.HORIZONTAL;

        onlineFileField.setEditable(false);
        JButton pickBtn = new JButton("Chọn tệp...");
        JButton verifyFileBtn = new JButton("Verify theo tệp");
        JButton verifyHashBtn = new JButton("Verify theo SHA-256");
        saveOnlineReceiptBtn.setEnabled(false);

        g.gridx = 0; g.gridy = 0; g.weightx = 0;
        form.add(new JLabel("Tệp cần kiểm:"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(onlineFileField, g);
        g.gridx = 2; g.weightx = 0;
        form.add(pickBtn, g);
        g.gridx = 3;
        form.add(verifyFileBtn, g);

        g.gridx = 0; g.gridy = 1; g.weightx = 0;
        form.add(new JLabel("Hoặc SHA-256:"), g);
        g.gridx = 1; g.gridwidth = 2; g.weightx = 1;
        form.add(onlineHashField, g);
        g.gridx = 3; g.gridwidth = 1; g.weightx = 0;
        form.add(verifyHashBtn, g);

        g.gridx = 0; g.gridy = 2; g.gridwidth = 2; g.weightx = 1;
        onlineBar.setStringPainted(true);
        form.add(onlineBar, g);
        g.gridx = 2; g.gridwidth = 1; g.weightx = 0;
        onlineVerdictBadge.setOpaque(true);
        onlineVerdictBadge.setBackground(new Color(220, 224, 230));
        onlineVerdictBadge.setFont(onlineVerdictBadge.getFont().deriveFont(Font.BOLD));
        onlineVerdictBadge.setBorder(new EmptyBorder(4, 10, 4, 10));
        form.add(onlineVerdictBadge, g);
        g.gridx = 3;
        form.add(saveOnlineReceiptBtn, g);

        pickBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                onlineFile = fc.getSelectedFile().toPath();
                onlineFileField.setText(onlineFile.toString());
            }
        });
        verifyFileBtn.addActionListener(e -> runOnlineVerifyFile());
        verifyHashBtn.addActionListener(e -> runOnlineVerifyHash());
        saveOnlineReceiptBtn.addActionListener(e -> {
            if (lastVerifiedReceipt != null) saveReceiptDialog(lastVerifiedReceipt);
        });

        onlineResultArea.setEditable(false);
        onlineResultArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(onlineResultArea);
        scroll.setBorder(BorderFactory.createTitledBorder("Chi tiết xác minh Online"));

        panel.add(form, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildBatchTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        JButton addFilesBtn = new JButton("Thêm nhiều tệp (băm SHA-256 local)");
        JButton pasteHashesBtn = new JButton("Dán danh sách hash");
        JButton clearBtn = new JButton("Xóa danh sách");
        JButton runBatchBtn = new JButton("Gửi Batch Verify");
        runBatchBtn.setFont(runBatchBtn.getFont().deriveFont(Font.BOLD));
        JButton exportCsvBtn = new JButton("Xuất CSV");
        toolbar.add(addFilesBtn);
        toolbar.add(pasteHashesBtn);
        toolbar.add(clearBtn);
        toolbar.add(runBatchBtn);
        toolbar.add(exportCsvBtn);

        JTable inputTable = new JTable(batchInputModel);
        JScrollPane inScroll = new JScrollPane(inputTable);
        inScroll.setBorder(BorderFactory.createTitledBorder("Đầu vào Batch (tối đa 100 mục)"));
        inScroll.setPreferredSize(new Dimension(0, 180));

        JTable resTable = new JTable(batchResultModel);
        resTable.setAutoCreateRowSorter(true);
        JScrollPane resScroll = new JScrollPane(resTable);
        resScroll.setBorder(BorderFactory.createTitledBorder("Kết quả Batch Verify"));

        JPanel center = new JPanel(new BorderLayout(8, 8));
        center.add(inScroll, BorderLayout.NORTH);
        center.add(resScroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(10, 0));
        batchBar.setStringPainted(true);
        batchBar.setPreferredSize(new Dimension(240, 22));
        bottom.add(batchBar, BorderLayout.WEST);
        bottom.add(batchSummaryLabel, BorderLayout.CENTER);

        addFilesBtn.addActionListener(e -> addBatchFiles());
        pasteHashesBtn.addActionListener(e -> pasteBatchHashes());
        clearBtn.addActionListener(e -> {
            batchItems.clear();
            batchInputModel.setRowCount(0);
            batchResultModel.setRowCount(0);
            lastBatchResponse = null;
            batchBar.setValue(0);
            batchSummaryLabel.setText("Danh sách: 0 mục (tối đa 100)");
        });
        runBatchBtn.addActionListener(e -> runBatchVerify());
        exportCsvBtn.addActionListener(e -> exportBatchCsv());

        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(center, BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildOfflineTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel cacheBox = new JPanel(new GridBagLayout());
        cacheBox.setBorder(BorderFactory.createTitledBorder("Thông tin bản chụp Offline (Public Key & CRL Timestamp)"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        JButton reloadCacheBtn = new JButton("Nạp lại từ cache");
        JButton loadPubFileBtn = new JButton("Chọn Public Key JSON...");
        JButton loadCrlFileBtn = new JButton("Chọn CRL JSON...");
        reloadCacheBtn.addActionListener(e -> loadLocalCaches());
        loadPubFileBtn.addActionListener(e -> pickPublicKeyFile());
        loadCrlFileBtn.addActionListener(e -> pickCrlFile());

        c.gridx = 0; c.gridy = 0; c.weightx = 1; c.gridwidth = 3;
        cacheBox.add(offlinePubKeyMetaLabel, c);
        c.gridy = 1;
        offlineCrlMetaLabel.setFont(offlineCrlMetaLabel.getFont().deriveFont(Font.BOLD));
        cacheBox.add(offlineCrlMetaLabel, c);
        c.gridy = 2; c.gridwidth = 1; c.weightx = 0;
        cacheBox.add(reloadCacheBtn, c);
        c.gridx = 1;
        cacheBox.add(loadPubFileBtn, c);
        c.gridx = 2;
        cacheBox.add(loadCrlFileBtn, c);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Kiểm tra không cần mạng (SHA-256 + RSA-2048 + CRL cục bộ)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 6, 5, 6);
        g.fill = GridBagConstraints.HORIZONTAL;

        offlineFileField.setEditable(false);
        offlineReceiptField.setEditable(false);
        JButton pickFileBtn = new JButton("Chọn tệp...");
        JButton pickReceiptBtn = new JButton("Chọn biên lai JSON...");
        JButton verifyOfflineBtn = new JButton("Xác minh Offline");
        verifyOfflineBtn.setFont(verifyOfflineBtn.getFont().deriveFont(Font.BOLD));

        g.gridx = 0; g.gridy = 0; g.weightx = 0;
        form.add(new JLabel("Tệp tài liệu:"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(offlineFileField, g);
        g.gridx = 2; g.weightx = 0;
        form.add(pickFileBtn, g);

        g.gridx = 0; g.gridy = 1; g.weightx = 0;
        form.add(new JLabel("Biên lai JSON:"), g);
        g.gridx = 1; g.weightx = 1;
        form.add(offlineReceiptField, g);
        g.gridx = 2; g.weightx = 0;
        form.add(pickReceiptBtn, g);

        g.gridx = 0; g.gridy = 2; g.gridwidth = 1; g.weightx = 0;
        form.add(verifyOfflineBtn, g);
        g.gridx = 1; g.weightx = 1;
        offlineBar.setStringPainted(true);
        form.add(offlineBar, g);
        g.gridx = 2; g.weightx = 0;
        offlineVerdictBadge.setOpaque(true);
        offlineVerdictBadge.setBackground(new Color(220, 224, 230));
        offlineVerdictBadge.setFont(offlineVerdictBadge.getFont().deriveFont(Font.BOLD));
        offlineVerdictBadge.setBorder(new EmptyBorder(4, 10, 4, 10));
        form.add(offlineVerdictBadge, g);

        pickFileBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                offlineFile = fc.getSelectedFile().toPath();
                offlineFileField.setText(offlineFile.toString());
            }
        });
        pickReceiptBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                offlineReceiptFile = fc.getSelectedFile().toPath();
                offlineReceiptField.setText(offlineReceiptFile.toString());
            }
        });
        verifyOfflineBtn.addActionListener(e -> runOfflineVerify());

        JPanel topStack = new JPanel(new BorderLayout(8, 8));
        topStack.add(cacheBox, BorderLayout.NORTH);
        topStack.add(form, BorderLayout.CENTER);

        offlineResultArea.setEditable(false);
        offlineResultArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(offlineResultArea);
        scroll.setBorder(BorderFactory.createTitledBorder("Kết quả kiểm tra Offline"));

        panel.add(topStack, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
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
                    healthBadge.setToolTipText(ex.getMessage());
                }
            }
        }.execute();
    }

    private void loadLocalCaches() {
        try {
            cachedPubKey = OfflineCryptoVerifier.loadPublicKeyCache(config.getPublicKeyCachePath());
        } catch (Exception ex) {
            cachedPubKey = null;
        }
        try {
            cachedCrl = OfflineCryptoVerifier.loadCrlCache(config.getCrlCachePath());
        } catch (Exception ex) {
            cachedCrl = null;
        }
        updateCacheLabels();
    }

    private void syncKeyAndCrl() {
        crlBannerLabel.setText("Đang đồng bộ Public Key & CRL từ Gateway...");
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                cachedPubKey = client.fetchAndCachePublicKey();
                cachedCrl = client.fetchAndCacheCrlSnapshot();
                return null;
            }
            @Override protected void done() {
                try {
                    get();
                    updateCacheLabels();
                } catch (Exception ex) {
                    updateCacheLabels();
                    JOptionPane.showMessageDialog(VerifierFrame.this, ex.getMessage(), "Lỗi đồng bộ", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void pickPublicKeyFile() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            cachedPubKey = OfflineCryptoVerifier.loadPublicKeyCache(fc.getSelectedFile().toPath());
            OfflineCryptoVerifier.savePublicKeyCache(config.getPublicKeyCachePath(), cachedPubKey);
            updateCacheLabels();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Tệp Public Key không hợp lệ: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void pickCrlFile() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            cachedCrl = OfflineCryptoVerifier.loadCrlCache(fc.getSelectedFile().toPath());
            OfflineCryptoVerifier.saveCrlCache(config.getCrlCachePath(), cachedCrl);
            updateCacheLabels();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Tệp CRL JSON không hợp lệ: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateCacheLabels() {
        if (cachedPubKey != null) {
            offlinePubKeyMetaLabel.setText("Public Key: " + FormatUtils.safe(cachedPubKey.getAlgorithm())
                    + " | keyId=" + FormatUtils.safe(cachedPubKey.getKeyId())
                    + " | Path: " + config.getPublicKeyCachePath());
        } else {
            offlinePubKeyMetaLabel.setText("Public Key: CHƯA CÓ (nhấn 'Đồng bộ Public Key & CRL' hoặc chọn file JSON).");
        }

        if (cachedCrl != null) {
            boolean sigOk = false;
            String sigText = "chưa có Public Key để kiểm chữ ký";
            if (cachedPubKey != null) {
                try {
                    sigOk = OfflineCryptoVerifier.verifyCrlSnapshot(cachedPubKey, cachedCrl);
                    sigText = sigOk ? "CHỮ KÝ HỢP LỆ" : "CHỮ KÝ KHÔNG HỢP LỆ";
                } catch (Exception e) {
                    sigText = "lỗi kiểm chữ ký";
                }
            }
            int count = cachedCrl.getEntries() != null ? cachedCrl.getEntries().size() : 0;
            String summary = "CRL Cache: v" + cachedCrl.getVersion()
                    + " | Phát hành (issuedAtIso): " + FormatUtils.safe(cachedCrl.getIssuedAtIso())
                    + " | Thu hồi: " + count + " mục | " + sigText;
            crlBannerLabel.setText(summary);
            offlineCrlMetaLabel.setText(summary + " | Path: " + config.getCrlCachePath());
            offlineCrlMetaLabel.setForeground(cachedPubKey != null && !sigOk ? new Color(180, 30, 30) : new Color(30, 90, 40));
        } else {
            crlBannerLabel.setText("CRL Cache: CHƯA CÓ BẢN CHỤP (khi offline sẽ không kiểm được trạng thái thu hồi)");
            offlineCrlMetaLabel.setText("CRL Cache: CHƯA CÓ.");
            offlineCrlMetaLabel.setForeground(new Color(140, 90, 0));
        }
    }

    private void runOnlineVerifyFile() {
        if (onlineFile == null || !Files.isRegularFile(onlineFile)) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn tệp cần kiểm tra.", "Thiếu tệp", JOptionPane.WARNING_MESSAGE);
            return;
        }
        onlineBar.setValue(0);
        saveOnlineReceiptBtn.setEnabled(false);
        new SwingWorker<VerifyResultDTO, Void>() {
            @Override protected VerifyResultDTO doInBackground() throws Exception {
                return client.verifyByFile(onlineFile, (done, total) -> {
                    int pct = total > 0 ? (int) Math.min(100, (done * 100L) / total) : 0;
                    SwingUtilities.invokeLater(() -> onlineBar.setValue(pct));
                });
            }
            @Override protected void done() {
                try {
                    onlineBar.setValue(100);
                    showOnlineResult(get());
                } catch (Exception ex) {
                    applyVerdictBadge(onlineVerdictBadge, null, "LỖI");
                    onlineResultArea.setText("Lỗi xác minh online: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void runOnlineVerifyHash() {
        String hash = onlineHashField.getText().trim();
        if (!SHA256_PATTERN.matcher(hash).matches()) {
            JOptionPane.showMessageDialog(this, "SHA-256 phải gồm đúng 64 ký tự hex.", "Sai định dạng", JOptionPane.WARNING_MESSAGE);
            return;
        }
        saveOnlineReceiptBtn.setEnabled(false);
        new SwingWorker<VerifyResultDTO, Void>() {
            @Override protected VerifyResultDTO doInBackground() throws Exception {
                return client.verifyByHash(hash);
            }
            @Override protected void done() {
                try {
                    showOnlineResult(get());
                } catch (Exception ex) {
                    applyVerdictBadge(onlineVerdictBadge, null, "LỖI");
                    onlineResultArea.setText("Lỗi xác minh hash: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void showOnlineResult(VerifyResultDTO vr) {
        applyVerdictBadge(onlineVerdictBadge, vr.getVerificationStatus(),
                vr.getVerificationStatus() != null ? vr.getVerificationStatus().name() : "UNKNOWN");
        lastVerifiedReceipt = vr.getReceipt();
        saveOnlineReceiptBtn.setEnabled(lastVerifiedReceipt != null);

        StringBuilder sb = new StringBuilder();
        sb.append("Trạng thái     : ").append(vr.getVerificationStatus()).append('\n');
        sb.append("Authentic      : ").append(vr.isAuthentic()).append('\n');
        sb.append("Signature Valid: ").append(vr.isSignatureValid()).append('\n');
        sb.append("Revoked        : ").append(vr.isRevoked()).append('\n');
        sb.append("CRL Version    : ").append(vr.getCrlVersion()).append('\n');
        sb.append("Index Status   : ").append(FormatUtils.safe(vr.getIndexStatus())).append('\n');
        sb.append("Document ID    : ").append(FormatUtils.safe(vr.getDocId())).append('\n');
        sb.append("SHA-256        : ").append(FormatUtils.safe(vr.getSha256Hex())).append('\n');
        sb.append("Correlation ID : ").append(FormatUtils.safe(vr.getCorrelationId())).append('\n');
        if (vr.getReceipt() != null) {
            NotaryReceiptDTO r = vr.getReceipt();
            sb.append("\n--- BIÊN LAI ---\n");
            sb.append("Số chứng thực  : ").append(FormatUtils.safe(r.getCertificateId())).append('\n');
            sb.append("Tên tệp        : ").append(FormatUtils.safe(r.getFileName())).append('\n');
            sb.append("Tác giả        : ").append(FormatUtils.safe(r.getAuthor())).append('\n');
            sb.append("Thời điểm cấp  : ").append(FormatUtils.safe(r.getTimestampIso())).append('\n');
        }
        if (vr.getRevocation() != null) {
            sb.append("\n--- THU HỒI ---\n");
            sb.append("Revoked At     : ").append(FormatUtils.safe(vr.getRevocation().getRevokedAtIso())).append('\n');
            sb.append("Số chứng thực  : ").append(FormatUtils.safe(vr.getRevocation().getCertificateId())).append('\n');
        }
        onlineResultArea.setText(sb.toString());
        onlineResultArea.setCaretPosition(0);
    }

    private void addBatchFiles() {
        JFileChooser fc = new JFileChooser();
        fc.setMultiSelectionEnabled(true);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File[] files = fc.getSelectedFiles();
        if (files == null || files.length == 0) return;

        int remaining = 100 - batchItems.size();
        if (remaining <= 0) {
            JOptionPane.showMessageDialog(this, "Đã đủ tối đa 100 mục.", "Giới hạn", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int take = Math.min(files.length, remaining);
        batchBar.setValue(0);
        batchSummaryLabel.setText("Đang băm SHA-256 " + take + " tệp cục bộ...");

        new SwingWorker<List<BatchVerifyRequestDTO.Item>, Void>() {
            @Override protected List<BatchVerifyRequestDTO.Item> doInBackground() throws Exception {
                List<BatchVerifyRequestDTO.Item> added = new ArrayList<>();
                for (int i = 0; i < take; i++) {
                    Path p = files[i].toPath();
                    String hash = OfflineCryptoVerifier.sha256Hex(p, null);
                    String name = p.getFileName() != null ? p.getFileName().toString() : ("file-" + (i + 1));
                    added.add(new BatchVerifyRequestDTO.Item(name, hash));
                    int pct = ((i + 1) * 100) / take;
                    SwingUtilities.invokeLater(() -> batchBar.setValue(pct));
                }
                return added;
            }
            @Override protected void done() {
                try {
                    for (BatchVerifyRequestDTO.Item item : get()) {
                        batchItems.add(item);
                        batchInputModel.addRow(new Object[]{item.getClientRef(), item.getSha256Hex()});
                    }
                    batchSummaryLabel.setText("Danh sách: " + batchItems.size() + " mục (tối đa 100)");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(VerifierFrame.this, ex.getMessage(), "Lỗi băm tệp", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void pasteBatchHashes() {
        JTextArea area = new JTextArea(12, 56);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        int ok = JOptionPane.showConfirmDialog(this, new JScrollPane(area),
                "Dán mỗi dòng: <sha256> hoặc <nhãn>,<sha256>", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;

        int added = 0;
        int skipped = 0;
        for (String rawLine : area.getText().split("\\R")) {
            if (batchItems.size() >= 100) { skipped++; continue; }
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String ref;
            String hash;
            int comma = line.indexOf(',');
            int pipe = line.indexOf('|');
            int sep = comma >= 0 ? comma : pipe;
            if (sep >= 0) {
                ref = line.substring(0, sep).trim();
                hash = line.substring(sep + 1).trim();
            } else {
                ref = "item-" + (batchItems.size() + 1);
                hash = line;
            }
            if (!SHA256_PATTERN.matcher(hash).matches()) {
                skipped++;
                continue;
            }
            BatchVerifyRequestDTO.Item item = new BatchVerifyRequestDTO.Item(ref, hash.toLowerCase(Locale.ROOT));
            batchItems.add(item);
            batchInputModel.addRow(new Object[]{item.getClientRef(), item.getSha256Hex()});
            added++;
        }
        batchSummaryLabel.setText("Đã thêm " + added + " mục (bỏ qua " + skipped + "). Tổng: " + batchItems.size());
    }

    private void runBatchVerify() {
        if (batchItems.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng thêm ít nhất 1 tệp hoặc hash.", "Danh sách rỗng", JOptionPane.WARNING_MESSAGE);
            return;
        }
        batchSummaryLabel.setText("Đang gọi /api/v2/verify/batch...");
        List<BatchVerifyRequestDTO.Item> snapshot = new ArrayList<>(batchItems);
        new SwingWorker<BatchVerifyResponseDTO, Void>() {
            @Override protected BatchVerifyResponseDTO doInBackground() throws Exception {
                return client.verifyBatch(snapshot);
            }
            @Override protected void done() {
                try {
                    BatchVerifyResponseDTO resp = get();
                    lastBatchResponse = resp;
                    batchResultModel.setRowCount(0);
                    if (resp.getResults() != null) {
                        for (BatchVerifyResponseDTO.ItemResult r : resp.getResults()) {
                            batchResultModel.addRow(new Object[]{
                                    r.getClientRef(),
                                    r.getSha256Hex(),
                                    r.getVerificationStatus() != null ? r.getVerificationStatus().name() : "",
                                    r.isAuthentic(),
                                    r.getDocId(),
                                    r.getCertificateId(),
                                    r.getRevokedAtIso()
                            });
                        }
                    }
                    BatchVerifyResponseDTO.Summary s = resp.getSummary();
                    if (s != null) {
                        batchSummaryLabel.setText("Tổng=" + s.getTotal()
                                + " | VALID=" + s.getValid()
                                + " | REVOKED=" + s.getRevoked()
                                + " | NOT_FOUND=" + s.getNotFound()
                                + " | INVALID_SIG=" + s.getInvalidSignature()
                                + " | CRL v" + resp.getCrlVersion()
                                + " | CID=" + resp.getCorrelationId());
                    }
                    batchBar.setValue(100);
                } catch (Exception ex) {
                    batchSummaryLabel.setText("Lỗi batch verify");
                    JOptionPane.showMessageDialog(VerifierFrame.this, ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void exportBatchCsv() {
        if (lastBatchResponse == null || lastBatchResponse.getResults() == null) {
            JOptionPane.showMessageDialog(this, "Chưa có kết quả batch để xuất.", "Trống", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("batch-verify-result.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        StringBuilder csv = new StringBuilder("clientRef,sha256Hex,verificationStatus,authentic,docId,receiptId,revokedAtIso\n");
        for (BatchVerifyResponseDTO.ItemResult r : lastBatchResponse.getResults()) {
            csv.append(csvEsc(r.getClientRef())).append(',')
               .append(csvEsc(r.getSha256Hex())).append(',')
               .append(csvEsc(r.getVerificationStatus() != null ? r.getVerificationStatus().name() : "")).append(',')
               .append(r.isAuthentic()).append(',')
               .append(csvEsc(r.getDocId())).append(',')
               .append(csvEsc(r.getCertificateId())).append(',')
               .append(csvEsc(r.getRevokedAtIso())).append('\n');
        }
        try {
            Files.writeString(fc.getSelectedFile().toPath(), csv.toString(), StandardCharsets.UTF_8);
            JOptionPane.showMessageDialog(this, "Đã xuất CSV: " + fc.getSelectedFile().getAbsolutePath());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi xuất CSV", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void runOfflineVerify() {
        if (cachedPubKey == null) {
            JOptionPane.showMessageDialog(this, "Chưa có Public Key JSON trong cache. Hãy đồng bộ online ít nhất 1 lần hoặc chọn tệp JSON.", "Thiếu Public Key", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (offlineFile == null || !Files.isRegularFile(offlineFile)) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn tệp tài liệu cần kiểm tra.", "Thiếu tệp", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (offlineReceiptFile == null || !Files.isRegularFile(offlineReceiptFile)) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn tệp biên lai JSON.", "Thiếu biên lai", JOptionPane.WARNING_MESSAGE);
            return;
        }

        offlineBar.setValue(0);
        PublicKeyInfoDTO pubSnap = cachedPubKey;
        SignedCrlSnapshotDTO crlSnap = cachedCrl;
        Path docPath = offlineFile;
        Path receiptPath = offlineReceiptFile;

        new SwingWorker<OfflineCryptoVerifier.OfflineVerifyReport, Void>() {
            @Override protected OfflineCryptoVerifier.OfflineVerifyReport doInBackground() throws Exception {
                NotaryReceiptDTO receipt = OfflineCryptoVerifier.loadReceiptFile(receiptPath);
                return OfflineCryptoVerifier.verifyFileOffline(docPath, receipt, pubSnap, crlSnap, (done, total) -> {
                    int pct = total > 0 ? (int) Math.min(100, (done * 100L) / total) : 0;
                    SwingUtilities.invokeLater(() -> offlineBar.setValue(pct));
                });
            }
            @Override protected void done() {
                try {
                    OfflineCryptoVerifier.OfflineVerifyReport rep = get();
                    offlineBar.setValue(100);
                    applyVerdictBadge(offlineVerdictBadge, rep.status(), rep.status().name() + " (OFFLINE)");
                    StringBuilder sb = new StringBuilder();
                    sb.append("CHẾ ĐỘ              : OFFLINE (không gọi mạng)\n");
                    sb.append("Kết luận            : ").append(rep.status()).append('\n');
                    sb.append("Thông báo           : ").append(rep.message()).append('\n');
                    sb.append("SHA-256 tính được   : ").append(rep.computedSha256()).append('\n');
                    sb.append("Khớp SHA-256        : ").append(rep.hashMatched()).append('\n');
                    sb.append("Chữ ký RSA biên lai : ").append(rep.receiptSignatureValid()).append('\n');
                    sb.append("Có cache CRL        : ").append(rep.crlAvailable()).append('\n');
                    sb.append("Chữ ký RSA CRL      : ").append(rep.crlSignatureValid()).append('\n');
                    sb.append("CRL Version         : ").append(rep.crlVersion() != null ? rep.crlVersion() : "N/A").append('\n');
                    sb.append("CRL Issued At (ISO) : ").append(rep.crlIssuedAtIso() != null ? rep.crlIssuedAtIso() : "CHƯA CÓ BẢN CHỤP").append('\n');
                    sb.append("Bị thu hồi (REVOKED): ").append(rep.revoked()).append('\n');
                    if (rep.revokedAtIso() != null) {
                        sb.append("Revoked At (ISO)    : ").append(rep.revokedAtIso()).append('\n');
                    }
                    sb.append("\nLưu ý: Kết quả thu hồi chỉ phản ánh trạng thái tới thời điểm issuedAtIso của CRL cache.");
                    offlineResultArea.setText(sb.toString());
                    offlineResultArea.setCaretPosition(0);
                } catch (Exception ex) {
                    applyVerdictBadge(offlineVerdictBadge, null, "LỖI OFFLINE");
                    offlineResultArea.setText("Lỗi xác minh offline: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void applyVerdictBadge(JLabel label, VerificationStatus status, String text) {
        label.setText(text);
        if (status == VerificationStatus.VALID) {
            label.setBackground(new Color(198, 240, 210));
        } else if (status == VerificationStatus.REVOKED) {
            label.setBackground(new Color(255, 224, 178));
        } else if (status == VerificationStatus.INVALID_SIGNATURE) {
            label.setBackground(new Color(252, 200, 200));
        } else {
            label.setBackground(new Color(224, 228, 235));
        }
    }

    private void openCacheDir() {
        try {
            Path dir = config.getCrlCachePath().toAbsolutePath().normalize().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
                Desktop.getDesktop().open(dir.toFile());
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Thư mục cache: " + config.getCrlCachePath().getParent(),
                    "Đường dẫn cache", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void saveReceiptDialog(NotaryReceiptDTO receipt) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(FormatUtils.sanitizeLocalFileName(receipt.getCertificateId() + ".receipt.json", "receipt.json")));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            OfflineCryptoVerifier.saveReceiptFile(fc.getSelectedFile().toPath(), receipt);
            JOptionPane.showMessageDialog(this, "Đã lưu biên lai: " + fc.getSelectedFile().getAbsolutePath());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi lưu biên lai", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String csvEsc(String v) {
        String s = v == null ? "" : v;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private JPanel buildShareCodeTab() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        top.add(new JLabel("Share Code:"));
        javax.swing.JTextField codeField = new javax.swing.JTextField(18);
        JButton lookupBtn = new JButton("Tra cứu");
        JButton dlBtn = new JButton("Tải bản lưu (Ủy quyền)");
        dlBtn.setEnabled(false);
        top.add(codeField);
        top.add(lookupBtn);
        top.add(dlBtn);

        javax.swing.JTextArea resultArea = new javax.swing.JTextArea();
        resultArea.setEditable(false);
        resultArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        resultArea.setText("Nhập mã chia sẻ (ví dụ: SH-XXXX-XXXX) do Requester gửi để tra cứu chứng nhận và tải bản lưu.");

        final String[] lastValidCode = { null };
        final String[] lastFileName = { "shared_document.bin" };

        lookupBtn.addActionListener(e -> {
            String code = codeField.getText().trim().toUpperCase();
            if (code.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Vui lòng nhập Share Code.", "Thiếu mã", JOptionPane.WARNING_MESSAGE);
                return;
            }
            lookupBtn.setEnabled(false);
            dlBtn.setEnabled(false);
            new javax.swing.SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    String url = client.getConfig().getServerUrl() + "/verify/shared/" + code;
                    java.net.http.HttpRequest httpReq = java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create(url))
                            .header("X-Api-Key", client.getConfig().getApiKey())
                            .GET()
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
                    lookupBtn.setEnabled(true);
                    try {
                        String body = get();
                        com.google.gson.JsonObject obj = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
                        lastValidCode[0] = code;
                        lastFileName[0] = obj.has("fileName") ? obj.get("fileName").getAsString() : "shared_document.bin";
                        dlBtn.setEnabled(true);
                        resultArea.setText(
                                "=== THÔNG TIN CHỨNG NHẬN (SHARE CODE HỢP LỆ) ===\n"
                                        + "Share Code     : " + code + "\n"
                                        + "Mã hồ sơ       : " + obj.get("docId").getAsString() + "\n"
                                        + "Số chứng thực  : " + obj.get("certificateId").getAsString() + "\n"
                                        + "Tên tệp        : " + lastFileName[0] + "\n"
                                        + "Dung lượng     : " + obj.get("fileSizeBytes").getAsLong() + " bytes\n"
                                        + "SHA-256        : " + obj.get("sha256Hex").getAsString() + "\n"
                                        + "Trạng thái     : " + obj.get("status").getAsString() + "\n"
                                        + "Thời điểm cấp  : " + obj.get("timestampIso").getAsString() + "\n"
                                        + "Mã hết hạn lúc : " + obj.get("expiresAtIso").getAsString() + "\n"
                        );
                    } catch (Exception ex) {
                        lastValidCode[0] = null;
                        resultArea.setText("Lỗi tra cứu Share Code:\n" + ex.getMessage());
                    }
                }
            }.execute();
        });

        dlBtn.addActionListener(e -> {
            if (lastValidCode[0] == null) return;
            javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
            chooser.setSelectedFile(new java.io.File(lastFileName[0]));
            if (chooser.showSaveDialog(this) != javax.swing.JFileChooser.APPROVE_OPTION) return;
            java.io.File dest = chooser.getSelectedFile();
            dlBtn.setEnabled(false);
            new javax.swing.SwingWorker<Long, Void>() {
                @Override
                protected Long doInBackground() throws Exception {
                    String url = client.getConfig().getServerUrl() + "/verify/shared/" + lastValidCode[0] + "/download";
                    java.net.http.HttpRequest httpReq = java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create(url))
                            .header("X-Api-Key", client.getConfig().getApiKey())
                            .GET()
                            .build();
                    java.net.http.HttpResponse<java.nio.file.Path> resp = java.net.http.HttpClient.newHttpClient()
                            .send(httpReq, java.net.http.HttpResponse.BodyHandlers.ofFile(dest.toPath()));
                    if (resp.statusCode() != 200) {
                        throw new RuntimeException("HTTP " + resp.statusCode());
                    }
                    return java.nio.file.Files.size(dest.toPath());
                }

                @Override
                protected void done() {
                    dlBtn.setEnabled(true);
                    try {
                        long bytes = get();
                        JOptionPane.showMessageDialog(
                                VerifierFrame.this,
                                "Đã tải bản lưu thành công!\nĐường dẫn: " + dest.getAbsolutePath() + "\nDung lượng: " + bytes + " bytes",
                                "Tải thành công",
                                JOptionPane.INFORMATION_MESSAGE
                        );
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(VerifierFrame.this, ex.getMessage(), "Lỗi tải bản lưu", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        });

        root.add(top, BorderLayout.NORTH);
        root.add(new JScrollPane(resultArea), BorderLayout.CENTER);
        return root;
    }
}

