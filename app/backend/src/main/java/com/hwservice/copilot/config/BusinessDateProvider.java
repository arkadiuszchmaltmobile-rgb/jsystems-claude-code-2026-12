package com.hwservice.copilot.config;

import java.time.LocalDate;

/** The single source of "today" (ADR-001 §3.3). Reading the system clock date is not allowed in production code. */
@FunctionalInterface
public interface BusinessDateProvider {
    LocalDate businessDate();
}
