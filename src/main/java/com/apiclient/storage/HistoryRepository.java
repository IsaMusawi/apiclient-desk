package com.apiclient.storage;

import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

public class HistoryRepository implements Closeable {

    private static final Logger log = LoggerFactory.getLogger(HistoryRepository.class);
    private static final int MAX_HISTORY_ROWS = 500;

    static {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("Driver SQLite JDBC tidak ditemukan di classpath.", ex);
        }
    }

    private final Connection connection;
    private final ReentrantLock lock = new ReentrantLock();

    public HistoryRepository(WorkspacePaths paths) throws IOException, SQLException {
        paths.ensureDirectories();
        String jdbcUrl = "jdbc:sqlite:" + paths.historyDbFile().toAbsolutePath();
        this.connection = DriverManager.getConnection(jdbcUrl);
        initSchema();
    }

    private void initSchema() throws SQLException {
        lock.lock();
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("PRAGMA journal_mode=WAL;");
            stmt.execute("PRAGMA busy_timeout=3000;");
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS request_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        executed_at INTEGER NOT NULL,
                        method TEXT NOT NULL,
                        url TEXT NOT NULL,
                        status_code INTEGER NOT NULL,
                        elapsed_ms REAL NOT NULL,
                        size_bytes INTEGER NOT NULL,
                        request_json TEXT NOT NULL,
                        error_message TEXT
                    )
                    """);
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_history_executed_at ON request_history (executed_at DESC)");
        } finally {
            lock.unlock();
        }
    }

    public void append(HttpRequestData rawRequest, HttpResponseData response, String errorMessage) {
        String requestJson;
        try {
            SavedRequest snapshot = SavedRequest.fromRequestData(UUID.randomUUID().toString(), rawRequest.url(), rawRequest);
            requestJson = JsonAtomicStore.toJson(snapshot);
        } catch (IOException ex) {
            log.warn("Gagal serialisasi snapshot history request", ex);
            return;
        }

        int statusCode = response != null ? response.statusCode() : 0;
        double elapsedMs = response != null ? response.elapsedMillis() : 0.0;
        long sizeBytes = response != null ? response.sizeBytes() : 0L;

        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO request_history
                (executed_at, method, url, status_code, elapsed_ms, size_bytes, request_json, error_message)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, rawRequest.method().name());
            ps.setString(3, rawRequest.url());
            ps.setInt(4, statusCode);
            ps.setDouble(5, elapsedMs);
            ps.setLong(6, sizeBytes);
            ps.setString(7, requestJson);
            ps.setString(8, errorMessage);
            ps.executeUpdate();
            pruneOldRows();
        } catch (SQLException ex) {
            log.warn("Gagal menyimpan riwayat request ke SQLite", ex);
        } finally {
            lock.unlock();
        }
    }

    public List<HistoryEntry> listRecent(String keyword, int limit) {
        String trimmed = keyword == null ? "" : keyword.trim();
        boolean filtered = !trimmed.isEmpty();
        int safeLimit = Math.max(1, Math.min(limit, MAX_HISTORY_ROWS));

        String sql = filtered
                ? """
                  SELECT id, executed_at, method, url, status_code, elapsed_ms, size_bytes, request_json, error_message
                  FROM request_history
                  WHERE LOWER(url) LIKE LOWER(?) ESCAPE '\\' OR LOWER(method) LIKE LOWER(?) ESCAPE '\\'
                  ORDER BY executed_at DESC
                  LIMIT ?
                  """
                : """
                  SELECT id, executed_at, method, url, status_code, elapsed_ms, size_bytes, request_json, error_message
                  FROM request_history
                  ORDER BY executed_at DESC
                  LIMIT ?
                  """;

        List<HistoryEntry> result = new ArrayList<>();
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            if (filtered) {
                String pattern = "%" + escapeLike(trimmed) + "%";
                ps.setString(1, pattern);
                ps.setString(2, pattern);
                ps.setInt(3, safeLimit);
            } else {
                ps.setInt(1, safeLimit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new HistoryEntry(
                            rs.getLong("id"),
                            rs.getLong("executed_at"),
                            parseMethod(rs.getString("method")),
                            rs.getString("url"),
                            rs.getInt("status_code"),
                            rs.getDouble("elapsed_ms"),
                            rs.getLong("size_bytes"),
                            rs.getString("request_json"),
                            rs.getString("error_message")
                    ));
                }
            }
        } catch (SQLException ex) {
            log.warn("Gagal membaca riwayat request dari SQLite", ex);
        } finally {
            lock.unlock();
        }
        return result;
    }

    public void deleteById(long id) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM request_history WHERE id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (SQLException ex) {
            log.warn("Gagal menghapus entri history id={}", id, ex);
        } finally {
            lock.unlock();
        }
    }

    public void clearAll() {
        lock.lock();
        try (Statement stmt = connection.createStatement()) {
            stmt.executeUpdate("DELETE FROM request_history");
        } catch (SQLException ex) {
            log.warn("Gagal membersihkan history", ex);
        } finally {
            lock.unlock();
        }
    }

    private void pruneOldRows() throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                DELETE FROM request_history
                WHERE id NOT IN (
                    SELECT id FROM request_history ORDER BY executed_at DESC LIMIT ?
                )
                """)) {
            ps.setInt(1, MAX_HISTORY_ROWS);
            ps.executeUpdate();
        }
    }

    private static HttpMethod parseMethod(String value) {
        try {
            return HttpMethod.valueOf(value);
        } catch (Exception ignored) {
            return HttpMethod.GET;
        }
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (!connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ex) {
            log.warn("Gagal menutup koneksi SQLite history", ex);
        } finally {
            lock.unlock();
        }
    }
}