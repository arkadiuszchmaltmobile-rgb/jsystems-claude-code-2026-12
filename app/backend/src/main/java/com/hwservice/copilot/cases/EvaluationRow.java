package com.hwservice.copilot.cases;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.Thresholds;
import com.hwservice.copilot.rules.RulesResult;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One pipeline run (ADR-000 §5 Evaluation). Mutable while the run progresses; saved after every step so finished
 * steps survive a failure (PRD 4.11).
 */
public class EvaluationRow {

    public enum Mode { INITIAL, REEVALUATE, RETRY }

    public enum StepStatus { PENDING, RUNNING, DONE, FAILED, SKIPPED }

    public record StepState(String name, StepStatus state, Instant startedAt, Instant finishedAt, String error) {
    }

    public static final List<String> STEPS = List.of("IMAGE", "RULES", "JEV", "PROPOSAL");

    public UUID id;
    public UUID caseId;
    public int sequence;
    public Mode mode;
    public List<StepState> steps = new ArrayList<>();
    public String failedStep;
    public ImageDescription imageDescription;
    public RulesResult rules;
    public JevJudgments jev;
    public Thresholds thresholds;
    public RoutingOutcome routingOutcome;
    public String routingReason;
    public List<String> routingTriggers = List.of();
    public Decision proposedDecision;
    public String proposalLabel;
    public Proposal.Conflict conflict;
    public LocalDate businessDate;
    public Instant createdAt;
    public Instant finishedAt;

    public static EvaluationRow start(UUID caseId, int sequence, Mode mode, Thresholds thresholds,
                                      LocalDate businessDate, Instant now) {
        var row = new EvaluationRow();
        row.id = UUID.randomUUID();
        row.caseId = caseId;
        row.sequence = sequence;
        row.mode = mode;
        row.thresholds = thresholds;
        row.businessDate = businessDate;
        row.createdAt = now;
        STEPS.forEach(s -> row.steps.add(new StepState(s, StepStatus.PENDING, null, null, null)));
        return row;
    }

    public void mark(String step, StepStatus status, Instant now, String error) {
        for (int i = 0; i < steps.size(); i++) {
            var s = steps.get(i);
            if (s.name().equals(step)) {
                Instant started = status == StepStatus.RUNNING ? now : s.startedAt();
                Instant finished = status == StepStatus.RUNNING || status == StepStatus.PENDING ? null : now;
                steps.set(i, new StepState(step, status, started, finished, error));
            }
        }
    }

    public StepStatus stateOf(String step) {
        return steps.stream().filter(s -> s.name().equals(step)).map(StepState::state).findFirst()
                .orElse(StepStatus.PENDING);
    }
}
