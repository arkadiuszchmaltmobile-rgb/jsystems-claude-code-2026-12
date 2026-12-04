package com.hwservice.copilot.analytics;

import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.time.Duration;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.List;

/**
 * Executes accepted analytics SQL as the SELECT-only {@code ANALYST} user (ADR-004 §3.1, §3.4 step 3): statement
 * timeout (AC-61) and a row limit that reports truncation (AC-60). The pool is private to this class, so it never
 * replaces the application's main {@code DataSource}.
 */
public class ReadOnlySqlExecutor implements QueryExecutor, AutoCloseable {

    /** H2 error code 57014: statement canceled (timeout). */
    private static final int H2_STATEMENT_CANCELED = 57014;

    public record QueryResult(List<String> columns, List<List<Object>> rows, boolean truncated, long durationMs) {
    }

    public static class QueryTimeout extends RuntimeException {
        public QueryTimeout(String messagePl) {
            super(messagePl);
        }
    }

    public static class QueryError extends RuntimeException {
        public QueryError(String messagePl) {
            super(messagePl);
        }
    }

    private final HikariDataSource dataSource;
    private final int maxRows;
    private final Duration timeout;

    public ReadOnlySqlExecutor(String jdbcUrl, String user, String password, int maxRows, Duration timeout) {
        this.maxRows = maxRows;
        this.timeout = timeout;
        var ds = new HikariDataSource();
        ds.setPoolName("analytics");
        ds.setJdbcUrl(jdbcUrl);
        ds.setUsername(user);
        ds.setPassword(password);
        ds.setMaximumPoolSize(2);
        ds.setMinimumIdle(0);
        ds.setReadOnly(true);
        ds.setAutoCommit(true);
        // Created lazily: the ANALYST user exists only after Flyway ran on the main data source.
        ds.setInitializationFailTimeout(-1);
        ds.setConnectionInitSql("SET QUERY_TIMEOUT " + timeout.toMillis());
        this.dataSource = ds;
    }

    DataSource dataSource() {
        return dataSource;
    }

    @Override
    public QueryResult run(String sql) {
        long started = System.nanoTime();
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.setQueryTimeout((int) Math.max(1, timeout.toSeconds()));
            statement.setMaxRows(maxRows + 1);
            try (ResultSet rs = statement.executeQuery(sql)) {
                var meta = rs.getMetaData();
                var columns = new ArrayList<String>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    columns.add(meta.getColumnLabel(i));
                }
                var rows = new ArrayList<List<Object>>();
                boolean truncated = false;
                while (rs.next()) {
                    if (rows.size() == maxRows) {
                        truncated = true;
                        break;
                    }
                    var row = new ArrayList<Object>(columns.size());
                    for (int i = 1; i <= columns.size(); i++) {
                        row.add(plain(rs.getObject(i)));
                    }
                    rows.add(row);
                }
                return new QueryResult(List.copyOf(columns), List.copyOf(rows), truncated,
                        (System.nanoTime() - started) / 1_000_000);
            }
        } catch (SQLTimeoutException e) {
            throw timeoutError();
        } catch (SQLException e) {
            if (e.getErrorCode() == H2_STATEMENT_CANCELED || "57014".equals(e.getSQLState())) {
                throw timeoutError();
            }
            throw new QueryError("Błąd SQL: " + firstLine(e.getMessage()));
        }
    }

    private QueryTimeout timeoutError() {
        return new QueryTimeout("Przekroczono limit czasu zapytania (" + timeout.toSeconds() + " s)");
    }

    /** JSON-friendly cell values; nulls are kept so the table shows an empty cell. */
    private static Object plain(Object value) throws SQLException {
        if (value == null || value instanceof Number && !(value instanceof BigDecimal) || value instanceof Boolean
                || value instanceof String) {
            return value;
        }
        if (value instanceof BigDecimal d) {
            return d;
        }
        if (value instanceof Clob clob) {
            return clob.getSubString(1, (int) Math.min(clob.length(), 4000));
        }
        if (value instanceof Temporal || value instanceof java.util.Date) {
            return value.toString();
        }
        return value.toString();
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "nieznany błąd";
        }
        String line = message.lines().findFirst().orElse(message);
        return line.length() > 300 ? line.substring(0, 300) : line;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
