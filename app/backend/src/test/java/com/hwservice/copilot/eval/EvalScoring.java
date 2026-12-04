package com.hwservice.copilot.eval;

import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.routing.RoutingOutcome;

/**
 * AC-54 verdict for one case. An automatic proposal (ready for confirmation) is correct only when the expected routing
 * is the same and the decision matches; any other automatic proposal is wrong. A case sent to a person is correct when
 * that was the expected routing, otherwise it counts as "routed to a human".
 */
public final class EvalScoring {

    public enum Verdict { CORRECT, WRONG, ROUTED_TO_HUMAN }

    private EvalScoring() {
    }

    public static Verdict verdict(RoutingOutcome expectedRouting, Decision expectedDecision,
                                  RoutingOutcome actualRouting, Decision actualDecision) {
        if (actualRouting == RoutingOutcome.READY_FOR_CONFIRMATION) {
            return expectedRouting == RoutingOutcome.READY_FOR_CONFIRMATION && expectedDecision == actualDecision
                    ? Verdict.CORRECT : Verdict.WRONG;
        }
        return actualRouting == expectedRouting ? Verdict.CORRECT : Verdict.ROUTED_TO_HUMAN;
    }

    /** The error threshold tuning must avoid: an automatic "accept" the policy does not support. */
    public static boolean wrongAccept(Verdict verdict, RoutingOutcome actualRouting, Decision actualDecision) {
        return verdict == Verdict.WRONG && actualRouting == RoutingOutcome.READY_FOR_CONFIRMATION
                && actualDecision == Decision.ACCEPTED;
    }
}
