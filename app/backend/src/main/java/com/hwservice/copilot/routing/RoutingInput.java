package com.hwservice.copilot.routing;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.rules.OrderPresence;
import com.hwservice.copilot.rules.RulesResult;

/** Inputs of PRD 11.5. {@code failedStep} is null unless an AI step failed; {@code jev} is null only then. */
public record RoutingInput(String failedStep, CaseType type, String reasonCategory, OrderPresence order,
                           RulesResult rules, ImageDescription image, JevJudgments jev, Thresholds thresholds,
                           boolean conflict) {
}
