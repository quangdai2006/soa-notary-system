package com.vku.soa.storage.repository;

import com.vku.soa.contract.dto.StorageFileMetaDTO;
import com.vku.soa.contract.dto.StorageResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class StorageRepository {
    public static final int MAX_CHUNK_BYTES = 1024 * 1024; // 1 MiB
    public static final long DEFAULT_MAX_FILE_BYTES = 50L * 1024 * 1024; // 50 MiB

    private static final Pattern SAFE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private static class UploadSession {
        final String txId;
        final String correlationId;
        final String docId;
        final String originalFileName;
        final String safeFileName;
        final Path partPath;
        final long expectedSize;
        final String expectedSha256Hex;
        final OutputStream out;
        final MessageDigest digest;
        long bytesWritten = 0L;
        boolean closed = false;
        boolean aborted = false;

        UploadSession(String txId, String correlationId, String docId, String originalFileName,
                      String safeFileName, Path partPath, long expectedSize, String expectedSha256Hex,
                      OutputStream out, MessageDigest digest) {
            this.txId = txId;
            this.correlationId = correlationId;
            this.docId = docId;
            this.originalFileName = originalFileName;
            this.safeFileName = safeFileName;
            this.partPath = partPath;
            this.expectedSize = expectedSize;
            this.expectedSha256Hex = expectedSha256Hex;
            this.out = out;
            this.digest = digest;
        }

        void closeQuietly() {
            if (!closed) {
                closed = true;
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }

        void abortAndDelete() {
            aborted = true;
            closeQuietly();
            try {
                Files.deleteIfExists(partPath);
            } catch (IOException ignored) {
            }
        }
    }

    private final String nodeId;
    private final Path vaultDir;
    private final long maxFileBytes;
    private final HikariDataSource dataSource;
    private final Object dbLock = new Object();
    private final Map<String, UploadSession> activeUploads = new ConcurrentHashMap<>();

    public StorageRepository(String nodeId, Path dataDir) throws Exception {
        this.nodeId = nodeId;
        this.vaultDir = dataDir.resolve("storage_vault").toAbsolutePath().normalize();
        Files.createDirectories(vaultDir);
        this.maxFileBytes = resolveMaxFileBytes();

        Path dbPath = dataDir.resolve("storage_meta.db");
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath.toAbsolutePath());
        config.setMaximumPoolSize(5);
        config.setConnectionTestQuery("SELECT 1");
        config.addDataSourceProperty("busy_timeout", "5000");
        this.dataSource = new HikariDataSource(config);
        initSchema();
    }

    private static long resolveMaxFileBytes() {
        String raw = System.getProperty("soa.storage.maxFileBytes");
        if (raw == null || raw.isBlank()) {
            raw = System.getenv("SOA_MAX_FILE_BYTES");
        }
        if (raw != null && !raw.isBlank()) {
            try {
                long parsed = Long.parseLong(raw.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return DEFAULT_MAX_FILE_BYTES;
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
            stmt.execute("PRAGMA journal_mode = WAL");
            stmt.execute("PRAGMA busy_timeout = 5000");
            stmt.execute(sql);
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_stored_doc_id ON stored_files(doc_id)");
        }
    }

    public StorageResultDTO saveFile(String txId, String docId, String fileName, byte[] bytes)
            throws Exception {
        String cleanTx = requireSafeId(txId, "txId");
        String cleanDoc = requireSafeId(docId, "docId");
        if (bytes == null || bytes.length == 0) {
            throw new SagaStepException("EMPTY_FILE", 400, "Noi dung tep rong, khong the luu tru");
        }
        if (bytes.length > maxFileBytes) {
            throw new SagaStepException("PAYLOAD_TOO_LARGE", 413,
                    "Dung luong tep vuot qua gioi han " + maxFileBytes + " bytes");
        }

        String originalName = (fileName == null || fileName.isBlank()) ? "document.bin" : fileName;
        String safeName = sanitizeFileName(originalName);
        Path targetPath = resolveInsideVault(cleanDoc + "_" + safeName);
        Files.write(targetPath, bytes);

        String absPath = targetPath.toAbsolutePath().toString();
        try {
            insertStoredFile(cleanTx, cleanDoc, originalName, absPath, bytes.length);
        } catch (Exception ex) {
            Files.deleteIfExists(targetPath);
            throw ex;
        }
        return new StorageResultDTO(nodeId, absPath, bytes.length);
    }

    public void beginUpload(String txId, String correlationId, String docId, String fileName,
                            long expectedSize, String expectedSha256Hex)
            throws Exception {
        String cleanTx = requireSafeId(txId, "txId");
        String cleanDoc = requireSafeId(docId, "docId");
        if (expectedSize < 0) {
            throw new SagaStepException("INVALID_SIZE", 400, "expectedSize khong hop le");
        }
        if (expectedSize > maxFileBytes) {
            throw new SagaStepException("PAYLOAD_TOO_LARGE", 413,
                    "Dung luong tep vuot qua gioi han " + maxFileBytes + " bytes");
        }

        String normalizedSha = expectedSha256Hex == null
                ? ""
                : expectedSha256Hex.trim().toLowerCase(Locale.ROOT);
        if (!normalizedSha.isEmpty() && !SHA256_PATTERN.matcher(normalizedSha).matches()) {
            throw new SagaStepException("INVALID_HASH", 400, "expectedSha256Hex khong dung dinh dang 64 ky tu hex");
        }

        UploadSession previous = activeUploads.remove(cleanTx);
        if (previous != null) {
            synchronized (previous) {
                previous.abortAndDelete();
            }
        }

        String originalName = (fileName == null || fileName.isBlank()) ? "document.bin" : fileName;
        String safeName = sanitizeFileName(originalName);
        Path partPath = resolveInsideVault(".tmp_" + cleanTx + "_" + cleanDoc + ".part");
        Files.deleteIfExists(partPath);

        OutputStream out = new BufferedOutputStream(Files.newOutputStream(partPath), 64 * 1024);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            UploadSession session = new UploadSession(
                    cleanTx, correlationId == null ? "" : correlationId, cleanDoc,
                    originalName, safeName, partPath, expectedSize, normalizedSha, out, digest
            );
            activeUploads.put(cleanTx, session);
        } catch (Exception ex) {
            try {
                out.close();
            } catch (IOException ignored) {
            }
            Files.deleteIfExists(partPath);
            throw ex;
        }
    }

    public long uploadChunk(String txId, long offset, byte[] data) throws Exception {
        String cleanTx = requireSafeId(txId, "txId");
        UploadSession session = activeUploads.get(cleanTx);
        if (session == null) {
            throw new SagaStepException("UPLOAD_SESSION_NOT_FOUND", 400,
                    "Khong tim thay phien upload cho txId=" + cleanTx);
        }
        if (data == null || data.length == 0) {
            throw new SagaStepException("EMPTY_CHUNK", 400, "Du lieu chunk khong duoc rong");
        }
        if (data.length > MAX_CHUNK_BYTES) {
            throw new SagaStepException("CHUNK_TOO_LARGE", 413,
                    "Kich thuoc chunk vuot qua gioi han " + MAX_CHUNK_BYTES + " bytes");
        }

        synchronized (session) {
            if (session.aborted || session.closed) {
                throw new SagaStepException("UPLOAD_SESSION_CLOSED", 409, "Phien upload da dong hoac bi huy");
            }
            if (offset != session.bytesWritten) {
                throw new SagaStepException("CHUNK_OFFSET_MISMATCH", 409,
                        "Lech offset upload: mong doi " + session.bytesWritten + ", nhan " + offset);
            }
            long nextTotal = session.bytesWritten + data.length;
            if (nextTotal > maxFileBytes) {
                activeUploads.remove(cleanTx, session);
                session.abortAndDelete();
                throw new SagaStepException("PAYLOAD_TOO_LARGE", 413,
                        "Dung luong tep vuot qua gioi han " + maxFileBytes + " bytes");
            }
            if (session.expectedSize > 0 && nextTotal > session.expectedSize) {
                activeUploads.remove(cleanTx, session);
                session.abortAndDelete();
                throw new SagaStepException("SIZE_MISMATCH", 400,
                        "Du lieu gui len vuot qua expectedSize=" + session.expectedSize);
            }

            try {
                session.out.write(data);
                session.digest.update(data);
                session.bytesWritten = nextTotal;
                return nextTotal;
            } catch (IOException io) {
                activeUploads.remove(cleanTx, session);
                session.abortAndDelete();
                throw io;
            }
        }
    }

    public StorageResultDTO finishUpload(String txId, String correlationId) throws Exception {
        String cleanTx = requireSafeId(txId, "txId");
        UploadSession session = activeUploads.remove(cleanTx);
        if (session == null) {
            throw new SagaStepException("UPLOAD_SESSION_NOT_FOUND", 400,
                    "Khong tim thay phien upload de hoan tat cho txId=" + cleanTx);
        }

        synchronized (session) {
            if (session.aborted) {
                throw new SagaStepException("UPLOAD_ABORTED", 409, "Phien upload da bi huy");
            }

            try {
                session.out.flush();
                session.out.close();
                session.closed = true;
            } catch (IOException io) {
                session.abortAndDelete();
                throw io;
            }

            if (session.bytesWritten == 0) {
                session.abortAndDelete();
                throw new SagaStepException("EMPTY_FILE", 400, "Noi dung tep rong, khong the luu tru");
            }
            if (session.expectedSize > 0 && session.bytesWritten != session.expectedSize) {
                session.abortAndDelete();
                throw new SagaStepException("SIZE_MISMATCH", 400,
                        "Dung luong thuc te (" + session.bytesWritten + ") khong khop expectedSize ("
                                + session.expectedSize + ")");
            }

            String actualSha = HexFormat.of().formatHex(session.digest.digest());
            if (!session.expectedSha256Hex.isEmpty() && !actualSha.equalsIgnoreCase(session.expectedSha256Hex)) {
                session.abortAndDelete();
                throw new SagaStepException("CHECKSUM_MISMATCH", 400,
                        "SHA-256 tep luu tru khong khop voi ma bam mong doi");
            }

            Path targetPath = resolveInsideVault(session.docId + "_" + session.safeFileName);
            try {
                Files.move(session.partPath, targetPath,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(session.partPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }

            String absPath = targetPath.toAbsolutePath().toString();
            try {
                insertStoredFile(session.txId, session.docId, session.originalFileName, absPath, session.bytesWritten);
            } catch (Exception ex) {
                Files.deleteIfExists(targetPath);
                throw ex;
            }
            return new StorageResultDTO(nodeId, absPath, session.bytesWritten);
        }
    }

    public StorageFileMetaDTO getFileMeta(String docId) throws Exception {
        if (docId == null || !SAFE_ID_PATTERN.matcher(docId.trim()).matches()) {
            return null;
        }
        String cleanDoc = docId.trim();
        String sql = """
                SELECT file_name, saved_path, byte_size
                FROM stored_files
                WHERE doc_id = ?
                ORDER BY created_at DESC
                LIMIT 1
                """;
        String fileName;
        String savedPath;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cleanDoc);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                fileName = rs.getString("file_name");
                savedPath = rs.getString("saved_path");
            }
        }

        Path realFile = resolveExistingInsideVault(savedPath);
        if (realFile == null) {
            return null;
        }
        return new StorageFileMetaDTO(cleanDoc, fileName, Files.size(realFile), nodeId);
    }

    public byte[] readChunk(String docId, long offset, int maxLength) throws Exception {
        if (docId == null || !SAFE_ID_PATTERN.matcher(docId.trim()).matches()) {
            return null;
        }
        if (offset < 0 || maxLength <= 0) {
            throw new IllegalArgumentException("offset >= 0 va maxLength > 0");
        }
        int cappedLen = Math.min(maxLength, MAX_CHUNK_BYTES);

        String cleanDoc = docId.trim();
        String savedPath = null;
        String sql = "SELECT saved_path FROM stored_files WHERE doc_id = ? ORDER BY created_at DESC LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cleanDoc);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    savedPath = rs.getString("saved_path");
                }
            }
        }

        Path realFile = resolveExistingInsideVault(savedPath);
        if (realFile == null) {
            return null;
        }

        try (RandomAccessFile raf = new RandomAccessFile(realFile.toFile(), "r")) {
            long fileLen = raf.length();
            if (offset >= fileLen) {
                return new byte[0];
            }
            int toRead = (int) Math.min(cappedLen, fileLen - offset);
            raf.seek(offset);
            byte[] buf = new byte[toRead];
            int total = 0;
            while (total < toRead) {
                int r = raf.read(buf, total, toRead - total);
                if (r < 0) {
                    break;
                }
                total += r;
            }
            return total == buf.length ? buf : Arrays.copyOf(buf, total);
        }
    }

    public boolean compensate(String txId) throws Exception {
        boolean abortedActive = false;
        if (txId != null && !txId.isBlank()) {
            UploadSession active = activeUploads.remove(txId.trim());
            if (active != null) {
                synchronized (active) {
                    active.abortAndDelete();
                }
                abortedActive = true;
            }
        }

        boolean deletedFile = false;
        boolean deletedRow = false;
        synchronized (dbLock) {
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

            if (savedPath != null && !savedPath.isBlank()) {
                Path candidate = Paths.get(savedPath).toAbsolutePath().normalize();
                if (candidate.startsWith(vaultDir)) {
                    deletedFile = Files.deleteIfExists(candidate);
                }
            }

            String deleteSql = "DELETE FROM stored_files WHERE tx_id = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                ps.setString(1, txId);
                deletedRow = ps.executeUpdate() > 0;
            }
        }
        return abortedActive || deletedFile || deletedRow;
    }

    private void insertStoredFile(String txId, String docId, String fileName, String absPath, long byteSize)
            throws SQLException {
        String sql = """
                INSERT INTO stored_files (tx_id, doc_id, file_name, saved_path, byte_size, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        synchronized (dbLock) {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, txId);
                ps.setString(2, docId);
                ps.setString(3, fileName);
                ps.setString(4, absPath);
                ps.setLong(5, byteSize);
                ps.setString(6, Instant.now().toString());
                ps.executeUpdate();
            }
        }
    }

    private Path resolveInsideVault(String childName) throws SagaStepException {
        Path resolved = vaultDir.resolve(childName).toAbsolutePath().normalize();
        if (!resolved.startsWith(vaultDir) || resolved.equals(vaultDir)) {
            throw new SagaStepException("INVALID_PATH", 400, "Duong dan tep khong hop le");
        }
        return resolved;
    }

    private Path resolveExistingInsideVault(String savedPath) throws IOException {
        if (savedPath == null || savedPath.isBlank()) {
            return null;
        }
        Path candidate = Paths.get(savedPath).toAbsolutePath().normalize();
        if (!candidate.startsWith(vaultDir) || !Files.isRegularFile(candidate)) {
            return null;
        }
        Path vaultReal = vaultDir.toRealPath();
        Path candidateReal = candidate.toRealPath();
        if (!candidateReal.startsWith(vaultReal)) {
            return null;
        }
        return candidateReal;
    }

    private static String requireSafeId(String value, String label) throws SagaStepException {
        if (value == null || value.isBlank()) {
            throw new SagaStepException("INVALID_IDENTIFIER", 400, label + " khong duoc rong");
        }
        String trimmed = value.trim();
        if (!SAFE_ID_PATTERN.matcher(trimmed).matches()) {
            throw new SagaStepException("INVALID_IDENTIFIER", 400, label + " chua ky tu khong hop le");
        }
        return trimmed;
    }

    private static String sanitizeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "document.bin";
        }
        String base = rawName;
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0 && slash + 1 < base.length()) {
            base = base.substring(slash + 1);
        }
        base = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        while (base.startsWith(".")) {
            base = base.substring(1);
        }
        if (base.isBlank()) {
            return "document.bin";
        }
        if (base.length() > 140) {
            int dot = base.lastIndexOf('.');
            if (dot > 0 && base.length() - dot <= 16) {
                String ext = base.substring(dot);
                base = base.substring(0, 140 - ext.length()) + ext;
            } else {
                base = base.substring(0, 140);
            }
        }
        return base;
    }
}
