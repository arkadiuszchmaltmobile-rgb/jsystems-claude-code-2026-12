package com.hwservice.copilot.ai.port;

/** One Jev judgment: value and probability 0-1 (AC-24). */
public record Judgment(String name, String value, double probability) {
    public static final String KNOWN_ISSUE_MATCH = "known_issue_match";
    public static final String USER_CAUSED_DAMAGE = "user_caused_damage";
    public static final String RECOMMENDED_DECISION = "recommended_decision";
    public static final String NEXT_STEP = "next_step";
}
