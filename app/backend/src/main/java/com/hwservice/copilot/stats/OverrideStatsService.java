package com.hwservice.copilot.stats;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Phase 3 override statistics (ADR-004 §3.5, AC-65). An override is a decision with source {@code HUMAN} whose final
 * decision differs from the AI proposal of the latest evaluation (kept on the case as {@code proposed_decision}).
 */
public class OverrideStatsService {

    public record Row(String key, int decisions, int overrides, double share) {
    }

    public record Stats(LocalDate from, LocalDate to, Row total, List<Row> byType, List<Row> byReasonCategory,
                        List<Row> byProduct) {
    }

    private record Decided(String type, String reason, String product, String proposed, String fin, String source) {
        boolean override() {
            return "HUMAN".equals(source) && !Objects.equals(proposed, fin);
        }
    }

    private final JdbcClient jdbc;
    private final ZoneId zone;

    public OverrideStatsService(JdbcClient jdbc, ZoneId zone) {
        this.jdbc = jdbc;
        this.zone = zone;
    }

    /** Decisions whose {@code decided_at} falls on a day from {@code from} to {@code to}, inclusive. */
    public Stats overrides(LocalDate from, LocalDate to) {
        var decided = jdbc.sql("""
                        SELECT type, reason_category, product_name, proposed_decision, final_decision, decision_source
                        FROM cases WHERE status = 'DECIDED' AND decided_at >= :start AND decided_at < :end""")
                .param("start", from.atStartOfDay(zone).toOffsetDateTime())
                .param("end", to.plusDays(1).atStartOfDay(zone).toOffsetDateTime())
                .query((rs, n) -> new Decided(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6)))
                .list();
        return new Stats(from, to, row("total", decided), group(decided, Decided::type),
                group(decided, Decided::reason), group(decided, Decided::product));
    }

    private static List<Row> group(List<Decided> decided, Function<Decided, String> key) {
        var groups = new TreeMap<String, List<Decided>>();
        decided.forEach(d -> groups.computeIfAbsent(key.apply(d), k -> new ArrayList<>()).add(d));
        var rows = new ArrayList<Row>();
        for (Map.Entry<String, List<Decided>> e : groups.entrySet()) {
            rows.add(row(e.getKey(), e.getValue()));
        }
        return List.copyOf(rows);
    }

    private static Row row(String key, List<Decided> list) {
        int overrides = (int) list.stream().filter(Decided::override).count();
        return new Row(key, list.size(), overrides, list.isEmpty() ? 0.0 : (double) overrides / list.size());
    }
}
