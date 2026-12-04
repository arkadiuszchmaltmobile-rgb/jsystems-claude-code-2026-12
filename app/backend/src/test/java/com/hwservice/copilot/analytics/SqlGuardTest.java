package com.hwservice.copilot.analytics;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-004 §3.4 step 2 and §8: the guard decides in code, whatever the model generated (AC-58). */
class SqlGuardTest {

    final SqlGuard guard = new SqlGuard();

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT name FROM products",
            "select p.name, count(*) from complaints c join products p on p.id = c.product_id group by p.name",
            "WITH t AS (SELECT * FROM orders) SELECT COUNT(*) FROM t",
            "SELECT id FROM orders UNION SELECT order_id FROM complaints",
            "SELECT * FROM products WHERE name = 'a;b'",
            "SeLeCt COUNT(*) FROM V_CASES",
            "SELECT * FROM PUBLIC.customers"})
    void acceptsSingleSelectOnAllowedTables(String sql) {
        assertThat(guard.check(sql)).isInstanceOf(SqlGuard.Accepted.class);
    }

    @Test
    void acceptedResultListsTablesWithoutCteNames() {
        var result = (SqlGuard.Accepted) guard.check(
                "WITH recent AS (SELECT * FROM orders WHERE order_date > DATE '2026-01-01') "
                        + "SELECT p.name FROM recent r JOIN order_items i ON i.order_id = r.id JOIN products p ON p.id = i.product_id");
        assertThat(result.tables()).containsExactlyInAnyOrder("orders", "order_items", "products");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE FROM orders",
            "UPDATE products SET price = 0",
            "INSERT INTO products(id) VALUES (999)",
            "DROP TABLE orders",
            "SELECT 1; DROP TABLE orders",
            "sElEcT * fRoM products; dElEtE fRoM products",
            "SELECT * FROM products /* x */; DELETE FROM products",
            "SELECT * FROM products -- komentarz\n; DELETE FROM products",
            "SELECT * FROM CSVREAD('C:/x.csv')",
            "SELECT FILE_READ('C:/Windows/win.ini')",
            "CALL 1",
            "SELECT * INTO backup FROM products",
            "SELECT * FROM orders FOR UPDATE",
            "SELECT * FROM cases",
            "SELECT * FROM case_messages",
            "SELECT * FROM analytics_query_log",
            "SELECT * FROM INFORMATION_SCHEMA.TABLES",
            "SELECT * FROM products;",
            "to nie jest SQL",
            ""})
    void rejectsEverythingElseWithAPolishReason(String sql) {
        var result = guard.check(sql);
        assertThat(result).isInstanceOf(SqlGuard.Rejected.class);
        assertThat(((SqlGuard.Rejected) result).reasonPl()).isNotBlank().doesNotContain("Exception");
    }

    @Test
    void rejectsNull() {
        assertThat(guard.check(null)).isInstanceOf(SqlGuard.Rejected.class);
    }
}
