package com.vku.soa.notary.repository;

import com.vku.soa.contract.dto.CertificateStatus;
import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.dto.PageResponse;
import com.vku.soa.contract.dto.RevocationRecordDTO;
import com.vku.soa.contract.dto.RevokeCertificateResponseDTO;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class NotaryRepository {
    public record EntryWithCrl(LedgerEntryDTO entry, long crlVersion) {}
    public record CrlState(long version, List<RevocationRecordDTO> entries) {}

    private static final String SELECT_COLUMNS = """
            certificate_id, tx_id, correlation_id, doc_id, file_name, file_size_bytes,
            author, owner_client_id, sha256_hex, rsa_signature, timestamp_iso,
            storage_node_id, status, revoked_at_iso, revoked_by, revocation_reason
            """;

    private final HikariDataSource dataSource;

    public NotaryRepository(Path dataDir) throws Exception {
        Files.createDirectories(dataDir);
        Path dbPath = dataDir.resolve("ledger.db");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath.toAbsolutePath());
        config.setMaximumPoolSize(5);
        config.setConnectionTestQuery("SELECT 1");
        config.addDataSourceProperty("busy_timeout", "5000");
        this.dataSource = new HikariDataSource(config);
        initSchema();
    }

    private void initSchema() throws SQLException {
        String createLedgerSql = """
                CREATE TABLE IF NOT EXISTS notary_ledger (
                    certificate_id TEXT PRIMARY KEY,
                    tx_id TEXT UNIQUE NOT NULL,
                    doc_id TEXT NOT NULL,
                    file_name TEXT NOT NULL,
                    author TEXT NOT NULL,
                    sha256_hex TEXT NOT NULL,
                    rsa_signature TEXT NOT NULL,
                    timestamp_iso TEXT NOT NULL,
                    storage_node_id TEXT NOT NULL
                )
                """;
        String createCrlStateSql = """
                CREATE TABLE IF NOT EXISTS crl_state (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    version INTEGER NOT NULL,
                    updated_at TEXT NOT NULL
                )
                """;

        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA journal_mode = WAL");
            stmt.execute("PRAGMA busy_timeout = 5000");
            stmt.execute(createLedgerSql);

            Set<String> existingCols = readColumns(conn, "notary_ledger");
            addColumnIfMissing(stmt, existingCols, "owner_client_id", "TEXT NOT NULL DEFAULT 'legacy'");
            addColumnIfMissing(stmt, existingCols, "correlation_id", "TEXT NOT NULL DEFAULT ''");
            addColumnIfMissing(stmt, existingCols, "file_size_bytes", "INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(stmt, existingCols, "status", "TEXT NOT NULL DEFAULT 'ACTIVE'");
            addColumnIfMissing(stmt, existingCols, "revoked_at_iso", "TEXT");
            addColumnIfMissing(stmt, existingCols, "revoked_by", "TEXT");
            addColumnIfMissing(stmt, existingCols, "revocation_reason", "TEXT");

            stmt.execute(createCrlStateSql);
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ledger_doc_id ON notary_ledger(doc_id)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ledger_status ON notary_ledger(status)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ledger_owner ON notary_ledger(owner_client_id)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ledger_ts ON notary_ledger(timestamp_iso)");

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO crl_state (id, version, updated_at) VALUES (1, 0, ?)")) {
                ps.setString(1, Instant.now().toString());
                ps.executeUpdate();
            }
        }
    }

    private Set<String> readColumns(Connection conn, String tableName) throws SQLException {
        Set<String> cols = new HashSet<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + tableName + ")")) {
            while (rs.next()) {
                cols.add(rs.getString("name").toLowerCase(Locale.ROOT));
            }
        }
        return cols;
    }

    private void addColumnIfMissing(Statement stmt, Set<String> existingCols,
                                    String columnName, String definition) throws SQLException {
        if (!existingCols.contains(columnName.toLowerCase(Locale.ROOT))) {
            stmt.execute("ALTER TABLE notary_ledger ADD COLUMN " + columnName + " " + definition);
        }
    }

    public synchronized void insertReceipt(String txId, NotaryReceiptDTO receipt) throws SQLException {
        LedgerEntryDTO entry = new LedgerEntryDTO(
                receipt.getCertificateId(),
                txId,
                "",
                receipt.getDocId(),
                receipt.getFileName(),
                0L,
                receipt.getAuthor(),
                "legacy",
                receipt.getSha256Hex(),
                receipt.getRsaSignatureBase64(),
                receipt.getTimestampIso(),
                receipt.getStorageNodeId(),
                CertificateStatus.ACTIVE,
                null,
                null,
                null
        );
        insertEntry(entry);
    }

    public synchronized void insertEntry(LedgerEntryDTO entry) throws SQLException {
        String sql = """
                INSERT INTO notary_ledger
                (certificate_id, tx_id, correlation_id, doc_id, file_name, file_size_bytes,
                 author, owner_client_id, sha256_hex, rsa_signature, timestamp_iso,
                 storage_node_id, status, revoked_at_iso, revoked_by, revocation_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        String normalizedHash = entry.getSha256Hex() == null
                ? ""
                : entry.getSha256Hex().trim().toLowerCase(Locale.ROOT);
        String status = entry.getStatus() == null
                ? CertificateStatus.ACTIVE.name()
                : entry.getStatus().name();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entry.getCertificateId());
            ps.setString(2, entry.getTxId());
            ps.setString(3, entry.getCorrelationId() == null ? "" : entry.getCorrelationId());
            ps.setString(4, entry.getDocId());
            ps.setString(5, entry.getFileName());
            ps.setLong(6, entry.getFileSizeBytes());
            ps.setString(7, entry.getAuthor());
            ps.setString(8, entry.getOwnerClientId() == null || entry.getOwnerClientId().isBlank()
                    ? "legacy" : entry.getOwnerClientId());
            ps.setString(9, normalizedHash);
            ps.setString(10, entry.getRsaSignatureBase64());
            ps.setString(11, entry.getTimestampIso());
            ps.setString(12, entry.getStorageNodeId());
            ps.setString(13, status);
            ps.setString(14, entry.getRevokedAtIso());
            ps.setString(15, entry.getRevokedBy());
            ps.setString(16, entry.getRevocationReason());
            ps.executeUpdate();
        }
    }

    public synchronized int deleteByTxId(String txId) throws SQLException {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM notary_ledger WHERE tx_id = ?")) {
            ps.setString(1, txId);
            return ps.executeUpdate();
        }
    }

    public NotaryReceiptDTO findByHash(String sha256Hex) throws SQLException {
        LedgerEntryDTO entry = findEntryByHash(sha256Hex);
        return entry == null ? null : entry.toNotaryReceiptDTO();
    }

    public LedgerEntryDTO findEntryByHash(String sha256Hex) throws SQLException {
        if (sha256Hex == null || sha256Hex.isBlank()) {
            return null;
        }
        String normalized = sha256Hex.trim().toLowerCase(Locale.ROOT);
        String sql = "SELECT " + SELECT_COLUMNS + " FROM notary_ledger WHERE lower(sha256_hex) = ? LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, normalized);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        }
        return null;
    }

    public synchronized EntryWithCrl findEntryWithCrlByHash(String sha256Hex) throws SQLException {
        String normalized = sha256Hex == null ? "" : sha256Hex.trim().toLowerCase(Locale.ROOT);
        try (Connection conn = dataSource.getConnection()) {
            long version = getCrlVersion(conn);
            if (normalized.isEmpty()) {
                return new EntryWithCrl(null, version);
            }
            String sql = "SELECT " + SELECT_COLUMNS + " FROM notary_ledger WHERE lower(sha256_hex) = ? LIMIT 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalized);
                try (ResultSet rs = ps.executeQuery()) {
                    return new EntryWithCrl(rs.next() ? mapRow(rs) : null, version);
                }
            }
        }
    }

    public LedgerEntryDTO findByCertificateId(String certificateId) throws SQLException {
        if (certificateId == null || certificateId.isBlank()) {
            return null;
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM notary_ledger WHERE certificate_id = ? LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, certificateId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        }
        return null;
    }

    public LedgerEntryDTO findByDocId(String docId) throws SQLException {
        if (docId == null || docId.isBlank()) {
            return null;
        }
        String sql = "SELECT " + SELECT_COLUMNS
                + " FROM notary_ledger WHERE doc_id = ? ORDER BY timestamp_iso DESC LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, docId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        }
        return null;
    }

    public PageResponse<LedgerEntryDTO> queryLedger(String status, String ownerClientId,
                                                    String sha256Hex, String fromIso, String toIso,
                                                    int page, int size) throws SQLException {
        int safePage = Math.max(0, page);
        int safeSize = size <= 0 ? 20 : Math.min(size, 100);

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (status != null && !status.isBlank()) {
            where.append(" AND UPPER(status) = ?");
            params.add(status.trim().toUpperCase(Locale.ROOT));
        }
        if (ownerClientId != null && !ownerClientId.isBlank()) {
            where.append(" AND owner_client_id = ?");
            params.add(ownerClientId.trim());
        }
        if (sha256Hex != null && !sha256Hex.isBlank()) {
            where.append(" AND lower(sha256_hex) = ?");
            params.add(sha256Hex.trim().toLowerCase(Locale.ROOT));
        }
        if (fromIso != null && !fromIso.isBlank()) {
            String v = fromIso.trim();
            if (v.matches("\\d{4}-\\d{2}-\\d{2}")) {
                v = v + "T00:00:00Z";
            }
            where.append(" AND timestamp_iso >= ?");
            params.add(v);
        }
        if (toIso != null && !toIso.isBlank()) {
            String v = toIso.trim();
            if (v.matches("\\d{4}-\\d{2}-\\d{2}")) {
                v = v + "T23:59:59.999999999Z";
            }
            where.append(" AND timestamp_iso <= ?");
            params.add(v);
        }

        String countSql = "SELECT COUNT(*) FROM notary_ledger" + where;
        String dataSql = "SELECT " + SELECT_COLUMNS + " FROM notary_ledger" + where
                + " ORDER BY timestamp_iso DESC, certificate_id DESC LIMIT ? OFFSET ?";

        try (Connection conn = dataSource.getConnection()) {
            long total = 0L;
            try (PreparedStatement ps = conn.prepareStatement(countSql)) {
                bindParams(ps, params);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        total = rs.getLong(1);
                    }
                }
            }

            List<LedgerEntryDTO> items = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(dataSql)) {
                int nextIdx = bindParams(ps, params);
                ps.setInt(nextIdx, safeSize);
                ps.setInt(nextIdx + 1, safePage * safeSize);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        items.add(mapRow(rs));
                    }
                }
            }

            return new PageResponse<>(items, safePage, safeSize, total);
        }
    }

    public synchronized RevokeCertificateResponseDTO revokeByCertificateId(
            String certificateId, String revokedBy, String reason) throws SQLException {
        if (certificateId == null || certificateId.isBlank()) {
            return null;
        }
        String certId = certificateId.trim();
        String actor = (revokedBy == null || revokedBy.isBlank()) ? "auditor" : revokedBy.trim();
        String cleanReason = (reason == null || reason.isBlank()) ? "Revoked by auditor" : reason.trim();

        try (Connection conn = dataSource.getConnection()) {
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                LedgerEntryDTO existing = null;
                String findSql = "SELECT " + SELECT_COLUMNS + " FROM notary_ledger WHERE certificate_id = ? LIMIT 1";
                try (PreparedStatement ps = conn.prepareStatement(findSql)) {
                    ps.setString(1, certId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            existing = mapRow(rs);
                        }
                    }
                }

                if (existing == null) {
                    conn.rollback();
                    return null;
                }

                long currentVersion = getCrlVersion(conn);
                if (existing.getStatus() == CertificateStatus.REVOKED) {
                    conn.rollback();
                    return new RevokeCertificateResponseDTO(
                            existing.getCertificateId(),
                            existing.getDocId(),
                            CertificateStatus.REVOKED,
                            existing.getRevokedAtIso(),
                            existing.getRevokedBy(),
                            existing.getRevocationReason(),
                            currentVersion,
                            true
                    );
                }

                String nowIso = Instant.now().toString();
                long newVersion = currentVersion + 1;

                String updateSql = """
                        UPDATE notary_ledger
                        SET status = ?, revoked_at_iso = ?, revoked_by = ?, revocation_reason = ?
                        WHERE certificate_id = ?
                        """;
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setString(1, CertificateStatus.REVOKED.name());
                    ps.setString(2, nowIso);
                    ps.setString(3, actor);
                    ps.setString(4, cleanReason);
                    ps.setString(5, certId);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE crl_state SET version = ?, updated_at = ? WHERE id = 1")) {
                    ps.setLong(1, newVersion);
                    ps.setString(2, nowIso);
                    ps.executeUpdate();
                }

                conn.commit();
                return new RevokeCertificateResponseDTO(
                        existing.getCertificateId(),
                        existing.getDocId(),
                        CertificateStatus.REVOKED,
                        nowIso,
                        actor,
                        cleanReason,
                        newVersion,
                        false
                );
            } catch (SQLException | RuntimeException ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignore) {}
                throw ex;
            } finally {
                try {
                    conn.setAutoCommit(prevAutoCommit);
                } catch (SQLException ignore) {}
            }
        }
    }

    public long getCrlVersion() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            return getCrlVersion(conn);
        }
    }

    private long getCrlVersion(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT version FROM crl_state WHERE id = 1")) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public synchronized CrlState readCrlState() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            long version = getCrlVersion(conn);
            List<RevocationRecordDTO> records = new ArrayList<>();
            String sql = """
                    SELECT certificate_id, doc_id, sha256_hex, revoked_at_iso
                    FROM notary_ledger
                    WHERE UPPER(status) = 'REVOKED'
                    ORDER BY certificate_id ASC
                    """;
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    records.add(new RevocationRecordDTO(
                            rs.getString("certificate_id"),
                            rs.getString("doc_id"),
                            rs.getString("sha256_hex"),
                            rs.getString("revoked_at_iso")
                    ));
                }
            }
            return new CrlState(version, records);
        }
    }

    public long countRevoked() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM notary_ledger WHERE UPPER(status) = 'REVOKED'")) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public void close() {
        dataSource.close();
    }

    private int bindParams(PreparedStatement ps, List<Object> params) throws SQLException {
        int idx = 1;
        for (Object p : params) {
            ps.setObject(idx++, p);
        }
        return idx;
    }

    private LedgerEntryDTO mapRow(ResultSet rs) throws SQLException {
        String rawStatus = rs.getString("status");
        CertificateStatus status;
        if ("REVOKED".equalsIgnoreCase(rawStatus)) {
            status = CertificateStatus.REVOKED;
        } else if ("PENDING_REVIEW".equalsIgnoreCase(rawStatus)) {
            status = CertificateStatus.PENDING_REVIEW;
        } else if ("REJECTED".equalsIgnoreCase(rawStatus)) {
            status = CertificateStatus.REJECTED;
        } else if ("ISSUED".equalsIgnoreCase(rawStatus)) {
            status = CertificateStatus.ISSUED;
        } else {
            status = CertificateStatus.ACTIVE;
        }

        LedgerEntryDTO dto = new LedgerEntryDTO(
                rs.getString("certificate_id"),
                rs.getString("tx_id"),
                rs.getString("correlation_id"),
                rs.getString("doc_id"),
                rs.getString("file_name"),
                rs.getLong("file_size_bytes"),
                rs.getString("author"),
                rs.getString("owner_client_id"),
                rs.getString("sha256_hex"),
                rs.getString("rsa_signature"),
                rs.getString("timestamp_iso"),
                rs.getString("storage_node_id"),
                status,
                rs.getString("revoked_at_iso"),
                rs.getString("revoked_by"),
                rs.getString("revocation_reason")
        );
        String wf;
        try { wf = rs.getString("workflow_status"); } catch (SQLException ignored) { wf = null; }
        if (wf == null || wf.isBlank()) {
            wf = "REVOKED".equalsIgnoreCase(rawStatus) ? "REVOKED" : "PENDING_REVIEW";
        }
        try { dto.setWorkflowStatus(wf); } catch (Throwable ignored) {}
        try { dto.setReviewedBy(rs.getString("reviewed_by")); } catch (Throwable ignored) {}
        try { dto.setReviewedAtIso(rs.getString("reviewed_at_iso")); } catch (Throwable ignored) {}
        try { dto.setRejectionReason(rs.getString("rejection_reason")); } catch (Throwable ignored) {}
        try { dto.setDecisionRefNo(rs.getString("decision_ref_no")); } catch (Throwable ignored) {}
        try { dto.setDocCategory(rs.getString("doc_category")); } catch (Throwable ignored) {}
        return dto;
    }

    public synchronized boolean approveByCertificateId(String certificateId, String reviewedBy, String decisionRefNo) throws SQLException {
        String now = java.time.Instant.now().toString();
        String sql = "UPDATE notary_ledger SET status = 'ACTIVE', workflow_status = 'ISSUED', "
                + "reviewed_by = ?, reviewed_at_iso = ?, decision_ref_no = ?, rejection_reason = NULL "
                + "WHERE certificate_id = ? AND workflow_status = 'PENDING_REVIEW'";
        try (Connection conn = dataSource.getConnection(); java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, reviewedBy);
            ps.setString(2, now);
            ps.setString(3, decisionRefNo);
            ps.setString(4, certificateId);
            return ps.executeUpdate() > 0;
        }
    }

    public synchronized boolean rejectByCertificateId(String certificateId, String reviewedBy, String rejectionReason, String decisionRefNo) throws SQLException {
        String now = java.time.Instant.now().toString();
        String sql = "UPDATE notary_ledger SET status = 'REJECTED', workflow_status = 'REJECTED', "
                + "reviewed_by = ?, reviewed_at_iso = ?, rejection_reason = ?, decision_ref_no = ? "
                + "WHERE certificate_id = ? AND workflow_status = 'PENDING_REVIEW'";
        try (Connection conn = dataSource.getConnection(); java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, reviewedBy);
            ps.setString(2, now);
            ps.setString(3, rejectionReason);
            ps.setString(4, decisionRefNo);
            ps.setString(5, certificateId);
            return ps.executeUpdate() > 0;
        }
    }
}


