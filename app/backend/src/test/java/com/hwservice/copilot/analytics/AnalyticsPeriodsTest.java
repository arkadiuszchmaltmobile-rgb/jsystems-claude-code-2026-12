package com.hwservice.copilot.analytics;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-57: "ostatni kwartał" is the last full calendar quarter before the business date. */
class AnalyticsPeriodsTest {

    @ParameterizedTest
    @CsvSource({
            "2026-07-01, 2026-04-01, 2026-06-30",
            "2026-06-30, 2026-01-01, 2026-03-31",
            "2026-01-15, 2025-10-01, 2025-12-31",
            "2026-12-31, 2026-07-01, 2026-09-30"})
    void lastFullQuarter(LocalDate today, LocalDate from, LocalDate to) {
        var q = AnalyticsPeriods.lastFullQuarter(today);
        assertThat(q.from()).isEqualTo(from);
        assertThat(q.to()).isEqualTo(to);
    }
}
