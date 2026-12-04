package com.hwservice.copilot.analytics;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import java.time.Instant;

/**
 * {@code analytics_query_log} on the main data source (AC-62, ADR-004 §3.4 step 4). A query is logged before it runs:
 * if the insert fails the exception propagates and the query never executes (fail closed). The pre-insert carries
 * outcome {@code ERROR} so an interrupted run still leaves a row; {@link #finish} sets the real outcome.
 */
public class QueryAuditLog {

    public enum Outcome { EXECUTED, REJECTED, ERROR }

    private final JdbcClient jdbc;

    public QueryAuditLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long start(String sessionId, String question, String sql) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO analytics_query_log(session_id, created_at, question, sql_text, outcome, truncated, error)
                        VALUES (:session, :at, :question, :sql, 'ERROR', FALSE, 'nie zakończono')""")
                .param("session", sessionId).param("at", Instant.now()).param("question", clip(question, 2000))
                .param("sql", sql).update(keys, "id");
        return keys.getKey().longValue();
    }

    public void finish(long id, Outcome outcome, Integer rowCount, boolean truncated, String error, long durationMs) {
        jdbc.sql("""
                        UPDATE analytics_query_log SET outcome = :outcome, row_count = :rows, truncated = :truncated,
                        error = :error, duration_ms = :ms WHERE id = :id""")
                .param("outcome", outcome.name()).param("rows", rowCount).param("truncated", truncated)
                .param("error", clip(error, 1000)).param("ms", (int) Math.min(Integer.MAX_VALUE, durationMs))
                .param("id", id).update();
    }

    public void rejected(String sessionId, String question, String sql, String reason) {
        jdbc.sql("""
                        INSERT INTO analytics_query_log(session_id, created_at, question, sql_text, outcome, truncated, error)
                        VALUES (:session, :at, :question, :sql, 'REJECTED', FALSE, :error)""")
                .param("session", sessionId).param("at", Instant.now()).param("question", clip(question, 2000))
                .param("sql", sql).param("error", clip(reason, 1000)).update();
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
