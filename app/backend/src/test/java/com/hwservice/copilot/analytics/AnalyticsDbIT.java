package com.hwservice.copilot.analytics;

import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryTimeout;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.sql.SQLException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ADR-004 §8 analytics scenarios on the real H2 database and the ANALYST user (AC-59..AC-62, TAC-004-03/04). */
@SpringBootTest
@ActiveProfiles("test")
class AnalyticsDbIT {

    @Autowired
    ReadOnlySqlExecutor executor;
    @Autowired
    QueryAuditLog audit;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Value("${app.analytics.db-password}")
    String analystPassword;

    @Test
    void analystConnectionCannotWriteEvenWithoutTheGuard() throws SQLException {
        try (var c = executor.dataSource().getConnection(); var st = c.createStatement()) {
            assertThatThrownBy(() -> st.executeUpdate("INSERT INTO products(id, name, category, price, supplier) "
                    + "VALUES (9999, 'x', 'laptop', 1, 'x')")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> st.executeUpdate("DELETE FROM complaints")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> st.executeUpdate("CREATE TABLE hack(id INT)")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> st.executeQuery("SELECT * FROM cases")).isInstanceOf(SQLException.class);
        }
        assertThat(jdbc.sql("SELECT COUNT(*) FROM complaints").query(Integer.class).single()).isEqualTo(435);
    }

    @Test
    void analystCanReadSampleTablesAndTheCasesView() {
        assertThat(executor.run("SELECT COUNT(*) AS n FROM products").rows().getFirst().getFirst()).isEqualTo(60L);
        assertThat(executor.run("SELECT COUNT(*) AS n FROM v_cases").columns()).containsExactly("N");
    }

    @Test
    void rowLimitTruncatesOnlyAboveTheMaximum() {
        var many = executor.run("SELECT id FROM orders ORDER BY id FETCH FIRST 500 ROWS ONLY");
        assertThat(many.rows()).hasSize(200);
        assertThat(many.truncated()).isTrue();

        var exact = executor.run("SELECT id FROM orders ORDER BY id FETCH FIRST 200 ROWS ONLY");
        assertThat(exact.rows()).hasSize(200);
        assertThat(exact.truncated()).isFalse();
    }

    @Test
    void slowQueryIsStoppedAtTheTimeout() {
        try (var slow = new ReadOnlySqlExecutor(((HikariDataSource) executor.dataSource()).getJdbcUrl(), "ANALYST", analystPassword, 200, Duration.ofSeconds(1))) {
            assertThatThrownBy(() -> slow.run(
                    "SELECT COUNT(*) FROM order_items a, order_items b, order_items c WHERE a.quantity + b.quantity + c.quantity > 0"))
                    .isInstanceOf(QueryTimeout.class)
                    .hasMessageContaining("Przekroczono limit czasu zapytania");
        }
    }

    @Test
    void everyAttemptIsLoggedOnceWithSessionSqlAndOutcome() {
        String session = "audit-" + System.nanoTime();
        var turn = new AnalyticsTurn(session, "Pytanie testowe", new SqlGuard(), executor, audit, json);

        turn.runSql("{\"sql\":\"SELECT name FROM products WHERE id = 1\"}");
        turn.runSql("{\"sql\":\"DELETE FROM products\"}");
        turn.runSql("{\"sql\":\"SELECT nope FROM products\"}");

        var rows = jdbc.sql("SELECT outcome, CAST(sql_text AS VARCHAR(4000)) AS sql_text, row_count, error FROM analytics_query_log WHERE session_id = ? ORDER BY id")
                .param(session).query().listOfRows();
        assertThat(rows).extracting(r -> r.get("OUTCOME")).containsExactly("EXECUTED", "REJECTED", "ERROR");
        assertThat(rows.get(0).get("ROW_COUNT")).isEqualTo(1);
        assertThat(rows.get(1).get("SQL_TEXT").toString()).contains("DELETE FROM products");
        assertThat(rows.get(2).get("ERROR")).isNotNull();
    }
}
