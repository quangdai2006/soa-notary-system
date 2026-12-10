package com.vku.soa.notary.repository;

import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class NotaryRepository {
    private final HikariDataSource dataSource;

    public NotaryRepository(Path dataDir) throws Exception {
        Files.createDirectories(dataDir);
        Path dbPath = dataDir.resolve("ledger.db");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath.toAbsolutePath());
        config.setMaximumPoolSize(5);
        config.setConnectionTestQuery("SELECT 1");
        this.dataSource = new HikariDataSource(config);
        initSchema();
    }

    private void initSchema() throws SQLException {
        String sql = """
                CREATE TABLE IF NOT EXISTS notary_ledger (
                    certificate_id TEXT PRIMARY KEY,
                    tx_id TEXT UNIQUE NOT NULL,
                    doc_id TEXT NOT NULL,
                    file_name TEXT NOT NULL,
                    author TEXT NOT NULL,
                    sha256_hex TEXT UNIQUE NOT NULL,
                    rsa_signature TEXT NOT NULL,
                    timestamp_iso TEXT NOT NULL,
                    storage_node_id TEXT NOT NULL
                )
                """;
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        }
    }

    public synchronized void insertReceipt(String txId, NotaryReceiptDTO receipt) throws SQLException {
        String sql = """
                INSERT INTO notary_ledger
                (certificate_id, tx_id, doc_id, file_name, author, sha256_hex, rsa_signature, timestamp_iso, storage_node_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, receipt.getCertificateId());
            ps.setString(2, txId);
            ps.setString(3, receipt.getDocId());
            ps.setString(4, receipt.getFileName());
            ps.setString(5, receipt.getAuthor());
            ps.setString(6, receipt.getSha256Hex());
            ps.setString(7, receipt.getRsaSignatureBase64());
            ps.setString(8, receipt.getTimestampIso());
            ps.setString(9, receipt.getStorageNodeId());
            ps.executeUpdate();
        }
    }

    public NotaryReceiptDTO findByHash(String sha256Hex) throws SQLException {
        String sql = """
                SELECT certificate_id, doc_id, file_name, author, sha256_hex, rsa_signature, timestamp_iso, storage_node_id
                FROM notary_ledger WHERE sha256_hex = ?
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, sha256Hex);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new NotaryReceiptDTO(
                            rs.getString("certificate_id"),
                            rs.getString("doc_id"),
                            rs.getString("file_name"),
                            rs.getString("author"),
                            rs.getString("sha256_hex"),
                            rs.getString("rsa_signature"),
                            rs.getString("timestamp_iso"),
                            rs.getString("storage_node_id")
                    );
                }
            }
        }
        return null;
    }
}