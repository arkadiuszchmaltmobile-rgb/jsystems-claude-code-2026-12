package com.hwservice.copilot.config;

import com.hwservice.copilot.routing.Router;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;
import com.hwservice.copilot.sampledata.ProductCardRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class CoreConfig {

    @Bean
    BusinessDateProvider businessDateProvider(AppProperties props) {
        var date = props.businessDate();
        return () -> date;
    }

    @Bean
    ProductCardRepository productCardRepository(AppProperties props) {
        return new ProductCardRepository(props.sampleDataPath().resolve("kb"));
    }

    @Bean
    KnownIssueCatalog knownIssueCatalog(ProductCardRepository cards) {
        return KnownIssueCatalog.load(cards);
    }

    @Bean
    RulesEngine rulesEngine(BusinessDateProvider businessDate, KnownIssueCatalog catalog) {
        return new RulesEngine(businessDate, catalog);
    }

    @Bean
    Router router() {
        return new Router();
    }

    /** Virtual-thread executor for pipeline runs and streams (ADR-000 D-01). */
    @Bean(destroyMethod = "shutdown")
    ExecutorService pipelineExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Sample CSV folder as Flyway placeholder for {@code CSVREAD} (ADR-004 §3.2); forward slashes for H2. */
    @Bean
    FlywayConfigurationCustomizer sampleDataPlaceholder(AppProperties props) {
        try {
            Files.createDirectories(props.dataPath().resolve("images"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String dir = props.sampleDataPath().toString().replace('\\', '/');
        return config -> config.placeholders(Map.of(
                "sampleDataDir", dir,
                "analyticsPassword", props.analytics().dbPassword()));
    }
}
