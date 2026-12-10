package com.vku.soa.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vku.soa.client.net.GatewayApiClient;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public class NotaryClientFrame extends JFrame {
    private static final Color PRIMARY_DARK = new Color(24, 42, 70);
    private static final Color ACCENT_BLUE = new Color(33, 115, 201);
    private static final Color SUCCESS_GREEN = new Color(22, 135, 72);
    private static final Color DANGER_RED = new Color(192, 57, 43);
    private static final Color WARN_ORANGE = new Color(211, 84, 0);
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private GatewayApiClient apiClient;
    private final JTextField gatewayUrlField = new JTextField(System.getProperty("gateway.url", "http://localhost:8080"), 22);
    private final JLabel connectionBadge = new JLabel(" ĐANG KẾT NỐI... ");

    // Tab 1: Công chứng
    private final JTextField authorField = new JTextField("Dinh Quang Dai", 20);
    private final JTextField fileNameField = new JTextField("van_ban_mau.txt", 22);
    private final JTextArea docContentArea = new JTextArea(6, 40);
    private final JCheckBox simulateFaultCheck = new JCheckBox("Giả lập sự cố Notary Service (Kích hoạt hoàn tác Saga Rollback)");
    private final JLabel notarizeBanner = new JLabel("Sẵn sàng tiếp nhận tài liệu công chứng phân tán");
    private final JTextArea sagaTraceArea = new JTextArea(7, 40);
    private final JTextArea receiptJsonArea = new JTextArea(12, 40);
    private byte[] loadedFileBytes = null;
    private String lastReceiptJson = "";

    // Tab 2: Xác minh
    private final JTextField verifyFileField = new JTextField("Chưa chọn tệp (hoặc nhập nội dung bên dưới)", 26);
    private final JTextArea verifyTextArea = new JTextArea(6, 40);
    private final JLabel verifyResultBanner = new JLabel("Chọn tệp hoặc dán nội dung gốc để xác minh SHA-256 & Chữ ký RSA-2048");
    private final JTextArea verifyDetailArea = new JTextArea(12, 40);
    private byte[] verifyFileBytes = null;

    // Tab 3: Giám sát cụm SOA
    private final JLabel kpiTotal = createKpiValueLabel("0");
    private final JLabel kpiCommitted = createKpiValueLabel("0");
    private final JLabel kpiCompensated = createKpiValueLabel("0");
    private final JLabel kpiConflict = createKpiValueLabel("0");
    private final JLabel kpiVerify = createKpiValueLabel("0");
    private final JLabel kpiLatency = createKpiValueLabel("0 ms");
    private final DefaultTableModel nodesTableModel = new DefaultTableModel(
            new String[]{"Dịch vụ SOA", "Node ID", "Địa chỉ Endpoint (WSL2)", "Trạng thái", "Heartbeat gần nhất"}, 0
    ) {
        @Override
        public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTextArea topologyEventArea = new JTextArea(10, 40);

    public NotaryClientFrame() {
        super("Hệ thống Công chứng Tài liệu Số Phân tán — SOA / Java RMI / Saga Orchestration");
        this.apiClient = new GatewayApiClient(gatewayUrlField.getText().trim());

        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1080, 740);
        setMinimumSize(new Dimension(960, 660));
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(buildHeaderBar(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(new Font("Segoe UI", Font.BOLD, 13));
        tabs.addTab("  1. Công chứng & Saga Rollback  ", buildNotarizeTab());
        tabs.addTab("  2. Xác minh Toàn vẹn & RSA-2048  ", buildVerifyTab());
        tabs.addTab("  3. Giám sát Cụm SOA & Heartbeat  ", buildMonitorTab());
        add(tabs, BorderLayout.CENTER);

        startClusterPolling();
    }

    private JPanel buildHeaderBar() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(PRIMARY_DARK);
        header.setBorder(new EmptyBorder(10, 16, 10, 16));

        JLabel title = new JLabel("SOA DISTRIBUTED NOTARY SYSTEM");
        title.setForeground(Color.WHITE);
        title.setFont(new Font("Segoe UI", Font.BOLD, 17));

        JLabel subtitle = new JLabel("HTTP/1.1 Gateway (Windows)  ⇄  SOA Broker & Java RMI / GZIP / RSA-2048 (WSL2)");
        subtitle.setForeground(new Color(185, 208, 235));
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.add(title);
        left.add(Box.createVerticalStrut(2));
        left.add(subtitle);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        right.setOpaque(false);
        JLabel gwLbl = new JLabel("Gateway:");
        gwLbl.setForeground(Color.WHITE);
        gwLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));

        JButton reconnectBtn = new JButton("Kết nối");
        reconnectBtn.addActionListener(e -> {
            apiClient = new GatewayApiClient(gatewayUrlField.getText().trim());
            refreshClusterState();
        });

        connectionBadge.setOpaque(true);
        connectionBadge.setBackground(WARN_ORANGE);
        connectionBadge.setForeground(Color.WHITE);
        connectionBadge.setFont(new Font("Segoe UI", Font.BOLD, 12));

        right.add(gwLbl);
        right.add(gatewayUrlField);
        right.add(reconnectBtn);
        right.add(connectionBadge);

        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JPanel buildNotarizeTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));

        // Form nhập liệu phía trên
        JPanel formPanel = new JPanel(new BorderLayout(10, 8));
        formPanel.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(new Color(200, 210, 220)),
                "Thông tin Tài liệu & Cấu hình Giao dịch Saga",
                TitledBorder.LEFT, TitledBorder.TOP, new Font("Segoe UI", Font.BOLD, 13)
        ));

        JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        topRow.add(new JLabel("Tác giả / Chủ sở hữu:"));
        topRow.add(authorField);
        topRow.add(new JLabel("Tên tệp:"));
        topRow.add(fileNameField);

        JButton chooseFileBtn = new JButton("Chọn tệp từ máy...");
        chooseFileBtn.addActionListener(e -> chooseFileForNotarize());
        JButton clearFileBtn = new JButton("Dùng văn bản trực tiếp");
        clearFileBtn.addActionListener(e -> {
            loadedFileBytes = null;
            docContentArea.setEditable(true);
            docContentArea.setBackground(Color.WHITE);
            docContentArea.setText("Hợp đồng điện tử số " + System.currentTimeMillis() + " - Ký kết tại VKU.");
            fileNameField.setText("hop_dong_" + (System.currentTimeMillis() % 10000) + ".txt");
        });
        topRow.add(chooseFileBtn);
        topRow.add(clearFileBtn);

        docContentArea.setFont(new Font("Consolas", Font.PLAIN, 13));
        docContentArea.setLineWrap(true);
        docContentArea.setText("Nội dung tài liệu cần công chứng số phân tán - Trường ĐH CNTT & TT Việt - Hàn (VKU).");
        JScrollPane contentScroll = new JScrollPane(docContentArea);
        contentScroll.setBorder(BorderFactory.createTitledBorder("Nội dung tài liệu (hoặc thông tin tệp nhị phân đã nạp)"));

        JPanel actionRow = new JPanel(new BorderLayout());
        simulateFaultCheck.setFont(new Font("Segoe UI", Font.BOLD, 12));
        simulateFaultCheck.setForeground(DANGER_RED);

        JPanel btnGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        JButton exportBtn = new JButton("Lưu Chứng thư (.json)");
        exportBtn.addActionListener(e -> exportReceiptJson());

        JButton submitBtn = new JButton("Gửi Công chứng Phân tán (Saga)");
        submitBtn.setBackground(ACCENT_BLUE);
        submitBtn.setForeground(Color.WHITE);
        submitBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        submitBtn.addActionListener(e -> executeNotarize());

        btnGroup.add(exportBtn);
        btnGroup.add(submitBtn);
        actionRow.add(simulateFaultCheck, BorderLayout.WEST);
        actionRow.add(btnGroup, BorderLayout.EAST);

        formPanel.add(topRow, BorderLayout.NORTH);
        formPanel.add(contentScroll, BorderLayout.CENTER);
        formPanel.add(actionRow, BorderLayout.SOUTH);

        // Kết quả & Saga Trace phía dưới
        JPanel resultPanel = new JPanel(new BorderLayout(8, 8));
        notarizeBanner.setOpaque(true);
        notarizeBanner.setBackground(new Color(235, 242, 250));
        notarizeBanner.setForeground(PRIMARY_DARK);
        notarizeBanner.setFont(new Font("Segoe UI", Font.BOLD, 13));
        notarizeBanner.setBorder(new EmptyBorder(8, 12, 8, 12));

        sagaTraceArea.setEditable(false);
        sagaTraceArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        sagaTraceArea.setBackground(new Color(248, 250, 252));
        JScrollPane traceScroll = new JScrollPane(sagaTraceArea);
        traceScroll.setBorder(BorderFactory.createTitledBorder("Nhật ký Điều phối Giao dịch Phân tán (Saga Execution & Compensation Trace)"));

        receiptJsonArea.setEditable(false);
        receiptJsonArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        JScrollPane jsonScroll = new JScrollPane(receiptJsonArea);
        jsonScroll.setBorder(BorderFactory.createTitledBorder("Biên lai Chứng thư Số RSA-2048 & Phản hồi JSON từ Gateway"));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, traceScroll, jsonScroll);
        split.setResizeWeight(0.45);

        resultPanel.add(notarizeBanner, BorderLayout.NORTH);
        resultPanel.add(split, BorderLayout.CENTER);

        root.add(formPanel, BorderLayout.NORTH);
        root.add(resultPanel, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildVerifyTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));

        JPanel topPanel = new JPanel(new BorderLayout(8, 8));
        topPanel.setBorder(BorderFactory.createTitledBorder("Kiểm tra Tính toàn vẹn SHA-256 & Xác thực Chữ ký Số RSA-2048"));

        JPanel fileBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        verifyFileField.setEditable(false);
        JButton pickBtn = new JButton("Chọn tệp cần xác minh...");
        pickBtn.addActionListener(e -> chooseFileForVerify());

        JButton clearBtn = new JButton("Nhập văn bản kiểm tra");
        clearBtn.addActionListener(e -> {
            verifyFileBytes = null;
            verifyFileField.setText("Chế độ kiểm tra văn bản trực tiếp");
            verifyTextArea.setEditable(true);
            verifyTextArea.setBackground(Color.WHITE);
        });

        JButton verifyBtn = new JButton("Xác minh Tính toàn vẹn Ngay");
        verifyBtn.setBackground(SUCCESS_GREEN);
        verifyBtn.setForeground(Color.WHITE);
        verifyBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        verifyBtn.addActionListener(e -> executeVerify());

        fileBar.add(new JLabel("Tệp kiểm tra:"));
        fileBar.add(verifyFileField);
        fileBar.add(pickBtn);
        fileBar.add(clearBtn);
        fileBar.add(verifyBtn);

        verifyTextArea.setFont(new Font("Consolas", Font.PLAIN, 13));
        verifyTextArea.setLineWrap(true);
        verifyTextArea.setText("Noi dung hop dong cong chung so phan tan VKU 2026");
        JScrollPane textScroll = new JScrollPane(verifyTextArea);
        textScroll.setBorder(BorderFactory.createTitledBorder("Nội dung tài liệu cần đối chiếu (Thử sửa 1 ký tự để kiểm tra phát hiện giả mạo)"));

        topPanel.add(fileBar, BorderLayout.NORTH);
        topPanel.add(textScroll, BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel(new BorderLayout(8, 8));
        verifyResultBanner.setOpaque(true);
        verifyResultBanner.setBackground(new Color(235, 242, 250));
        verifyResultBanner.setForeground(PRIMARY_DARK);
        verifyResultBanner.setFont(new Font("Segoe UI", Font.BOLD, 14));
        verifyResultBanner.setBorder(new EmptyBorder(10, 12, 10, 12));

        verifyDetailArea.setEditable(false);
        verifyDetailArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        JScrollPane detailScroll = new JScrollPane(verifyDetailArea);
        detailScroll.setBorder(BorderFactory.createTitledBorder("Kết quả Đối chiếu Chỉ mục & Chữ ký Số RSA-2048"));

        bottomPanel.add(verifyResultBanner, BorderLayout.NORTH);
        bottomPanel.add(detailScroll, BorderLayout.CENTER);

        root.add(topPanel, BorderLayout.NORTH);
        root.add(bottomPanel, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildMonitorTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));

        // 6 thẻ KPI
        JPanel kpiGrid = new JPanel(new GridLayout(1, 6, 10, 0));
        kpiGrid.add(createKpiCard("Tổng giao dịch", kpiTotal, PRIMARY_DARK));
        kpiGrid.add(createKpiCard("Thành công (COMMIT)", kpiCommitted, SUCCESS_GREEN));
        kpiGrid.add(createKpiCard("Hoàn tác (ROLLBACK)", kpiCompensated, WARN_ORANGE));
        kpiGrid.add(createKpiCard("Trùng lặp (409)", kpiConflict, DANGER_RED));
        kpiGrid.add(createKpiCard("Lượt xác minh", kpiVerify, ACCENT_BLUE));
        kpiGrid.add(createKpiCard("Độ trễ TB", kpiLatency, new Color(91, 44, 111)));

        JTable nodesTable = new JTable(nodesTableModel);
        nodesTable.setRowHeight(28);
        nodesTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        nodesTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 13));
        nodesTable.getColumnModel().getColumn(3).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                String st = String.valueOf(value);
                setHorizontalAlignment(SwingConstants.CENTER);
                setFont(new Font("Segoe UI", Font.BOLD, 12));
                if ("ONLINE".equals(st)) {
                    c.setForeground(SUCCESS_GREEN);
                } else {
                    c.setForeground(DANGER_RED);
                }
                return c;
            }
        });

        JScrollPane tableScroll = new JScrollPane(nodesTable);
        tableScroll.setBorder(BorderFactory.createTitledBorder("Danh sách Service Providers đăng ký tại SOA Broker (Tự động cập nhật mỗi 2 giây)"));

        topologyEventArea.setEditable(false);
        topologyEventArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        topologyEventArea.setBackground(new Color(248, 250, 252));
        JScrollPane eventScroll = new JScrollPane(topologyEventArea);
        eventScroll.setBorder(BorderFactory.createTitledBorder("Sự kiện Đẩy Thời gian Thực qua RMI Callback (Heartbeat Failover & Node Online)"));

        JSplitPane centerSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, eventScroll);
        centerSplit.setResizeWeight(0.55);

        root.add(kpiGrid, BorderLayout.NORTH);
        root.add(centerSplit, BorderLayout.CENTER);
        return root;
    }

    private JPanel createKpiCard(String title, JLabel valueLabel, Color accent) {
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(215, 222, 230)),
                new EmptyBorder(8, 10, 8, 10)
        ));
        JLabel titleLbl = new JLabel(title, SwingConstants.CENTER);
        titleLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        titleLbl.setForeground(Color.DARK_GRAY);
        valueLabel.setForeground(accent);
        card.add(titleLbl, BorderLayout.NORTH);
        card.add(valueLabel, BorderLayout.CENTER);
        return card;
    }

    private JLabel createKpiValueLabel(String initial) {
        JLabel lbl = new JLabel(initial, SwingConstants.CENTER);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 20));
        return lbl;
    }

    private void chooseFileForNotarize() {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File f = chooser.getSelectedFile();
                loadedFileBytes = Files.readAllBytes(f.toPath());
                fileNameField.setText(f.getName());
                docContentArea.setEditable(false);
                docContentArea.setBackground(new Color(242, 245, 248));
                docContentArea.setText("[ĐÃ NẠP TỆP NHỊ PHÂN]\nTên tệp: " + f.getName()
                        + "\nĐường dẫn: " + f.getAbsolutePath()
                        + "\nDung lượng: " + loadedFileBytes.length + " bytes (sẽ nén qua GZIP RMI Socket)");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Không thể đọc tệp: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void chooseFileForVerify() {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File f = chooser.getSelectedFile();
                verifyFileBytes = Files.readAllBytes(f.toPath());
                verifyFileField.setText(f.getName() + " (" + verifyFileBytes.length + " bytes)");
                verifyTextArea.setEditable(false);
                verifyTextArea.setBackground(new Color(242, 245, 248));
                verifyTextArea.setText("[ĐÃ NẠP TỆP NHỊ PHÂN ĐỂ XÁC MINH]\n" + f.getAbsolutePath());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Không thể đọc tệp: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void executeNotarize() {
        String author = authorField.getText().trim();
        String fileName = fileNameField.getText().trim();
        boolean simulateFail = simulateFaultCheck.isSelected();
        byte[] bytes = (loadedFileBytes != null)
                ? loadedFileBytes
                : docContentArea.getText().getBytes(StandardCharsets.UTF_8);

        notarizeBanner.setBackground(new Color(235, 242, 250));
        notarizeBanner.setForeground(PRIMARY_DARK);
        notarizeBanner.setText("Đang thực thi giao dịch phân tán Saga qua HTTP/1.1 -> SOA Gateway -> WSL2 RMI...");

        new SwingWorker<GatewayApiClient.ApiResponse, Void>() {
            @Override
            protected GatewayApiClient.ApiResponse doInBackground() throws Exception {
                return apiClient.notarize(fileName, author, bytes, simulateFail);
            }

            @Override
            protected void done() {
                try {
                    GatewayApiClient.ApiResponse resp = get();
                    lastReceiptJson = resp.prettyBody();
                    receiptJsonArea.setText(lastReceiptJson);

                    StringBuilder traceSb = new StringBuilder();
                    traceSb.append("HTTP Status    : ").append(resp.statusCode).append("\n");
                    traceSb.append("Correlation-ID : ").append(resp.correlationId).append("\n");
                    traceSb.append("Transaction-ID : ").append(resp.transactionId).append("\n");
                    traceSb.append("--------------------------------------------------\n");

                    if (resp.json != null && resp.json.has("sagaTrace")) {
                        JsonArray arr = resp.json.getAsJsonArray("sagaTrace");
                        for (int i = 0; i < arr.size(); i++) {
                            traceSb.append("[").append(i + 1).append("] ").append(arr.get(i).getAsString()).append("\n");
                        }
                    }
                    sagaTraceArea.setText(traceSb.toString());

                    if (resp.statusCode == 201) {
                        notarizeBanner.setBackground(SUCCESS_GREEN);
                        notarizeBanner.setForeground(Color.WHITE);
                        notarizeBanner.setText("THÀNH CÔNG (201 COMMITTED) — Đã lưu trữ GZIP & Ký số RSA-2048 | TxID: " + resp.transactionId);
                    } else if (resp.statusCode == 409) {
                        notarizeBanner.setBackground(WARN_ORANGE);
                        notarizeBanner.setForeground(Color.WHITE);
                        notarizeBanner.setText("TỪ CHỐI TRÙNG LẶP (409 CONFLICT) — Tài liệu đã tồn tại trên hệ thống!");
                    } else {
                        notarizeBanner.setBackground(DANGER_RED);
                        notarizeBanner.setForeground(Color.WHITE);
                        notarizeBanner.setText("ĐÃ HOÀN TÁC SAGA ROLLBACK (" + resp.statusCode + " COMPENSATED) — Dữ liệu tạm đã được dọn sạch!");
                    }
                    refreshClusterState();
                } catch (Exception ex) {
                    notarizeBanner.setBackground(DANGER_RED);
                    notarizeBanner.setForeground(Color.WHITE);
                    notarizeBanner.setText("Lỗi kết nối Gateway: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void executeVerify() {
        byte[] bytes = (verifyFileBytes != null)
                ? verifyFileBytes
                : verifyTextArea.getText().getBytes(StandardCharsets.UTF_8);

        verifyResultBanner.setText("Đang đối chiếu mã băm SHA-256 và xác thực chữ ký RSA-2048...");
        new SwingWorker<GatewayApiClient.ApiResponse, Void>() {
            @Override
            protected GatewayApiClient.ApiResponse doInBackground() throws Exception {
                return apiClient.verify(bytes);
            }

            @Override
            protected void done() {
                try {
                    GatewayApiClient.ApiResponse resp = get();
                    verifyDetailArea.setText(resp.prettyBody());
                    boolean authentic = resp.json != null && resp.json.has("authentic")
                            && resp.json.get("authentic").getAsBoolean();
                    if (authentic) {
                        verifyResultBanner.setBackground(SUCCESS_GREEN);
                        verifyResultBanner.setForeground(Color.WHITE);
                        verifyResultBanner.setText("XÁC MINH HỢP LỆ — Tài liệu nguyên vẹn 100% & Chữ ký RSA-2048 chính xác!");
                    } else {
                        verifyResultBanner.setBackground(DANGER_RED);
                        verifyResultBanner.setForeground(Color.WHITE);
                        verifyResultBanner.setText("KHÔNG HỢP LỆ / CHƯA CÔNG CHỨNG — Tài liệu không khớp hoặc đã bị chỉnh sửa!");
                    }
                    refreshClusterState();
                } catch (Exception ex) {
                    verifyResultBanner.setBackground(DANGER_RED);
                    verifyResultBanner.setForeground(Color.WHITE);
                    verifyResultBanner.setText("Lỗi xác minh: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void exportReceiptJson() {
        if (lastReceiptJson == null || lastReceiptJson.isBlank()) {
            JOptionPane.showMessageDialog(this, "Chưa có biên lai chứng thư để lưu.", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("notary_certificate.json"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                Files.writeString(chooser.getSelectedFile().toPath(), lastReceiptJson, StandardCharsets.UTF_8);
                JOptionPane.showMessageDialog(this, "Đã xuất chứng thư thành công!", "Hoàn tất", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Lỗi lưu tệp: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void startClusterPolling() {
        refreshClusterState();
        Timer timer = new Timer(2000, e -> refreshClusterState());
        timer.start();
    }

    private void refreshClusterState() {
        new SwingWorker<Void, Void>() {
            GatewayApiClient.ApiResponse nodesResp;
            GatewayApiClient.ApiResponse metricsResp;
            boolean ok = false;

            @Override
            protected Void doInBackground() {
                try {
                    nodesResp = apiClient.getNodes();
                    metricsResp = apiClient.getMetrics();
                    ok = (nodesResp.statusCode == 200 && metricsResp.statusCode == 200);
                } catch (Exception ignored) {
                }
                return null;
            }

            @Override
            protected void done() {
                if (!ok) {
                    connectionBadge.setBackground(DANGER_RED);
                    connectionBadge.setText(" MẤT KẾT NỐI GATEWAY ");
                    return;
                }
                connectionBadge.setBackground(SUCCESS_GREEN);
                connectionBadge.setText(" GATEWAY ONLINE ");

                if (metricsResp.json != null) {
                    JsonObject m = metricsResp.json;
                    kpiTotal.setText(String.valueOf(m.get("totalNotarizeRequests").getAsLong()));
                    kpiCommitted.setText(String.valueOf(m.get("committedCount").getAsLong()));
                    kpiCompensated.setText(String.valueOf(m.get("compensatedCount").getAsLong()));
                    kpiConflict.setText(String.valueOf(m.get("conflictCount").getAsLong()));
                    kpiVerify.setText(String.valueOf(m.get("verifyRequests").getAsLong()));
                    kpiLatency.setText(m.get("avgLatencyMs").getAsDouble() + " ms");
                }

                if (nodesResp.json != null && nodesResp.json.has("nodes")) {
                    nodesTableModel.setRowCount(0);
                    JsonArray nodes = nodesResp.json.getAsJsonArray("nodes");
                    for (JsonElement el : nodes) {
                        JsonObject n = el.getAsJsonObject();
                        long hbMs = n.get("lastHeartbeatMs").getAsLong();
                        String hbTime = hbMs > 0 ? TIME_FMT.format(Instant.ofEpochMilli(hbMs)) : "-";
                        nodesTableModel.addRow(new Object[]{
                                n.get("serviceName").getAsString(),
                                n.get("nodeId").getAsString(),
                                n.get("host").getAsString() + ":" + n.get("port").getAsInt(),
                                n.get("status").getAsString(),
                                hbTime
                        });
                    }

                    if (nodesResp.json.has("recentEvents")) {
                        JsonArray events = nodesResp.json.getAsJsonArray("recentEvents");
                        if (events.isEmpty()) {
                            topologyEventArea.setText("Chưa có biến động Topology mới (Tất cả node đang hoạt động ổn định).");
                        } else {
                            StringBuilder sb = new StringBuilder();
                            for (JsonElement el : events) {
                                JsonObject ev = el.getAsJsonObject();
                                sb.append("[").append(ev.get("timestamp").getAsString()).append("] ")
                                  .append(ev.get("eventType").getAsString()).append(" -> ")
                                  .append(ev.get("nodeId").getAsString()).append(" (")
                                  .append(ev.get("serviceName").getAsString()).append(" @ ")
                                  .append(ev.get("endpoint").getAsString()).append(")\n");
                            }
                            topologyEventArea.setText(sb.toString());
                        }
                    }
                }
            }
        }.execute();
    }
}