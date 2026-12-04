package com.hwservice.copilot.routing;

import com.hwservice.copilot.ai.port.Judgment;

/** Minimum probability per Jev judgment (AC-25). A probability equal to the threshold passes. */
public record Thresholds(double knownIssueMatch, double userCausedDamage, double recommendedDecision, double nextStep) {

    public double forJudgment(String name) {
        return switch (name) {
            case Judgment.KNOWN_ISSUE_MATCH -> knownIssueMatch;
            case Judgment.USER_CAUSED_DAMAGE -> userCausedDamage;
            case Judgment.RECOMMENDED_DECISION -> recommendedDecision;
            case Judgment.NEXT_STEP -> nextStep;
            default -> throw new IllegalArgumentException("Unknown judgment " + name);
        };
    }
}
