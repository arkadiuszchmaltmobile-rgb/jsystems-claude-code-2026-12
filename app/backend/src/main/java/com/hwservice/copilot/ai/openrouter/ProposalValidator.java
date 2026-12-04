package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.ai.port.ProposalFacts;
import com.hwservice.copilot.routing.ProposalLabels;

import java.time.Period;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Code checks of the agent proposal (ADR-002 §3.5, D-LLM-04). Returns Polish error texts; empty list = valid. The
 * errors are appended to the regeneration request, so they are phrased as instructions for the model.
 */
public class ProposalValidator {

    public static final String NOTICE = "To jest propozycja decyzji. Ostateczną decyzję podejmuje pracownik.";

    private static final Pattern RULE_ID = Pattern.compile("^(OG|ZW|RK)-\\d$");
    private static final Pattern ISO_DATE = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}\\b");
    private static final Pattern PL_DATE = Pattern.compile("\\b\\d{1,2}\\.\\d{1,2}\\.\\d{4}\\b");
    private static final Pattern DAYS = Pattern.compile("(\\d+)\\s*(dni|dzień|dnia|dniach)\\b");
    private static final Pattern MONTHS = Pattern.compile("(\\d+)\\s*(miesiąc\\p{L}*|miesięc\\p{L}*|mies\\.)");
    private static final Pattern EMOJI = Pattern.compile("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{1F900}-\\x{1F9FF}]");

    public List<String> validate(ProposalFacts facts, Proposal p) {
        var errors = new ArrayList<String>();
        String text = p.messageMarkdown() == null ? "" : p.messageMarkdown();

        String expected = p.hasConflict() ? facts.expectedLabelWithConflict() : facts.expectedLabel();
        if (!ProposalLabels.ALL.contains(p.decisionLabel()) || !expected.equals(p.decisionLabel())) {
            errors.add("Nieprawidłowa etykieta decyzji „" + p.decisionLabel() + "”; wymagana etykieta: „" + expected + "”.");
        } else if (!text.contains(expected)) {
            errors.add("Sekcja Decyzja musi zawierać etykietę „" + expected + "”.");
        }

        int d = text.indexOf("**Decyzja**");
        int u = text.indexOf("**Uzasadnienie**");
        int k = text.indexOf("**Kolejne kroki**");
        if (d < 0 || u < 0 || k < 0 || !(d < u && u < k)) {
            errors.add("Wiadomość musi zawierać sekcje **Decyzja**, **Uzasadnienie**, **Kolejne kroki** w tej kolejności.");
        }

        for (String id : decidingRules(facts)) {
            boolean cited = p.citedRuleIds() != null && p.citedRuleIds().contains(id);
            if (!cited || !text.contains(id)) {
                errors.add("Uzasadnienie musi wskazać regułę " + id + " (w tekście i w citedRuleIds).");
            }
        }

        var allowedDates = facts.rules().allowedNumbers();
        Matcher m = ISO_DATE.matcher(text);
        while (m.find()) {
            if (!allowedDates.contains(m.group()) && !inDescription(facts, m.group())) {
                errors.add("Data " + m.group() + " nie pochodzi z wyników reguł; używaj tylko dat z bloku faktów.");
            }
        }
        if (PL_DATE.matcher(text).find()) {
            errors.add("Daty zapisuj w formacie RRRR-MM-DD, tak jak w bloku faktów.");
        }
        checkCounts(facts, text, DAYS, allowedDays(facts), "dni", errors);
        checkCounts(facts, text, MONTHS, allowedMonths(facts), "miesięcy", errors);

        if (!text.contains(NOTICE)) {
            errors.add("Brak obowiązkowego zdania: „" + NOTICE + "” (propozycja decyzji).");
        }
        if (EMOJI.matcher(text).find()) {
            errors.add("Wiadomość nie może zawierać emoji.");
        }
        facts.rules().usedKnownIssue().ifPresent(issue -> {
            if (!text.contains(issue.quote())) {
                errors.add("Uzasadnienie musi zawierać dosłowny cytat z karty produktu: \"" + issue.quote() + "\".");
            }
        });
        return errors;
    }

    /** Rule ids that decided the outcome: routing triggers that are rule ids plus failed hard rules (AC-31). */
    static Set<String> decidingRules(ProposalFacts facts) {
        var ids = new HashSet<String>(facts.rules().failedHardRules());
        facts.routing().triggers().stream().filter(t -> RULE_ID.matcher(t).matches()).forEach(ids::add);
        facts.rules().usedKnownIssue().ifPresent(issue ->
                ids.add(issue.label() == com.hwservice.copilot.sampledata.KnownIssue.Label.QUALIFYING ? "RK-3" : "RK-4"));
        return ids;
    }

    private static Set<Long> allowedDays(ProposalFacts facts) {
        return new HashSet<>(List.of(facts.rules().daysSincePurchase(), 14L));
    }

    private static Set<Long> allowedMonths(ProposalFacts facts) {
        long months = Period.between(facts.rules().purchaseDate(), facts.rules().businessDate()).toTotalMonths();
        return new HashSet<>(List.of(24L, 6L, months));
    }

    private static void checkCounts(ProposalFacts facts, String text, Pattern pattern, Set<Long> allowed, String unit,
                                    List<String> errors) {
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            if (!allowed.contains(n) && !inDescription(facts, m.group(1) + " " + m.group(2).substring(0, Math.min(4, m.group(2).length())))) {
                errors.add("Liczba „" + n + " " + unit + "” nie pochodzi z wyników reguł; używaj tylko wartości z bloku faktów.");
            }
        }
    }

    /** Values quoted from the customer description (e.g. "po 5 miesiącach") are facts, not computations. */
    private static boolean inDescription(ProposalFacts facts, String token) {
        return facts.description() != null && facts.description().contains(token);
    }
}
