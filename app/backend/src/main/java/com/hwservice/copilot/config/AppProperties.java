package com.hwservice.copilot.config;

import com.hwservice.copilot.routing.Thresholds;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;

/** Typed configuration, prefix {@code app} (ADR-001 §4.1). Values come from env vars / root .env (ADR-000 §7). */
@ConfigurationProperties("app")
public record AppProperties(LocalDate businessDate, String sampleDataDir, String dataDir, Models models,
                            OpenRouter openrouter, Ai ai, Jev jev, Analytics analytics) {

    public record Models(String llm, String image, String jev) {
    }

    public record OpenRouter(String apiKey, String baseUrl, String decisionsUrl) {
        @Override
        public String toString() {
            return "OpenRouter[baseUrl=" + baseUrl + ", decisionsUrl=" + decisionsUrl + ", apiKey=***]";
        }
    }

    public record Ai(Duration timeout, Duration caseBudget) {
    }

    public record Jev(JevThresholds thresholds) {
    }

    public record JevThresholds(double knownIssueMatch, double userCausedDamage, double recommendedDecision,
                                double nextStep) {
    }

    public record Analytics(int maxRows, Duration timeout, String dbPassword) {
        @Override
        public String toString() {
            return "Analytics[maxRows=" + maxRows + ", timeout=" + timeout + ", dbPassword=***]";
        }
    }

    public Thresholds thresholds() {
        var t = jev.thresholds();
        return new Thresholds(t.knownIssueMatch(), t.userCausedDamage(), t.recommendedDecision(), t.nextStep());
    }

    public Path sampleDataPath() {
        return Path.of(sampleDataDir).toAbsolutePath().normalize();
    }

    public Path dataPath() {
        return Path.of(dataDir).toAbsolutePath().normalize();
    }
}
