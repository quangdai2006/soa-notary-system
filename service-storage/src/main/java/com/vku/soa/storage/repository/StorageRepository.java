package com.vku.soa.storage.repository;

import com.vku.soa.contract.dto.StorageResultDTO;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;

public class StorageRepository {
    private final String nodeId;
    private final Path vaultDir;
    private final HikariDataSource dataSource;

    public StorageRepository(String nodeId, Path dataDir) throws Exception {
        this.nodeId = nodeId;
        this.vaultDir = dataDir.resolve("storage_vault");
        Files.createDirectories(vaultDir);

        Path dbPath = dataDir.resolve("storage_meta.db");
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath.toAbsolutePath());
        config.setMaximumPoolSize(5);
        config.setConnectionTestQuery("SELECT 1");
        this.dataSource = new HikariDataSource(config);
        initSchema();
    }

    private void initSchema() throws SQLException {
        String sql = """
                CREATE TABLE IF NOT EXISTS stored_files (
                    tx_id TEXT PRIMARY KEY,
                    doc_id TEXT NOT NULL,
                    file_name TEXT NOT NULL,
                    saved_path TEXT NOT NULL,
                    byte_size INTEGER NOT NULL,
                    created_at TEXT NOT NULL
                )
                """;
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        }
    }

    public synchronized StorageResultDTO saveFile(String txId, String docId, String fileName, byte[] bytes)
            throws Exception {
        String safeName = fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
        Path targetPath = vaultDir.resolve(docId + "_" + safeName);
        Files.write(targetPath, bytes);

        String absPath = targetPath.toAbsolutePath().toString();
        String sql = """
                INSERT INTO stored_files (tx_id, doc_id, file_name, saved_path, byte_size, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, txId);
            ps.setString(2, docId);
            ps.setString(3, fileName);
            ps.setString(4, absPath);
            ps.setLong(5, bytes.length);
            ps.setString(6, Instant.now().toString());
            ps.executeUpdate();
        }
        return new StorageResultDTO(nodeId, absPath, bytes.length);
    }

    public synchronized boolean compensate(String txId) throws Exception {
        String selectSql = "SELECT saved_path FROM stored_files WHERE tx_id = ?";
        String savedPath = null;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setString(1, txId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    savedPath = rs.getString("saved_path");
                }
            }
        }

        if (savedPath != null) {
            Files.deleteIfExists(Paths.get(savedPath));
        }

        String deleteSql = "DELETE FROM stored_files WHERE tx_id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(deleteSql)) {
            ps.setString(1, txId);
            return ps.executeUpdate() > 0;
        }
    }
}