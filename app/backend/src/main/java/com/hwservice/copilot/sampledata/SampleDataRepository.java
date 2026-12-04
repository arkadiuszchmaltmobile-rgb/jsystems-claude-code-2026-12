package com.hwservice.copilot.sampledata;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Read-only access to the sample tables (AC-51): SELECT statements only. */
@Repository
public class SampleDataRepository {

    public record Customer(int id, String name, String country) {
    }

    public record OrderItem(int productId, String name, String category, int quantity) {
    }

    public record HistoryCounts(int complaints, int returns, int savedCases) {
    }

    public record OrderSnapshot(int orderId, LocalDate orderDate, String status, Customer customer,
                                List<OrderItem> items, HistoryCounts history) {
    }

    public record PastCase(String source, String reference, LocalDate date, String productName, String type,
                           String reasonCategory, String decision) {
    }

    public record Product(int id, String name, String category, String supplier) {
    }

    private final JdbcClient jdbc;

    public SampleDataRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<OrderSnapshot> findOrder(int orderId) {
        return jdbc.sql("""
                        SELECT o.id, o.order_date, o.status, c.id AS cid, c.name AS cname, c.country
                        FROM orders o JOIN customers c ON c.id = o.customer_id WHERE o.id = :id""")
                .param("id", orderId)
                .query((rs, n) -> new Object[]{rs.getInt("id"), rs.getObject("order_date", LocalDate.class),
                        rs.getString("status"), new Customer(rs.getInt("cid"), rs.getString("cname"), rs.getString("country"))})
                .optional()
                .map(row -> {
                    var customer = (Customer) row[3];
                    return new OrderSnapshot((Integer) row[0], (LocalDate) row[1], (String) row[2], customer,
                            items(orderId), historyCounts(customer.id()));
                });
    }

    private List<OrderItem> items(int orderId) {
        return jdbc.sql("""
                        SELECT p.id, p.name, p.category, i.quantity FROM order_items i
                        JOIN products p ON p.id = i.product_id WHERE i.order_id = :id ORDER BY i.id""")
                .param("id", orderId)
                .query((rs, n) -> new OrderItem(rs.getInt("id"), rs.getString("name"), rs.getString("category"),
                        rs.getInt("quantity")))
                .list();
    }

    public HistoryCounts historyCounts(int customerId) {
        int complaints = count("""
                SELECT COUNT(*) FROM complaints c JOIN orders o ON o.id = c.order_id
                WHERE o.customer_id = :cid AND c.type = 'complaint'""", customerId);
        int returns = count("""
                SELECT COUNT(*) FROM complaints c JOIN orders o ON o.id = c.order_id
                WHERE o.customer_id = :cid AND c.type = 'return'""", customerId);
        int saved = count("""
                SELECT COUNT(*) FROM cases k JOIN orders o ON o.id = k.order_id WHERE o.customer_id = :cid""", customerId);
        return new HistoryCounts(complaints, returns, saved);
    }

    private int count(String sql, int customerId) {
        return jdbc.sql(sql).param("cid", customerId).query(Integer.class).single();
    }

    /** Earlier complaints and returns of a customer plus earlier saved cases (chat tool, ADR-002 §3.6). */
    public List<PastCase> customerHistory(int customerId) {
        var past = jdbc.sql("""
                        SELECT c.id, c.created_at, p.name, c.type, c.reason_category, c.decision
                        FROM complaints c JOIN orders o ON o.id = c.order_id JOIN products p ON p.id = c.product_id
                        WHERE o.customer_id = :cid ORDER BY c.created_at""")
                .param("cid", customerId)
                .query((rs, n) -> new PastCase("historia", "zgłoszenie " + rs.getInt("id"),
                        rs.getObject("created_at", LocalDate.class), rs.getString("name"), rs.getString("type"),
                        rs.getString("reason_category"), rs.getString("decision")))
                .list();
        var saved = jdbc.sql("""
                        SELECT k.number, k.business_date, k.product_name, k.type, k.reason_category, k.final_decision
                        FROM cases k JOIN orders o ON o.id = k.order_id WHERE o.customer_id = :cid ORDER BY k.created_at""")
                .param("cid", customerId)
                .query((rs, n) -> new PastCase("sprawa", rs.getString("number"),
                        rs.getObject("business_date", LocalDate.class), rs.getString("product_name"),
                        "COMPLAINT".equals(rs.getString("type")) ? "complaint" : "return",
                        rs.getString("reason_category"), rs.getString("final_decision")))
                .list();
        return java.util.stream.Stream.concat(past.stream(), saved.stream()).toList();
    }

    public Optional<Product> findProduct(int productId) {
        return jdbc.sql("SELECT id, name, category, supplier FROM products WHERE id = :id")
                .param("id", productId)
                .query((rs, n) -> new Product(rs.getInt("id"), rs.getString("name"), rs.getString("category"),
                        rs.getString("supplier")))
                .optional();
    }
}
