package com.hwservice.copilot.api;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.cases.CaseRecord;
import com.hwservice.copilot.cases.CaseRepository.ListRow;
import com.hwservice.copilot.cases.CaseRepository.MessageRow;
import com.hwservice.copilot.cases.EvaluationRow;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.domain.DecisionSource;
import com.hwservice.copilot.domain.FieldWarning;
import com.hwservice.copilot.routing.StepNames;
import com.hwservice.copilot.rules.RuleResult;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderSnapshot;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Response DTOs of ADR-001 §4.3, shaped for the Angular client and AI SDK {@code UIMessage}. */
public final class CaseViews {

    private CaseViews() {
    }

    public record Form(Integer orderId, Integer productId, String category, String model, LocalDate purchaseDate,
                       String reasonCategory, String description) {
    }

    public record Step(String name, String state) {
    }

    public record Jev(String name, String label, String value, String valueLabel, double probability,
                      double threshold, boolean belowThreshold) {
    }

    public record Routing(String outcome, String reason, List<String> triggers) {
    }

    public record Evaluation(int sequence, List<Step> steps, String failedStep, String failedStepLabel,
                             ImageDescription imageDescription, List<RuleResult> rules, List<Jev> jev,
                             Routing routing, Decision proposedDecision, String proposalLabel,
                             Proposal.Conflict conflict, LocalDate businessDate) {
    }

    public record Part(String type, String text) {
    }

    public record Metadata(String kind, Integer evaluationSequence, Instant createdAt) {
    }

    public record Message(String id, String role, List<Part> parts, Metadata metadata) {
    }

    public record Actions(boolean canConfirm, boolean canDecide, boolean canReevaluate, boolean canRetry) {
    }

    public record Detail(UUID id, String number, CaseType type, CaseStatus status, Instant createdAt,
                         LocalDate businessDate, String productName, Form form, Boolean orderFound,
                         OrderSnapshot orderSnapshot, List<FieldWarning> warnings, String imageUrl,
                         Evaluation latestEvaluation, List<Message> messages, Map<String, Object> decision,
                         Actions actions) {
    }

    public record ListItem(UUID id, String number, Instant createdAt, CaseType type, String productName,
                           Decision proposedDecision, Decision finalDecision, String status,
                           DecisionSource decisionSource) {
    }

    public static ListItem listItem(ListRow r) {
        return new ListItem(r.id(), r.number(), r.createdAt(), r.type(), r.productName(), r.proposedDecision(),
                r.finalDecision(), r.status() == CaseStatus.DECIDED ? "DECIDED" : "AWAITING", r.decisionSource());
    }

    public static Detail detail(CaseRecord c, EvaluationRow e, List<MessageRow> messages, boolean running) {
        Map<String, Object> decision = null;
        if (c.finalDecision() != null) {
            decision = new java.util.LinkedHashMap<>();
            decision.put("final", c.finalDecision());
            decision.put("source", c.decisionSource());
            decision.put("comment", c.decisionComment());
            decision.put("decidedAt", c.decidedAt());
        }
        boolean open = !running && c.status() != CaseStatus.PROCESSING && c.status() != CaseStatus.DECIDED;
        var actions = new Actions(
                open && c.status() == CaseStatus.READY_FOR_CONFIRMATION && c.proposedDecision() != null,
                open,
                open && e != null,
                open && e != null && e.failedStep != null);
        return new Detail(c.id(), c.number(), c.type(), c.status(), c.createdAt(), c.businessDate(), c.productName(),
                new Form(c.orderId(), c.productId(), c.category(), c.model(), c.purchaseDate(), c.reasonCategory(),
                        c.description()),
                c.orderFound(), c.orderSnapshot(), c.warnings(), "/api/cases/" + c.id() + "/image",
                e == null ? null : evaluation(e), messages.stream().map(CaseViews::message).toList(), decision,
                actions);
    }

    static Evaluation evaluation(EvaluationRow e) {
        List<Jev> jev = e.jev == null ? List.of() : e.jev.all().stream().map(j -> {
            double t = e.thresholds.forJudgment(j.name());
            return new Jev(j.name(), judgmentLabel(j.name()), j.value(), valueLabel(j.value()), j.probability(), t,
                    j.probability() < t);
        }).toList();
        return new Evaluation(e.sequence, e.steps.stream().map(s -> new Step(s.name(), s.state().name())).toList(),
                e.failedStep, e.failedStep == null ? null : StepNames.pl(e.failedStep), e.imageDescription,
                e.rules == null ? List.of() : e.rules.rules(), jev,
                e.routingOutcome == null ? null : new Routing(e.routingOutcome.name(), e.routingReason, e.routingTriggers),
                e.proposedDecision, e.proposalLabel, e.conflict, e.businessDate);
    }

    static Message message(MessageRow m) {
        return new Message(m.id(), m.role(), List.of(new Part("text", m.text())),
                new Metadata(m.kind(), m.evaluationSequence(), m.createdAt()));
    }

    public static String judgmentLabel(String name) {
        return switch (name) {
            case Judgment.KNOWN_ISSUE_MATCH -> "Zgodność ze znanym problemem";
            case Judgment.USER_CAUSED_DAMAGE -> "Uszkodzenie z winy użytkownika";
            case Judgment.RECOMMENDED_DECISION -> "Rekomendowana decyzja";
            case Judgment.NEXT_STEP -> "Następny krok";
            default -> name;
        };
    }

    public static String valueLabel(String value) {
        return switch (value) {
            case "yes" -> "tak";
            case "no" -> "nie";
            case "accept" -> "uznać / przyjąć";
            case "reject" -> "odrzucić";
            case "partial_refund" -> "częściowy zwrot";
            case "decide_automatically" -> "propozycja decyzji";
            case "send_to_human" -> "decyzja człowieka";
            case "ask_for_more_information" -> "dodatkowe informacje";
            default -> value;
        };
    }
}
