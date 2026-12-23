package com.vku.soa.client.console;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vku.soa.client.core.config.ClientConfig;
import com.vku.soa.client.core.http.SoaHttpClient;
import com.vku.soa.client.core.sse.AdminSseClient;
import com.vku.soa.client.core.util.FormatUtils;
import com.vku.soa.contract.dto.AuditEventDTO;
import com.vku.soa.contract.dto.AuditTrailResponseDTO;
import com.vku.soa.contract.dto.ClusterMetricsDTO;
import com.vku.soa.contract.dto.ClusterSnapshotDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.vku.soa.contract.dto.SagaTraceDTO;
import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.dto.TopologyEventDTO;

import javax.swing.BorderFactory;
import javax.swing.JButton;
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
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public class ServerConsoleFrame extends JFrame {
    private static final Gson GSON = new Gson();
    private static final Gson PRETTY_GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final int MAX_LOG_ROWS = 200;

    private final SoaHttpClient client;
    private final ClientConfig config;
    private final AtomicReference<AdminSseClient> sseRef = new AtomicReference<>();
    private final AtomicLong heartbeatCount = new AtomicLong(0);
    private final Timer uiRefreshTimer;

    private final JLabel modeBadge = new JLabel("CONNECTING");
    private final JLabel hbLabel = new JLabel("Heartbeat: -");
    private final JLabel sourceLabel = new JLabel("Nguồn dữ liệu: -");

    // Metrics KPI labels
    private final JLabel mTotal = new JLabel("0");
    private final JLabel mCommitted = new JLabel("0");
    private final JLabel mCompensated = new JLabel("0");
    private final JLabel mConflict = new JLabel("0");
    private final JLabel mVerify = new JLabel("0");
    private final JLabel mRevoked = new JLabel("0");
    private final JLabel m401 = new JLabel("0");
    private final JLabel m403 = new JLabel("0");
    private final JLabel m413 = new JLabel("0");
    private final JLabel mLatency = new JLabel("0 ms");
    private final JLabel mHeap = new JLabel("0 / 0 MB");
    private final JLabel mCrl = new JLabel("v0");

    // Nodes
    private List<ServiceNodeInfo> latestNodes = new ArrayList<>();
    private final DefaultTableModel nodesModel = new DefaultTableModel(
            new String[]{"Service", "Node ID", "Host", "Port", "Status", "Last Heartbeat", "Tuổi (giây)"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable nodesTable = new JTable(nodesModel);

    // Topology, Audit, SSE Logs
    private final DefaultTableModel topologyModel = new DefaultTableModel(
            new String[]{"Thời điểm", "Sự kiện", "Service", "Node ID", "Endpoint", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel auditLiveModel = new DefaultTableModel(
            new String[]{"Thời điểm", "CID", "Client", "Role", "Path", "Status", "Action", "Detail"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable auditLiveTable = new JTable(auditLiveModel);
    private final JTabbedPane bottomTabs = new JTabbedPane();
    private final JTextArea sseLogArea = new JTextArea();

    // Admin raw trace lookup (GET /api/v2/admin/traces/{cid})
    private final JTextField traceCidField = new JTextField(20);
    private final JButton traceLookupBtn = new JButton("Tra cứu Trace");
    private final JTextArea traceOutputArea = new JTextArea();

    // Dev-only Chaos control (hidden by default when gateway soa.chaos.enabled=false)
    private JPanel chaosPanel;
    private boolean chaosEnabled = false;
    private boolean chaosArmed = false;
    private final JLabel chaosStateLabel = new JLabel("Chaos Hook: đang chờ snapshot...");
    private final JButton chaosOnceBtn = new JButton("Ép lỗi Saga 503 (ONCE)");
    private final JButton chaosOffBtn = new JButton("Tắt ép lỗi (OFF)");

    public ServerConsoleFrame(SoaHttpClient client) {
        super("SOA Notary v2.1 - Server Console (" + client.getConfig().getDisplayName() + ")");
        this.client = client;
        this.config = client.getConfig();

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1200, 780);
        setMinimumSize(new Dimension(980, 640));
        setLocationRelativeTo(null);

        setLayout(new BorderLayout(8, 8));
        JPanel north = new JPanel(new BorderLayout(4, 6));
        north.add(buildHeader(), BorderLayout.NORTH);
        north.add(buildMetricsGrid(), BorderLayout.CENTER);
        add(north, BorderLayout.NORTH);

        add(buildCenterSplit(), BorderLayout.CENTER);
        chaosPanel = buildChaosPanel();
        chaosPanel.setVisible(false);
        add(chaosPanel, BorderLayout.SOUTH);

        uiRefreshTimer = new Timer(1000, e -> refreshNodeAges());
        uiRefreshTimer.start();

        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                uiRefreshTimer.stop();
                stopCurrentSse();
            }
        });

        startSseConnection();
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(10, 4));
        p.setBorder(new EmptyBorder(10, 14, 6, 14));
        p.setBackground(new Color(238, 241, 248));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JLabel role = new JLabel("ADMIN");
        role.setOpaque(true);
        role.setBackground(new Color(55, 65, 130));
        role.setForeground(Color.WHITE);
        role.setFont(role.getFont().deriveFont(Font.BOLD, 12f));
        role.setBorder(new EmptyBorder(3, 8, 3, 8));

        JLabel title = new JLabel(config.getDisplayName() + " (" + config.getClientId() + ")  |  " + config.getServerUrl());
        title.setToolTipText("Config: " + config.getLoadedFrom());
        left.add(role);
        left.add(title);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        modeBadge.setOpaque(true);
        modeBadge.setFont(modeBadge.getFont().deriveFont(Font.BOLD, 11f));
        modeBadge.setBorder(new EmptyBorder(3, 9, 3, 9));
        JButton reconnectBtn = new JButton("Kết nối lại SSE");
        JButton refreshBtn = new JButton("Làm mới Snapshot");
        reconnectBtn.addActionListener(e -> startSseConnection());
        refreshBtn.addActionListener(e -> fetchSnapshotOnce());
        right.add(modeBadge);
        right.add(hbLabel);
        right.add(sourceLabel);
        right.add(refreshBtn);
        right.add(reconnectBtn);

        p.add(left, BorderLayout.WEST);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    private JPanel buildMetricsGrid() {
        JPanel grid = new JPanel(new GridLayout(2, 6, 8, 6));
        grid.setBorder(new EmptyBorder(0, 12, 4, 12));
        grid.add(kpiCard("Tổng Notarize", mTotal, new Color(35, 80, 150)));
        grid.add(kpiCard("COMMITTED", mCommitted, new Color(24, 134, 75)));
        grid.add(kpiCard("COMPENSATED (503)", mCompensated, new Color(195, 95, 20)));
        grid.add(kpiCard("CONFLICT (409)", mConflict, new Color(165, 115, 0)));
        grid.add(kpiCard("Verify Requests", mVerify, new Color(55, 110, 145)));
        grid.add(kpiCard("Revoked", mRevoked, new Color(175, 45, 45)));

        grid.add(kpiCard("401 Unauthorized", m401, new Color(145, 40, 40)));
        grid.add(kpiCard("403 Forbidden", m403, new Color(165, 65, 20)));
        grid.add(kpiCard("413 Too Large", m413, new Color(125, 60, 130)));
        grid.add(kpiCard("Avg Latency", mLatency, new Color(45, 90, 120)));
        grid.add(kpiCard("Gateway Heap", mHeap, new Color(70, 80, 95)));
        grid.add(kpiCard("CRL Version", mCrl, new Color(40, 110, 95)));
        return grid;
    }

    private JPanel kpiCard(String label, JLabel valueLabel, Color accent) {
        JPanel card = new JPanel(new BorderLayout(2, 2));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 0, 0, accent),
                new EmptyBorder(6, 10, 6, 8)
        ));
        JLabel title = new JLabel(label);
        title.setForeground(new Color(95, 102, 112));
        title.setFont(title.getFont().deriveFont(11f));
        valueLabel.setFont(valueLabel.getFont().deriveFont(Font.BOLD, 16f));
        valueLabel.setForeground(accent);
        card.add(title, BorderLayout.NORTH);
        card.add(valueLabel, BorderLayout.CENTER);
        return card;
    }

    private JSplitPane buildCenterSplit() {
        nodesTable.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable table, Object value,
                                                                     boolean isSelected, boolean hasFocus,
                                                                     int row, int col) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, col);
                if (!isSelected) {
                    String st = value == null ? "" : value.toString();
                    if ("ONLINE".equalsIgnoreCase(st)) {
                        c.setBackground(new Color(214, 244, 222));
                        c.setForeground(new Color(15, 95, 45));
                    } else {
                        c.setBackground(new Color(252, 212, 212));
                        c.setForeground(new Color(150, 25, 25));
                    }
                }
                return c;
            }
        });

        JScrollPane nodesScroll = new JScrollPane(nodesTable);
        nodesScroll.setBorder(BorderFactory.createTitledBorder("Danh sách Node cụm (Live từ SSE / Fallback Polling)"));

        auditLiveTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = auditLiveTable.getSelectedRow();
                    if (row >= 0) {
                        Object val = auditLiveModel.getValueAt(row, 1);
                        String cid = val == null ? "" : val.toString().trim();
                        if (!cid.isEmpty() && !"-".equals(cid)) {
                            traceCidField.setText(cid);
                            bottomTabs.setSelectedIndex(3);
                            lookupAdminTrace(cid);
                        }
                    }
                }
            }
        });

        bottomTabs.addTab("Topology Events", new JScrollPane(new JTable(topologyModel)));
        bottomTabs.addTab("Audit & Revocation Live", new JScrollPane(auditLiveTable));
        sseLogArea.setEditable(false);
        sseLogArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        bottomTabs.addTab("Raw SSE Stream Log", new JScrollPane(sseLogArea));
        bottomTabs.addTab("Truy vết kỹ thuật (Raw Trace)", buildAdminTraceTab());

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, nodesScroll, bottomTabs);
        split.setDividerLocation(240);
        split.setResizeWeight(0.42);
        split.setBorder(new EmptyBorder(0, 12, 0, 12));
        return split;
    }

    private JPanel buildChaosPanel() {
        JPanel p = new JPanel(new BorderLayout(10, 4));
        p.setBorder(BorderFactory.createCompoundBorder(
                new EmptyBorder(4, 12, 10, 12),
                BorderFactory.createTitledBorder("Chaos Engineering Hook (/api/v2/admin/chaos/saga-fail)")
        ));

        chaosStateLabel.setFont(chaosStateLabel.getFont().deriveFont(Font.BOLD, 12f));
        chaosOnceBtn.setEnabled(false);
        chaosOffBtn.setEnabled(false);
        chaosOnceBtn.setBackground(new Color(195, 65, 30));
        chaosOnceBtn.setForeground(Color.WHITE);
        chaosOnceBtn.setFont(chaosOnceBtn.getFont().deriveFont(Font.BOLD));

        chaosOnceBtn.addActionListener(e -> triggerChaos("ONCE"));
        chaosOffBtn.addActionListener(e -> triggerChaos("OFF"));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        btns.add(chaosOnceBtn);
        btns.add(chaosOffBtn);

        p.add(chaosStateLabel, BorderLayout.CENTER);
        p.add(btns, BorderLayout.EAST);
        return p;
    }

    private void startSseConnection() {
        stopCurrentSse();
        AdminSseClient[] holder = new AdminSseClient[1];
        AdminSseClient sse = new AdminSseClient(config, new AdminSseClient.Listener() {
            @Override public void onModeChanged(AdminSseClient.ConnectionMode mode, String reason) {
                SwingUtilities.invokeLater(() -> {
                    if (sseRef.get() != holder[0]) return;
                    applyModeBadge(mode, reason);
                    appendSseLog("[MODE] " + mode + " - " + reason);
                });
            }

            @Override public void onSseEvent(String eventName, String eventId, String dataJson) {
                SwingUtilities.invokeLater(() -> {
                    if (sseRef.get() != holder[0]) return;
                    appendSseLog("[EVENT #" + FormatUtils.safe(eventId) + "] " + eventName + " " + abbreviate(dataJson, 220));
                    handleStructuredEvent(eventName, dataJson);
                });
            }

            @Override public void onSnapshot(ClusterSnapshotDTO snapshot, boolean fromPolling) {
                SwingUtilities.invokeLater(() -> {
                    if (sseRef.get() != holder[0]) return;
                    applySnapshot(snapshot, fromPolling ? "Polling /admin/cluster" : "SSE snapshot");
                });
            }

            @Override public void onHeartbeat() {
                long n = heartbeatCount.incrementAndGet();
                String now = TIME_FMT.format(Instant.now());
                SwingUtilities.invokeLater(() -> {
                    if (sseRef.get() != holder[0]) return;
                    hbLabel.setText("HB #" + n + " (" + now + ")");
                });
            }

            @Override public void onError(String message) {
                SwingUtilities.invokeLater(() -> {
                    if (sseRef.get() != holder[0]) return;
                    appendSseLog("[ERR] " + message);
                });
            }
        });
        holder[0] = sse;
        sseRef.set(sse);
        sse.start();
    }

    private void stopCurrentSse() {
        AdminSseClient old = sseRef.getAndSet(null);
        if (old != null) {
            Thread t = new Thread(old::close, "soa-sse-closer");
            t.setDaemon(true);
            t.start();
        }
    }

    private void fetchSnapshotOnce() {
        new SwingWorker<ClusterSnapshotDTO, Void>() {
            @Override protected ClusterSnapshotDTO doInBackground() throws Exception {
                return client.getClusterSnapshot();
            }
            @Override protected void done() {
                try {
                    applySnapshot(get(), "Manual GET /admin/cluster");
                } catch (Exception ex) {
                    appendSseLog("[ERR] Manual refresh: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void applySnapshot(ClusterSnapshotDTO snap, String source) {
        if (snap == null) return;
        sourceLabel.setText("Nguồn: " + source + " (" + TIME_FMT.format(Instant.now()) + ")");
        latestNodes = snap.getNodes() != null ? new ArrayList<>(snap.getNodes()) : new ArrayList<>();
        renderNodesTable();
        updateMetrics(snap.getMetrics());
        mCrl.setText("v" + snap.getCrlVersion());

        if (snap.getRecentEvents() != null && !snap.getRecentEvents().isEmpty()) {
            topologyModel.setRowCount(0);
            for (TopologyEventDTO ev : snap.getRecentEvents()) {
                topologyModel.addRow(new Object[]{
                        ev.getTimestamp(), ev.getEventType(), ev.getServiceName(),
                        ev.getNodeId(), ev.getEndpoint(), ev.getStatus()
                });
            }
        }
        updateChaosUi(snap.isChaosEnabled(), snap.isChaosSagaFailArmed());
    }

    private void handleStructuredEvent(String eventName, String dataJson) {
        try {
            switch (eventName) {
                case "metrics" -> updateMetrics(GSON.fromJson(dataJson, ClusterMetricsDTO.class));
                case "topology" -> {
                    TopologyEventDTO ev = GSON.fromJson(dataJson, TopologyEventDTO.class);
                    if (ev != null) {
                        prependRow(topologyModel, new Object[]{
                                ev.getTimestamp(), ev.getEventType(), ev.getServiceName(),
                                ev.getNodeId(), ev.getEndpoint(), ev.getStatus()
                        });
                        fetchSnapshotOnce();
                    }
                }
                case "audit" -> {
                    AuditEventDTO ev = GSON.fromJson(dataJson, AuditEventDTO.class);
                    if (ev != null) {
                        prependRow(auditLiveModel, new Object[]{
                                ev.getTimestampIso(), ev.getCorrelationId(), ev.getClientId(),
                                ev.getRole() != null ? ev.getRole().name() : "",
                                ev.getPath(), ev.getHttpStatus(), ev.getAction(), ev.getDetail()
                        });
                    }
                }
                case "revocation" -> {
                    RevokeCertificateResponseDTO rev = GSON.fromJson(dataJson, RevokeCertificateResponseDTO.class);
                    if (rev != null) {
                        mCrl.setText("v" + rev.getCrlVersion());
                        prependRow(auditLiveModel, new Object[]{
                                rev.getRevokedAtIso(), "-", rev.getRevokedBy(), "NOTARY_OFFICER",
                                "/certificates/" + rev.getCertificateId() + "/revoke", 200,
                                "CRL_REVOKED", "crlV=" + rev.getCrlVersion()
                        });
                    }
                }
                default -> {}
            }
        } catch (Exception ex) {
            appendSseLog("[PARSE-ERR] " + eventName + ": " + ex.getMessage());
        }
    }

    private void updateMetrics(ClusterMetricsDTO m) {
        if (m == null) return;
        mTotal.setText(String.valueOf(m.getTotalNotarizeRequests()));
        mCommitted.setText(String.valueOf(m.getCommittedCount()));
        mCompensated.setText(String.valueOf(m.getCompensatedCount()));
        mConflict.setText(String.valueOf(m.getConflictCount()));
        mVerify.setText(String.valueOf(m.getVerifyRequests()));
        mRevoked.setText(String.valueOf(m.getRevokedCount()));
        m401.setText(String.valueOf(m.getAuth401Count()));
        m403.setText(String.valueOf(m.getAuth403Count()));
        m413.setText(String.valueOf(m.getPayload413Count()));
        mLatency.setText(m.getAvgLatencyMs() + " ms");
        mHeap.setText(m.getUsedHeapMb() + " / " + m.getMaxHeapMb() + " MB");
    }

    private void renderNodesTable() {
        long now = System.currentTimeMillis();
        nodesModel.setRowCount(0);
        for (ServiceNodeInfo n : latestNodes) {
            long ageSec = n.getLastHeartbeatMs() > 0 ? Math.max(0, (now - n.getLastHeartbeatMs()) / 1000) : -1;
            String hbTime = n.getLastHeartbeatMs() > 0 ? TIME_FMT.format(Instant.ofEpochMilli(n.getLastHeartbeatMs())) : "-";
            nodesModel.addRow(new Object[]{
                    n.getServiceName(), n.getNodeId(), n.getHost(), n.getPort(),
                    n.getStatus(), hbTime, ageSec >= 0 ? ageSec + "s" : "-"
            });
        }
    }

    private void refreshNodeAges() {
        long now = System.currentTimeMillis();
        for (int i = 0; i < latestNodes.size() && i < nodesModel.getRowCount(); i++) {
            long hb = latestNodes.get(i).getLastHeartbeatMs();
            if (hb > 0) {
                nodesModel.setValueAt(Math.max(0, (now - hb) / 1000) + "s", i, 6);
            }
        }
    }

    private JPanel buildAdminTraceTab() {
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        top.add(new JLabel("Correlation ID (CID):"));
        traceCidField.setToolTipText("Ví dụ: CID-3AA9A692 (hoặc double-click dòng ở tab Audit & Revocation Live)");
        top.add(traceCidField);
        top.add(traceLookupBtn);
        JLabel hint = new JLabel("(Chỉ ADMIN: gọi GET /api/v2/admin/traces/{cid})");
        hint.setForeground(new Color(95, 102, 112));
        top.add(hint);

        traceLookupBtn.addActionListener(e -> lookupAdminTrace(traceCidField.getText()));
        traceCidField.addActionListener(e -> lookupAdminTrace(traceCidField.getText()));

        traceOutputArea.setEditable(false);
        traceOutputArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        traceOutputArea.setText("Nhập CID để xem raw AuditEventDTO + SagaTraceDTO (STEP_1..STEP_4).\nMẹo: double-click một dòng có CID ở tab 'Audit & Revocation Live'.");

        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(traceOutputArea), BorderLayout.CENTER);
        return p;
    }

    private void lookupAdminTrace(String rawCid) {
        String cid = rawCid == null ? "" : rawCid.trim();
        if (cid.isEmpty() || "-".equals(cid)) {
            traceOutputArea.setText("Vui lòng nhập Correlation ID hợp lệ (ví dụ: CID-3AA9A692).");
            return;
        }
        traceLookupBtn.setEnabled(false);
        traceOutputArea.setText("Đang truy vấn /api/v2/admin/traces/" + cid + " ...");

        new SwingWorker<AuditTrailResponseDTO, Void>() {
            @Override protected AuditTrailResponseDTO doInBackground() throws Exception {
                return client.getAdminTrace(cid);
            }
            @Override protected void done() {
                traceLookupBtn.setEnabled(true);
                try {
                    AuditTrailResponseDTO trail = get();
                    StringBuilder sb = new StringBuilder();
                    sb.append("=== ADMIN TECHNICAL TRACE: ").append(FormatUtils.safe(trail.getCorrelationId())).append(" ===\n");
                    SagaTraceDTO st = trail.getSagaTrace();
                    if (st != null) {
                        sb.append("TX ID       : ").append(FormatUtils.safe(st.getTxId())).append('\n');
                        sb.append("Final State : ").append(FormatUtils.safe(st.getFinalState())).append('\n');
                        sb.append("Saga Steps  :\n");
                        if (st.getStepLogs() != null) {
                            for (String step : st.getStepLogs()) {
                                sb.append("  - ").append(step).append('\n');
                            }
                        }
                    } else {
                        sb.append("(Không có SagaTrace gắn với CID này.)\n");
                    }
                    sb.append("\n--- Raw JSON ---\n");
                    sb.append(PRETTY_GSON.toJson(trail));
                    traceOutputArea.setText(sb.toString());
                    traceOutputArea.setCaretPosition(0);
                } catch (Exception ex) {
                    traceOutputArea.setText("Lỗi tra cứu trace cho '" + cid + "': " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void updateChaosUi(boolean enabled, boolean armed) {
        this.chaosEnabled = enabled;
        this.chaosArmed = armed;
        chaosOnceBtn.setEnabled(enabled);
        chaosOffBtn.setEnabled(enabled && armed);
        if (chaosPanel != null) {
            chaosPanel.setVisible(enabled);
            revalidate();
            repaint();
        }
        if (armed) {
            chaosStateLabel.setText("Chaos Hook (DEV): ĐÃ NẠP ONCE — Giao dịch công chứng kế tiếp sẽ giả lập lỗi ký RSA và rollback HTTP 503!");
            chaosStateLabel.setForeground(new Color(195, 55, 25));
        } else {
            chaosStateLabel.setText("Chaos Hook (DEV): SẴN SÀNG (đang ở chế độ OFF bình thường)");
            chaosStateLabel.setForeground(new Color(24, 125, 70));
        }
    }

    private void triggerChaos(String mode) {
        if ("ONCE".equals(mode)) {
            int ok = JOptionPane.showConfirmDialog(
                    this,
                    "Bạn chắc chắn muốn nạp cờ ÉP LỖI SAGA 503 (ONCE)?\n\n"
                            + "Giao dịch công chứng tiếp theo của Requester sẽ bị lỗi tại bước ký RSA\n"
                            + "và tự động rollback (Saga Compensation), trả HTTP 503 rồi tự tắt cờ.",
                    "Xác nhận ép lỗi Saga 503",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (ok != JOptionPane.YES_OPTION) return;
        }
        chaosOnceBtn.setEnabled(false);
        chaosOffBtn.setEnabled(false);

        new SwingWorker<SoaHttpClient.ChaosResponse, Void>() {
            @Override protected SoaHttpClient.ChaosResponse doInBackground() throws Exception {
                return client.setChaosSagaFail(mode);
            }
            @Override protected void done() {
                try {
                    SoaHttpClient.ChaosResponse r = get();
                    updateChaosUi(r.chaosEnabled(), r.chaosSagaFailArmed());
                    appendSseLog("[CHAOS] mode=" + r.mode() + " armed=" + r.chaosSagaFailArmed() + " cid=" + r.correlationId());
                } catch (Exception ex) {
                    appendSseLog("[CHAOS-ERR] " + ex.getMessage());
                    updateChaosUi(chaosEnabled, chaosArmed);
                    JOptionPane.showMessageDialog(ServerConsoleFrame.this, ex.getMessage(), "Lỗi Chaos Hook", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void applyModeBadge(AdminSseClient.ConnectionMode mode, String reason) {
        modeBadge.setToolTipText(reason);
        switch (mode) {
            case SSE_LIVE -> {
                modeBadge.setText("SSE LIVE");
                modeBadge.setBackground(new Color(200, 240, 212));
                modeBadge.setForeground(new Color(18, 100, 48));
            }
            case POLLING_FALLBACK -> {
                modeBadge.setText("POLLING FALLBACK");
                modeBadge.setBackground(new Color(255, 232, 185));
                modeBadge.setForeground(new Color(135, 80, 0));
            }
            case CONNECTING -> {
                modeBadge.setText("CONNECTING");
                modeBadge.setBackground(new Color(210, 228, 252));
                modeBadge.setForeground(new Color(24, 75, 155));
            }
            case STOPPED -> {
                modeBadge.setText("STOPPED");
                modeBadge.setBackground(new Color(224, 228, 235));
                modeBadge.setForeground(new Color(80, 86, 96));
            }
        }
    }

    private void prependRow(DefaultTableModel model, Object[] row) {
        model.insertRow(0, row);
        while (model.getRowCount() > MAX_LOG_ROWS) {
            model.removeRow(model.getRowCount() - 1);
        }
    }

    private void appendSseLog(String line) {
        sseLogArea.append("[" + TIME_FMT.format(Instant.now()) + "] " + line + "\n");
        if (sseLogArea.getDocument().getLength() > 50_000) {
            sseLogArea.setText("");
        }
        sseLogArea.setCaretPosition(sseLogArea.getDocument().getLength());
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}