package com.hwservice.copilot.rules;

/** One row of the decision panel (AC-36). */
public record RuleResult(String id, String name, RuleOutcome outcome, String value, boolean hard) {
}
