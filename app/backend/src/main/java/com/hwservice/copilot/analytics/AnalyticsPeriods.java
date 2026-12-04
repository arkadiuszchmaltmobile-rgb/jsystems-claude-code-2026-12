package com.hwservice.copilot.analytics;

import java.time.LocalDate;

/** Period definitions the analytics prompt states as facts (AC-57). */
public final class AnalyticsPeriods {

    public record Period(LocalDate from, LocalDate to) {
    }

    private AnalyticsPeriods() {
    }

    /** The last full calendar quarter before the business date. */
    public static Period lastFullQuarter(LocalDate businessDate) {
        int firstMonth = (businessDate.getMonthValue() - 1) / 3 * 3 + 1;
        LocalDate currentQuarterStart = LocalDate.of(businessDate.getYear(), firstMonth, 1);
        return new Period(currentQuarterStart.minusMonths(3), currentQuarterStart.minusDays(1));
    }
}
