package com.hwservice.copilot.pipeline;

import com.hwservice.copilot.ai.port.AiPorts.DecisionAgent;
import com.hwservice.copilot.ai.port.AiPorts.ImageAnalyzer;
import com.hwservice.copilot.ai.port.AiPorts.JevClient;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.api.ApiProblem;
import com.hwservice.copilot.cases.CaseRecord;
import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.cases.CaseRepository.MessageRow;
import com.hwservice.copilot.cases.EvaluationRow;
import com.hwservice.copilot.cases.EvaluationRow.Mode;
import com.hwservice.copilot.cases.EvaluationRow.StepStatus;
import com.hwservice.copilot.config.AppProperties;
import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.image.ImageService;
import com.hwservice.copilot.routing.Router;
import com.hwservice.copilot.routing.RoutingInput;
import com.hwservice.copilot.routing.RoutingResult;
import com.hwservice.copilot.routing.StepNames;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.streaming.ProgressHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

/**
 * Runs IMAGE → RULES → JEV → ROUTING → PROPOSAL → ROUTING_FINAL for one case (ADR-001 §3.7). The evaluation is saved
 * after every step; an AI step failure ends the run with REQUIRES_HUMAN and a failure message (PRD 4.11).
 */
public class CasePipeline {

    private static final Logger log = LoggerFactory.getLogger(CasePipeline.class);

    private final CaseRepository cases;
    private final ImageService images;
    private final ImageAnalyzer imageAnalyzer;
    private final JevClient jev;
    private final DecisionAgent agent;
    private final RulesEngine rules;
    private final Router router;
    private final ProgressHub hub;
    private final ExecutorService executor;
    private final BusinessDateProvider businessDate;
    private final AppProperties props;

    public CasePipeline(CaseRepository cases, ImageService images, ImageAnalyzer imageAnalyzer, JevClient jev,
                        DecisionAgent agent, RulesEngine rules, Router router, ProgressHub hub,
                        ExecutorService executor, BusinessDateProvider businessDate, AppProperties props) {
        this.cases = cases;
        this.images = images;
        this.imageAnalyzer = imageAnalyzer;
        this.jev = jev;
        this.agent = agent;
        this.rules = rules;
        this.router = router;
        this.hub = hub;
        this.executor = executor;
        this.businessDate = businessDate;
        this.props = props;
    }

    /** Starts a run in the background; false when a run for this case is already active. */
    public boolean start(UUID caseId, Mode mode) {
        if (!hub.tryClaim(caseId)) {
            return false;
        }
        try {
            claimStatus(caseId);
            executor.submit(() -> {
                try {
                    execute(caseId, mode);
                } finally {
                    hub.release(caseId);
                }
            });
            return true;
        } catch (RuntimeException e) {
            hub.release(caseId);
            throw e;
        }
    }

    /** Runs synchronously on the calling thread (tests, evaluation runner). */
    public void runNow(UUID caseId, Mode mode) {
        if (!hub.tryClaim(caseId)) {
            throw ApiProblem.conflict("Ocena sprawy już trwa");
        }
        try {
            claimStatus(caseId);
            execute(caseId, mode);
        } finally {
            hub.release(caseId);
        }
    }

    private void claimStatus(UUID caseId) {
        if (!cases.markProcessing(caseId, Instant.now())) {
            throw ApiProblem.conflict("Sprawa ma już decyzję końcową");
        }
    }

    private interface AiStep {
        void run();
    }

    private void execute(UUID caseId, Mode mode) {
        try {
            doExecute(caseId, mode);
        } catch (RuntimeException e) {
            log.error("Pipeline for case {} failed unexpectedly", caseId, e);
            cases.updateStatus(caseId, CaseStatus.REQUIRES_HUMAN, null, Instant.now());
            hub.publish(caseId, "failed", Map.of("step", "PIPELINE",
                    "message", "Ocena sprawy nie powiodła się. Decyzję podejmuje pracownik."));
        }
    }

