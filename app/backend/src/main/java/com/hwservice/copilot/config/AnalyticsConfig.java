package com.hwservice.copilot.config;

import com.hwservice.copilot.ai.openrouter.PromptRepository;
import com.hwservice.copilot.ai.openrouter.ResponsesAnalyticsAgent;
import com.hwservice.copilot.ai.openrouter.ResponsesGateway;
import com.hwservice.copilot.analytics.AnalyticsAgent;
import com.hwservice.copilot.analytics.AnalyticsSessions;
import com.hwservice.copilot.analytics.QueryAuditLog;
import com.hwservice.copilot.analytics.ReadOnlySqlExecutor;
import com.hwservice.copilot.analytics.SqlGuard;
import com.hwservice.copilot.stats.OverrideStatsService;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.time.ZoneId;

/** Phase 2 analytics and Phase 3 statistics wiring (ADR-004 §3.1, §3.4, §3.5). */
@Configuration
public class AnalyticsConfig {

    /**
     * The database part of a JDBC URL. On a database already open in this JVM, H2 runs URL settings as {@code SET}
     * commands that need admin rights; this includes {@code ACCESS_MODE_DATA=r} (verified, ADR-004 §3.1 spike), so
     * the ADR fallback applies: the SELECT-only ANALYST grant is the database protection next to the code guard.
     */
    static String databaseUrl(String url) {
        int settings = url.indexOf(';');
        return settings < 0 ? url : url.substring(0, settings);
    }

    @Bean
    SqlGuard sqlGuard() {
        return new SqlGuard();
    }

    /** Same database as the main pool, from its resolved URL (a property lookup would re-resolve random parts). */
    @Bean(destroyMethod = "close")
    ReadOnlySqlExecutor analyticsExecutor(DataSource main, AppProperties props) {
        if (!(main instanceof HikariDataSource hikari)) {
            throw new IllegalStateException("Analytics needs the main Hikari data source URL");
        }
        return new ReadOnlySqlExecutor(databaseUrl(hikari.getJdbcUrl()), "ANALYST", props.analytics().dbPassword(),
                props.analytics().maxRows(), props.analytics().timeout());
    }

    @Bean
    QueryAuditLog queryAuditLog(JdbcClient jdbc) {
        return new QueryAuditLog(jdbc);
    }

    @Bean
    AnalyticsSessions analyticsSessions() {
        return new AnalyticsSessions();
    }

    /** Phase 3 (ADR-004 §3.5); days of {@code decided_at} are counted in the server's time zone. */
    @Bean
    OverrideStatsService overrideStatsService(JdbcClient jdbc) {
        return new OverrideStatsService(jdbc, ZoneId.systemDefault());
    }

    @Bean
    AnalyticsAgent analyticsAgent(ResponsesGateway gateway, AppProperties props) {
        return new ResponsesAnalyticsAgent(gateway, PromptRepository.read("prompts/analytics.md"), props.models().llm());
    }
}
