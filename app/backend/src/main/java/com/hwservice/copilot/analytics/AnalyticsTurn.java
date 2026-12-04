package com.hwservice.copilot.analytics;

import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryError;
import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryResult;
import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryTimeout;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * One user question in the analytics chat: handles every {@code run_sql} tool call (guard → audit → execute) and
 * counts failed attempts in code (AC-63: first attempt + at most 2 corrections).
 */
public class AnalyticsTurn {

    public static final int MAX_ATTEMPTS = 3;
    static final int MODEL_ROWS = 50;

    public record Executed(String sql, QueryResult result) {
    }

    private final String sessionId;
    private final String question;
    private final SqlGuard guard;
    private final QueryExecutor executor;
    private final QueryAuditLog audit;
    private final JsonMapper json;
    private int failures;
    private Executed last;

    public AnalyticsTurn(String sessionId, String question, SqlGuard guard, QueryExecutor executor, QueryAuditLog audit,
                         JsonMapper json) {
        this.sessionId = sessionId;
        this.question = question;
        this.guard = guard;
        this.executor = executor;
        this.audit = audit;
        this.json = json;
    }

    /** True after the third failed attempt with no successful query in this turn. */
    public boolean exhausted() {
        return failures >= MAX_ATTEMPTS && last == null;
    }

    public Optional<Executed> lastExecuted() {
        return Optional.ofNullable(last);
    }

    /** Runs one tool call and returns the JSON tool output for the model. */
    public String runSql(String argumentsJson) {
        String sql = sqlOf(argumentsJson);
        if (failures >= MAX_ATTEMPTS) {
            audit.rejected(sessionId, question, sql == null ? argumentsJson : sql, "Wyczerpano limit prób");
            return error("Wyczerpano limit prób zapytań dla tego pytania.");
        }
        if (sql == null) {
            failures++;
            audit.rejected(sessionId, question, String.valueOf(argumentsJson), "Brak parametru sql");
            return error("Brak parametru sql w wywołaniu narzędzia.");
        }
        var check = guard.check(sql);
        if (check instanceof SqlGuard.Rejected rejected) {
            failures++;
            audit.rejected(sessionId, question, sql, rejected.reasonPl());
            return error(rejected.reasonPl());
        }
        long id = audit.start(sessionId, question, sql);
        long started = System.nanoTime();
        try {
            QueryResult result = executor.run(sql);
            audit.finish(id, QueryAuditLog.Outcome.EXECUTED, result.rows().size(), result.truncated(), null,
                    result.durationMs());
            last = new Executed(sql, result);
            var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("columns", result.columns());
            out.put("rowCount", result.rows().size());
            out.put("truncated", result.truncated());
            out.put("rows", result.rows().subList(0, Math.min(MODEL_ROWS, result.rows().size())));
            if (result.rows().size() > MODEL_ROWS) {
                out.put("note", "Pokazano pierwsze " + MODEL_ROWS + " wierszy; pełna tabela trafi do użytkownika.");
            }
            return json.writeValueAsString(out);
        } catch (QueryTimeout | QueryError e) {
            failures++;
            audit.finish(id, QueryAuditLog.Outcome.ERROR, null, false, e.getMessage(),
                    (System.nanoTime() - started) / 1_000_000);
            return error(e.getMessage());
        }
    }

    private String sqlOf(String argumentsJson) {
        try {
            JsonNode node = json.readTree(argumentsJson == null ? "" : argumentsJson);
            String sql = node == null ? null : node.path("sql").asString(null);
            return sql == null || sql.isBlank() ? null : sql.strip();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String error(String messagePl) {
        return json.writeValueAsString(Map.of("ok", false, "error", messagePl,
                "attemptsLeft", Math.max(0, MAX_ATTEMPTS - failures)));
    }
}
