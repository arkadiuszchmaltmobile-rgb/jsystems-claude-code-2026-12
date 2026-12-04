package com.hwservice.copilot.routing;

import com.hwservice.copilot.domain.Decision;

import java.util.List;

/** Routing outcome, proposed decision, Polish reason and the rule ids or judgment names that triggered it. */
public record RoutingResult(RoutingOutcome outcome, Decision proposedDecision, String reasonPl, List<String> triggers) {
}
