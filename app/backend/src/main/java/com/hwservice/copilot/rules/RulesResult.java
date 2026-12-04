package com.hwservice.copilot.rules;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.hwservice.copilot.sampledata.KnownIssue;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Output of the rules layer. Every date and number the agent may write comes from here (AC-13, AC-32).
 *
 * @param knownIssue         the known-issue entry that applies to the product and reason category, if any
 * @param knownIssueDecisive true when that entry decided RK-3 (qualifying, inside batch) or RK-4 (excluded)
 */
public record RulesResult(LocalDate businessDate, LocalDate purchaseDate, List<RuleResult> rules,
                          long daysSincePurchase, LocalDate warrantyEnd, KnownIssue knownIssue,
                          boolean knownIssueDecisive, boolean partialRefundCandidate,
                          List<String> failedHardRules, boolean productCardPresent) {

    public RuleResult rule(String id) {
        return rules.stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No rule " + id));
    }

    @JsonIgnore
    public Optional<KnownIssue> usedKnownIssue() {
        return knownIssueDecisive ? Optional.ofNullable(knownIssue) : Optional.empty();
    }

    @JsonIgnore
    public boolean hardRuleFailed() {
        return !failedHardRules.isEmpty();
    }

    /** Date and number tokens the proposal may contain (AC-32); policy constants included. */
    @JsonIgnore
    public Set<String> allowedNumbers() {
        var set = new LinkedHashSet<String>();
        set.add(businessDate.toString());
        set.add(purchaseDate.toString());
        set.add(warrantyEnd.toString());
        set.add(daysSincePurchase + " dni");
        set.add(daysSincePurchase + " dzień");
        set.add("14 dni");
        set.add("24 miesiące");
        set.add("24 miesięcy");
        set.add("6 miesięcy");
        if (knownIssue != null) {
            if (knownIssue.batchFrom() != null) {
                set.add(knownIssue.batchFrom().toString());
            }
            if (knownIssue.batchTo() != null) {
                set.add(knownIssue.batchTo().toString());
            }
        }
        rules.forEach(r -> extractDates(r.value(), set));
        return set;
    }

    private static void extractDates(String text, Set<String> into) {
        if (text == null) {
            return;
        }
        var m = java.util.regex.Pattern.compile("\\d{4}-\\d{2}-\\d{2}").matcher(text);
        while (m.find()) {
            into.add(m.group());
        }
    }
}
