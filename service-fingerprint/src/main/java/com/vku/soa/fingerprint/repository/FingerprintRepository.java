package com.vku.soa.fingerprint.repository;

import com.vku.soa.contract.dto.FingerprintResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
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

public class FingerprintRepository {
    private final HikariDataSource dataSource;

    public FingerprintRepository(Path dataDir) throws Exception {
        Files.createDirectories(dataDir);
        Path dbPath = dataDir.resolve("index.db");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath.toAbsolutePath());
        config.setMaximumPoolSize(5);
        config.setConnectionTestQuery("SELECT 1");
        this.dataSource = new HikariDataSource(config);
        initSchema();
    }

    private void initSchema() throws SQLException {
        String sql = """
                CREATE TABLE IF NOT EXISTS fingerprints (
                    doc_id TEXT PRIMARY KEY,
                    tx_id TEXT UNIQUE NOT NULL,
                    sha256_hex TEXT UNIQUE NOT NULL,
                    file_name TEXT NOT NULL,
                    author TEXT NOT NULL,
                    status TEXT NOT NULL,
                    created_at TEXT NOT NULL
                )
                """;
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        }
    }

    public synchronized FingerprintResultDTO reserve(String txId, String docId, String sha256Hex,
                                                     String fileName, String author)
            throws SQLException, SagaStepException {
        String checkSql = "SELECT doc_id, status FROM fingerprints WHERE sha256_hex = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setString(1, sha256Hex);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String existingDocId = rs.getString("doc_id");
                    String status = rs.getString("status");
                    throw new SagaStepException(
                            "DUPLICATE_HASH",
                            409,
                            "Tai lieu da ton tai trong chi muc (docId=" + existingDocId + ", status=" + status + ")"
                    );
                }
            }
        }

        String insertSql = """
                INSERT INTO fingerprints (doc_id, tx_id, sha256_hex, file_name, author, status, created_at)
                VALUES (?, ?, ?, ?, ?, 'PENDING', ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(insertSql)) {
            ps.setString(1, docId);
            ps.setString(2, txId);
            ps.setString(3, sha256Hex);
            ps.setString(4, fileName);
            ps.setString(5, author);
            ps.setString(6, Instant.now().toString());
            ps.executeUpdate();
        }
        return new FingerprintResultDTO(docId, sha256Hex, "PENDING");
    }

    public synchronized void commit(String txId) throws SQLException {
        String sql = "UPDATE fingerprints SET status = 'COMMITTED' WHERE tx_id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, txId);
            ps.executeUpdate();
        }
    }

    public synchronized boolean compensate(String txId) throws SQLException {
        String sql = "DELETE FROM fingerprints WHERE tx_id = ? AND status = 'PENDING'";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, txId);
            return ps.executeUpdate() > 0;
        }
    }

    public FingerprintResultDTO findByHash(String sha256Hex) throws SQLException {
        String sql = "SELECT doc_id, status FROM fingerprints WHERE sha256_hex = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, sha256Hex);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new FingerprintResultDTO(rs.getString("doc_id"), sha256Hex, rs.getString("status"));
                }
            }
        }
        return new FingerprintResultDTO(null, sha256Hex, "NOT_FOUND");
    }
}