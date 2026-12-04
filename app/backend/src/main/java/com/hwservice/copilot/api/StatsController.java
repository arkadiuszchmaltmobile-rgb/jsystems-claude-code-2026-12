package com.hwservice.copilot.api;

import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.stats.OverrideStatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** {@code GET /api/stats/overrides?from&to} (ADR-004 §5); default: the 90 days up to the business date. */
@RestController
public class StatsController {

    static final int DEFAULT_DAYS = 90;

    private final OverrideStatsService stats;
    private final BusinessDateProvider businessDate;

    public StatsController(OverrideStatsService stats, BusinessDateProvider businessDate) {
        this.stats = stats;
        this.businessDate = businessDate;
    }

    @GetMapping("/api/stats/overrides")
    OverrideStatsService.Stats overrides(@RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to) {
        LocalDate end = to == null || to.isBlank() ? businessDate.businessDate() : parse(to);
        LocalDate start = from == null || from.isBlank() ? end.minusDays(DEFAULT_DAYS) : parse(from);
        if (start.isAfter(end)) {
            throw new ApiProblem(400, "Data początkowa nie może być późniejsza niż końcowa");
        }
        return stats.overrides(start, end);
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new ApiProblem(400, "Podaj datę w formacie RRRR-MM-DD");
        }
    }
}
