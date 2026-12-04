package com.hwservice.copilot.analytics;

import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryError;
import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryResult;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** AC-63 attempt limit and AC-62 / ADR-004 §5 fail-closed audit, counted in code (not by the prompt). */
class AnalyticsTurnTest {

    final QueryExecutor executor = mock(QueryExecutor.class);
    final QueryAuditLog audit = mock(QueryAuditLog.class);
    final JsonMapper json = JsonMapper.builder().build();

    AnalyticsTurn turn() {
        return new AnalyticsTurn("s1", "Ile reklamacji?", new SqlGuard(), executor, audit, json);
    }

    static String args(String sql) {
        return "{\"sql\":\"" + sql + "\"}";
    }

    @Test
    void threeFailedAttemptsExhaustTheTurnAndAFourthIsNeverExecuted() {
        when(audit.start(anyString(), anyString(), anyString())).thenReturn(1L, 2L, 3L);
        when(executor.run(anyString())).thenThrow(new QueryError("Błąd SQL: Column \"X\" not found"));
        var turn = turn();

        turn.runSql(args("SELECT x FROM products"));
        turn.runSql(args("DELETE FROM products"));
        assertThat(turn.exhausted()).isFalse();
        turn.runSql(args("SELECT y FROM products"));
        assertThat(turn.exhausted()).isTrue();

        String fourth = turn.runSql(args("SELECT name FROM products"));

        assertThat(fourth).contains("limit");
        verify(executor, times(2)).run(anyString());
        verify(audit).rejected(eq("s1"), anyString(), eq("DELETE FROM products"), anyString());
        verify(audit).rejected(eq("s1"), anyString(), eq("SELECT name FROM products"), anyString());
    }

    @Test
    void successOnTheThirdAttemptAnswersNormally() {
        when(audit.start(anyString(), anyString(), anyString())).thenReturn(1L, 2L, 3L);
        when(executor.run(anyString()))
                .thenThrow(new QueryError("Błąd SQL"))
                .thenThrow(new QueryError("Błąd SQL"))
                .thenReturn(new QueryResult(List.of("name"), List.of(List.of("Nexon X15")), false, 3));
        var turn = turn();

        turn.runSql(args("SELECT a FROM products"));
        turn.runSql(args("SELECT b FROM products"));
        String out = turn.runSql(args("SELECT name FROM products"));

        assertThat(turn.exhausted()).isFalse();
        assertThat(out).contains("Nexon X15");
        assertThat(turn.lastExecuted()).hasValueSatisfying(e -> assertThat(e.sql()).isEqualTo("SELECT name FROM products"));
        verify(audit).finish(eq(3L), eq(QueryAuditLog.Outcome.EXECUTED), eq(1), eq(false), any(), any(Long.class));
    }

    @Test
    void auditFailureAbortsTheQueryBeforeExecution() {
        when(audit.start(anyString(), anyString(), anyString())).thenThrow(new IllegalStateException("db down"));
        var turn = turn();

        assertThatThrownBy(() -> turn.runSql(args("SELECT name FROM products")))
                .isInstanceOf(IllegalStateException.class);
        verify(executor, never()).run(anyString());
    }

    @Test
    void malformedArgumentsCountAsARejectedAttempt() {
        var turn = turn();
        String out = turn.runSql("not json");
        assertThat(out).contains("\"ok\":false");
        verify(audit).rejected(eq("s1"), anyString(), anyString(), anyString());
    }
}
