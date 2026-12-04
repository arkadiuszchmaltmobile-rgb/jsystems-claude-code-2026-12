package com.hwservice.copilot.eval;

import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.eval.EvalScoring.Verdict;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.rules.RuleOutcome;

import java.util.List;
import java.util.Map;

/** One evaluated case as written to the JSON report (raw row, AC-54). */
public record EvalRow(String id, String type, String reasonCategory, List<String> tags, String imageSource,
                      RoutingOutcome expectedRouting, Decision expectedDecision, RoutingOutcome actualRouting,
                      Decision actualDecision, Verdict verdict, List<Judgment> jev, Map<String, RuleOutcome> rules,
                      boolean conflict, String failedStep, long latencyMs, String twinOf, boolean hardRuleFailed) {
}