    private void doExecute(UUID caseId, Mode mode) {
        CaseRecord c = cases.find(caseId).orElseThrow();
        EvaluationRow previous = cases.latestEvaluation(caseId).orElse(null);
        Instant deadline = Instant.now().plus(budget());
        EvaluationRow e = prepare(caseId, mode, previous);
        cases.saveEvaluation(e);
        List<String> additions = chatAdditions(caseId);

        // IMAGE
        if (e.stateOf("IMAGE") == StepStatus.DONE) {
            publishStep(caseId, "IMAGE", StepStatus.DONE);
        } else {
            aiStep(e, "IMAGE", deadline, () -> e.imageDescription =
                    imageAnalyzer.analyze(c.type(), c.category(), c.model(), images.load(caseId)));
        }

        // RULES (pure code, always recomputed from the current inputs)
        mark(e, "RULES", StepStatus.RUNNING, null);
        e.rules = rules.evaluate(CaseFacts.ruleInput(c, e.imageDescription));
        mark(e, "RULES", StepStatus.DONE, null);

        // JEV
        if (e.failedStep != null) {
            mark(e, "JEV", StepStatus.SKIPPED, null);
        } else if (e.stateOf("JEV") == StepStatus.DONE) {
            publishStep(caseId, "JEV", StepStatus.DONE);
        } else {
            aiStep(e, "JEV", deadline, () -> e.jev =
                    jev.judge(CaseFacts.jevState(c, e.rules, e.imageDescription, additions)));
        }

        // ROUTING
        RoutingResult routing = route(c, e);

        // PROPOSAL + ROUTING_FINAL
        if (e.failedStep != null) {
            mark(e, "PROPOSAL", StepStatus.SKIPPED, null);
        } else {
            var holder = new Proposal[1];
            RoutingResult beforeAgent = routing;
            aiStep(e, "PROPOSAL", deadline, () -> holder[0] =
                    agent.propose(CaseFacts.proposalFacts(c, e, beforeAgent, additions)));
            if (holder[0] != null) {
                Proposal p = holder[0];
                routing = router.applyConflict(routing, p.hasConflict());
                e.conflict = p.conflict();
                e.proposalLabel = p.decisionLabel();
                cases.insertMessage(new MessageRow(messageId(), caseId, "assistant", "proposal", p.messageMarkdown(),
                        e.id, e.sequence, Instant.now()));
            } else {
                routing = route(c, e);
            }
        }

        e.routingOutcome = routing.outcome();
        e.proposedDecision = routing.proposedDecision();
        e.routingReason = routing.reasonPl();
        e.routingTriggers = routing.triggers();
        e.finishedAt = Instant.now();
        cases.saveEvaluation(e);

        CaseStatus status = CaseStatus.valueOf(routing.outcome().name());
        if (e.failedStep != null) {
            String error = e.steps.stream().filter(s -> s.name().equals(e.failedStep)).findFirst()
                    .map(EvaluationRow.StepState::error).orElse(null);
            String text = failureText(e.failedStep, error);
            cases.insertMessage(new MessageRow(messageId(), caseId, "assistant", "failure", text, e.id, e.sequence,
                    Instant.now()));
            cases.updateStatus(caseId, status, routing.proposedDecision(), Instant.now());
            hub.publish(caseId, "failed", Map.of("step", e.failedStep, "message", text));
        } else {
            cases.updateStatus(caseId, status, routing.proposedDecision(), Instant.now());
            hub.publish(caseId, "done", Map.of("status", status.name()));
        }
        log.info("Case {} evaluation #{} ({}) finished: {}", c.number(), e.sequence, mode, status);
    }

    private EvaluationRow prepare(UUID caseId, Mode mode, EvaluationRow previous) {
        var now = Instant.now();
        if (previous == null || mode == Mode.INITIAL) {
            return EvaluationRow.start(caseId, 1, Mode.INITIAL, props.thresholds(), businessDate.businessDate(), now);
        }
        if (mode == Mode.RETRY) {
            previous.mode = Mode.RETRY;
            previous.failedStep = null;
            previous.businessDate = businessDate.businessDate();
            for (String step : EvaluationRow.STEPS) {
                var state = previous.stateOf(step);
                if (state != StepStatus.DONE || step.equals("RULES")) {
                    previous.mark(step, StepStatus.PENDING, now, null);
                }
            }
            return previous;
        }
        var next = EvaluationRow.start(caseId, previous.sequence + 1, Mode.REEVALUATE, props.thresholds(),
                businessDate.businessDate(), now);
        if (previous.imageDescription != null && previous.stateOf("IMAGE") == StepStatus.DONE) {
            next.imageDescription = previous.imageDescription;
            next.mark("IMAGE", StepStatus.DONE, now, null);
        }
        return next;
    }

    private RoutingResult route(CaseRecord c, EvaluationRow e) {
        return router.route(new RoutingInput(e.failedStep, c.type(), c.reasonCategory(), CaseFacts.orderPresence(c),
                e.rules, e.imageDescription, e.jev, e.thresholds, false));
    }

    private void aiStep(EvaluationRow e, String step, Instant deadline, AiStep body) {
        mark(e, step, StepStatus.RUNNING, null);
        try {
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("budget");
            }
            body.run();
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("budget");
            }
            mark(e, step, StepStatus.DONE, null);
        } catch (RuntimeException ex) {
            String message = ex instanceof com.hwservice.copilot.ai.port.AiPorts.AiStepException
                    ? ex.getMessage()
                    : "budget".equals(ex.getMessage()) ? "Przekroczono czas oceny sprawy." : "Nieoczekiwany błąd kroku.";
            log.warn("Case {} step {} failed: {}", e.caseId, step, ex.toString());
            e.failedStep = step;
            mark(e, step, StepStatus.FAILED, message);
        }
    }

    private void mark(EvaluationRow e, String step, StepStatus status, String error) {
        e.mark(step, status, Instant.now(), error);
        cases.saveEvaluation(e);
        publishStep(e.caseId, step, status);
    }

    private void publishStep(UUID caseId, String step, StepStatus status) {
        hub.publish(caseId, "step", Map.of("step", step, "state", status.name()));
    }

    private List<String> chatAdditions(UUID caseId) {
        return cases.messages(caseId).stream()
                .filter(m -> "user".equals(m.role()) && "chat".equals(m.kind()))
                .map(MessageRow::text)
                .toList();
    }

    static String failureText(String step, String error) {
        return "Krok „" + StepNames.pl(step) + "” nie powiódł się"
                + (error == null || error.isBlank() ? "." : ": " + error)
                + " Sprawa wymaga decyzji pracownika. Możesz kliknąć **Spróbuj ponownie** albo podjąć decyzję ręcznie.";
    }

    public static String messageId() {
        return "msg_" + UUID.randomUUID().toString().replace("-", "");
    }

    private Duration budget() {
        Duration d = props.ai().caseBudget();
        return d == null ? Duration.ofSeconds(120) : d;
    }
}
