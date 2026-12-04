package com.hwservice.copilot.routing;

import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.rules.OrderPresence;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * PRD 11.5 routing, evaluated in exactly the documented order (ADR-001 §3.6). Pure function: reads only typed
 * inputs, never model prose.
 */
public class Router {

    private static final Set<String> FORCED_HUMAN_REASONS = Set.of("damaged in transport", "wrong item delivered");

    public RoutingResult route(RoutingInput in) {
        var rules = in.rules();

        // Step 1: any AI step failed.
        if (in.failedStep() != null) {
            Decision proposal = rules != null && rules.hardRuleFailed() ? Decision.REJECTED : null;
            return new RoutingResult(RoutingOutcome.REQUIRES_HUMAN, proposal,
                    "Krok " + StepNames.pl(in.failedStep()) + " nie powiódł się — decyzję podejmuje pracownik.",
                    List.of(in.failedStep()));
        }

        // Step 2: a hard rule failed -> reject, ready for confirmation.
        if (rules.hardRuleFailed()) {
            return new RoutingResult(RoutingOutcome.READY_FOR_CONFIRMATION, Decision.REJECTED,
                    "Niespełniona reguła twarda: " + String.join(", ", rules.failedHardRules()) + ".",
                    rules.failedHardRules());
        }

        var jev = in.jev();
        Decision jevDecision = Decision.fromJev(jev.recommendedDecision().value());

        // Step 3: cases that always go to a human.
        var triggers = new ArrayList<String>();
        var reasons = new ArrayList<String>();
        Decision proposal = jevDecision;
        if (in.order() == OrderPresence.NOT_GIVEN) {
            triggers.add("OG-1");
            reasons.add("nie podano numeru zamówienia, zamówienia nie można zweryfikować");
        } else if (in.order() == OrderPresence.NOT_FOUND) {
            triggers.add("OG-1");
            reasons.add("nie znaleziono zamówienia o podanym numerze");
        }
        if (FORCED_HUMAN_REASONS.contains(in.reasonCategory())) {
            triggers.add("kategoria");
            reasons.add("kategoria „" + in.reasonCategory() + "” zawsze wymaga decyzji człowieka");
        }
        if (in.type() == CaseType.RETURN && rules.partialRefundCandidate()) {
            triggers.add("ZW-4");
            reasons.add("drobne ślady użytkowania lub braki w ciągu 14 dni — propozycja częściowego zwrotu");
            proposal = Decision.PARTIAL_REFUND;
        } else if (jevDecision == Decision.PARTIAL_REFUND) {
            triggers.add(Judgment.RECOMMENDED_DECISION);
            reasons.add("częściowy zwrot poza warunkami ZW-4");
            proposal = null;
        }
        if (in.type() == CaseType.COMPLAINT && !rules.productCardPresent() && jevDecision == Decision.ACCEPTED) {
            triggers.add("RK-6");
            reasons.add("propozycja uznania wady dla produktu bez karty produktu");
        }
        if (!triggers.isEmpty()) {
            return new RoutingResult(RoutingOutcome.REQUIRES_HUMAN, proposal, capitalize(String.join("; ", reasons)) + ".",
                    List.copyOf(triggers));
        }

        // Step 4: any judgment below its threshold.
        var below = jev.all().stream()
                .filter(j -> j.probability() < in.thresholds().forJudgment(j.name()))
                .map(Judgment::name).toList();
        if (!below.isEmpty()) {
            return new RoutingResult(RoutingOutcome.REQUIRES_HUMAN, jevDecision,
                    "Niska pewność oceny Jev: " + String.join(", ", below) + ".", below);
        }

        // Step 5: unusable photo or Jev asks for more information.
        boolean imageUnusable = in.image() == null || !in.image().usableForDecision();
        if (imageUnusable || "ask_for_more_information".equals(jev.nextStep().value())) {
            return new RoutingResult(RoutingOutcome.NEEDS_INFO, null,
                    imageUnusable ? "Zdjęcie nie pozwala ocenić urządzenia — potrzebne nowe zdjęcie."
                            : "Jev wskazuje, że brakuje informacji do decyzji.",
                    List.of(imageUnusable ? "zdjęcie" : Judgment.NEXT_STEP));
        }

        // Step 6: Jev sends the case to a human.
        if ("send_to_human".equals(jev.nextStep().value())) {
            return new RoutingResult(RoutingOutcome.REQUIRES_HUMAN, jevDecision,
                    "Jev wskazuje, że sprawę powinien rozstrzygnąć człowiek.", List.of(Judgment.NEXT_STEP));
        }

        // Step 7: ready for confirmation with Jev's recommendation.
        return new RoutingResult(RoutingOutcome.READY_FOR_CONFIRMATION, jevDecision,
                "Reguły spełnione, oceny Jev powyżej progów.", List.of());
    }

    /** Step 8: a conflict reported by the agent's typed field moves the case to a human (AC-33). */
    public RoutingResult applyConflict(RoutingResult result, boolean conflict) {
        if (!conflict || result.outcome() == RoutingOutcome.REQUIRES_HUMAN && result.triggers().contains("konflikt")) {
            return result;
        }
        var triggers = new ArrayList<>(result.triggers());
        triggers.add("konflikt");
        return new RoutingResult(RoutingOutcome.REQUIRES_HUMAN, result.proposedDecision(),
                result.reasonPl() + " Agent wskazał konflikt między oceną a regułami lub Jev.", List.copyOf(triggers));
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
