package com.hwservice.copilot.ai.port;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.List;

/** The four Jev judgments plus the served model and the raw response kept for audit (ADR-002 §4). */
public record JevJudgments(Judgment knownIssueMatch, Judgment userCausedDamage, Judgment recommendedDecision,
                           Judgment nextStep, String model, String raw) {

    @JsonIgnore
    public List<Judgment> all() {
        return List.of(knownIssueMatch, userCausedDamage, recommendedDecision, nextStep);
    }
}
