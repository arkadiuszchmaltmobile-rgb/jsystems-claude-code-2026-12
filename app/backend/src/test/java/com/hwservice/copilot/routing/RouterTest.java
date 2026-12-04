package com.hwservice.copilot.routing;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.rules.OrderPresence;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.rules.RulesResult;
import com.hwservice.copilot.rules.RuleInput;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;
import com.hwservice.copilot.sampledata.ProductCardRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** PRD 11.5 steps 1-8, AC-17, AC-25..AC-29, AC-33. */
class RouterTest {

    static RulesEngine rules;
    static final Thresholds T = new Thresholds(0.80, 0.80, 0.80, 0.80);
    final Router router = new Router();

    @BeforeAll
    static void setUp() {
        var catalog = KnownIssueCatalog.load(new ProductCardRepository(Path.of("../../course-materials/exercise-data/kb")));
        rules = new RulesEngine(() -> LocalDate.parse("2026-07-01"), catalog);
    }

    static ImageDescription okComplaintImage() {
        return ImageDescription.complaint(true, true, null, false, null, null, ImageDescription.Tri.NO, "ok");
    }

    static ImageDescription okReturnImage(ImageDescription.SignsOfUse signs) {
        return ImageDescription.forReturn(true, true, null, signs, ImageDescription.Tri.YES, true, ImageDescription.Tri.YES, "ok");
    }

    static JevJudgments jev(String decision, double decisionP, String nextStep, double nextP) {
        return new JevJudgments(
                new Judgment(Judgment.KNOWN_ISSUE_MATCH, "yes", 0.93),
                new Judgment(Judgment.USER_CAUSED_DAMAGE, "no", 0.88),
                new Judgment(Judgment.RECOMMENDED_DECISION, decision, decisionP),
                new Judgment(Judgment.NEXT_STEP, nextStep, nextP),
                "typesafe/jev-1.13", "{}");
    }

    static JevJudgments acceptAuto() {
        return jev("accept", 0.90, "decide_automatically", 0.86);
    }

    static RulesResult complaintRules(String product, String reason, LocalDate purchase, OrderPresence order, String status) {
        return rules.evaluate(new RuleInput(CaseType.COMPLAINT, reason, purchase, order, status, product, okComplaintImage()));
    }

    static RulesResult returnRules(LocalDate purchase, ImageDescription image) {
        return rules.evaluate(new RuleInput(CaseType.RETURN, "changed mind", purchase, OrderPresence.FOUND, "completed", "Nexon X15", image));
    }

    RoutingInput complaintInput(RulesResult r, JevJudgments j) {
        return new RoutingInput(null, CaseType.COMPLAINT, "battery issue", OrderPresence.FOUND, r, okComplaintImage(), j, T, false);
    }

    @Test
    void happyPathComplaintIsReadyWithAccept() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        var result = router.route(complaintInput(r, acceptAuto()));
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.READY_FOR_CONFIRMATION);
        assertThat(result.proposedDecision()).isEqualTo(Decision.ACCEPTED);
    }

    @Test
    void step1AiFailureWinsOverHardRule() {
        var r = returnRules(LocalDate.parse("2026-06-16"), okReturnImage(ImageDescription.SignsOfUse.NONE));
        var input = new RoutingInput("JEV", CaseType.RETURN, "changed mind", OrderPresence.FOUND, r, okReturnImage(ImageDescription.SignsOfUse.NONE), null, T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(result.triggers()).contains("JEV");
    }

    @Test
    void step2HardRuleRejectsEvenWhenJevAcceptsWithHighProbability() {
        var r = returnRules(LocalDate.parse("2026-06-16"), okReturnImage(ImageDescription.SignsOfUse.NONE));
        var input = new RoutingInput(null, CaseType.RETURN, "changed mind", OrderPresence.FOUND, r, okReturnImage(ImageDescription.SignsOfUse.NONE),
                jev("accept", 0.99, "decide_automatically", 0.99), T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.READY_FOR_CONFIRMATION);
        assertThat(result.proposedDecision()).isEqualTo(Decision.REJECTED);
        assertThat(result.triggers()).containsExactly("ZW-1");
    }

    @Test
    void step2CancelledOrderRejects() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "cancelled");
        var result = router.route(complaintInput(r, acceptAuto()));
        assertThat(result.proposedDecision()).isEqualTo(Decision.REJECTED);
        assertThat(result.triggers()).contains("OG-1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"NOT_GIVEN", "NOT_FOUND"})
    void step3MissingOrderRequiresHuman(String presence) {
        var order = OrderPresence.valueOf(presence);
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), order, null);
        var input = new RoutingInput(null, CaseType.COMPLAINT, "battery issue", order, r, okComplaintImage(), acceptAuto(), T, false);
        assertThat(router.route(input).outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
    }

    @Test
    void step3DamagedInTransportRequiresHumanWithAllJudgmentsAbove() {
        var r = complaintRules("Velar Slim 17", "damaged in transport", LocalDate.parse("2026-06-20"), OrderPresence.FOUND, "completed");
        var input = new RoutingInput(null, CaseType.COMPLAINT, "damaged in transport", OrderPresence.FOUND, r, okComplaintImage(), acceptAuto(), T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(result.proposedDecision()).isEqualTo(Decision.ACCEPTED);
    }

    @Test
    void step3WrongItemDeliveredRequiresHuman() {
        var r = returnRules(LocalDate.parse("2026-06-25"), okReturnImage(ImageDescription.SignsOfUse.NONE));
        var input = new RoutingInput(null, CaseType.RETURN, "wrong item delivered", OrderPresence.FOUND, r, okReturnImage(ImageDescription.SignsOfUse.NONE), acceptAuto(), T, false);
        assertThat(router.route(input).outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
    }

    @Test
    void step3PartialRefundCandidateRequiresHumanWithPartialRefund() {
        var image = okReturnImage(ImageDescription.SignsOfUse.MINOR);
        var r = returnRules(LocalDate.parse("2026-06-25"), image);
        var input = new RoutingInput(null, CaseType.RETURN, "changed mind", OrderPresence.FOUND, r, image, jev("partial_refund", 0.9, "decide_automatically", 0.9), T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(result.proposedDecision()).isEqualTo(Decision.PARTIAL_REFUND);
        assertThat(result.triggers()).contains("ZW-4");
    }

    @Test
    void step3JevPartialRefundOutsideZw4IsNotProposed() {
        var image = okReturnImage(ImageDescription.SignsOfUse.NONE);
        var r = returnRules(LocalDate.parse("2026-06-25"), image);
        var input = new RoutingInput(null, CaseType.RETURN, "changed mind", OrderPresence.FOUND, r, image, jev("partial_refund", 0.9, "decide_automatically", 0.9), T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(result.proposedDecision()).isNull();
        assertThat(result.reasonPl()).containsIgnoringCase("częściowy zwrot poza warunkami ZW-4");
    }

    @Test
    void step3AcceptForDefectWithoutCardRequiresHuman() {
        var r = complaintRules("Nieznany Model 1", "manufacturing defect", LocalDate.parse("2026-01-10"), OrderPresence.FOUND, "completed");
        var input = new RoutingInput(null, CaseType.COMPLAINT, "manufacturing defect", OrderPresence.FOUND, r, okComplaintImage(), acceptAuto(), T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(result.triggers()).contains("RK-6");
    }

    @Test
    void step4JudgmentBelowThresholdRequiresHuman() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        var low = new JevJudgments(new Judgment(Judgment.KNOWN_ISSUE_MATCH, "yes", 0.93), new Judgment(Judgment.USER_CAUSED_DAMAGE, "no", 0.55),
                new Judgment(Judgment.RECOMMENDED_DECISION, "accept", 0.9), new Judgment(Judgment.NEXT_STEP, "decide_automatically", 0.9), "m", "{}");
        var result = router.route(complaintInput(r, low));
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(result.triggers()).containsExactly(Judgment.USER_CAUSED_DAMAGE);
        assertThat(result.proposedDecision()).isEqualTo(Decision.ACCEPTED);
    }

    @Test
    void thresholdIsInclusive() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        assertThat(router.route(complaintInput(r, jev("accept", 0.80, "decide_automatically", 0.80))).outcome())
                .isEqualTo(RoutingOutcome.READY_FOR_CONFIRMATION);
    }

    @Test
    void step5UnusableImageNeedsInfo() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        var unusable = ImageDescription.complaint(false, false, "NOT_A_DEVICE", false, null, null, ImageDescription.Tri.UNCLEAR, "kot");
        var input = new RoutingInput(null, CaseType.COMPLAINT, "battery issue", OrderPresence.FOUND, r, unusable, acceptAuto(), T, false);
        var result = router.route(input);
        assertThat(result.outcome()).isEqualTo(RoutingOutcome.NEEDS_INFO);
        assertThat(result.proposedDecision()).isNull();
    }

    @Test
    void step5JevAsksForMoreInformation() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        assertThat(router.route(complaintInput(r, jev("accept", 0.9, "ask_for_more_information", 0.9))).outcome())
                .isEqualTo(RoutingOutcome.NEEDS_INFO);
    }

    @Test
    void step6JevSendsToHuman() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        assertThat(router.route(complaintInput(r, jev("accept", 0.9, "send_to_human", 0.9))).outcome())
                .isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
    }

    @Test
    void step8ConflictChangesReadyToHuman() {
        var r = complaintRules("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"), OrderPresence.FOUND, "completed");
        var first = router.route(complaintInput(r, acceptAuto()));
        var after = router.applyConflict(first, true);
        assertThat(after.outcome()).isEqualTo(RoutingOutcome.REQUIRES_HUMAN);
        assertThat(after.triggers()).contains("konflikt");
        assertThat(router.applyConflict(first, false)).isEqualTo(first);
    }

    @Test
    void expectedLabelsFollowOutcome() {
        assertThat(ProposalLabels.expected(CaseType.RETURN, RoutingOutcome.READY_FOR_CONFIRMATION, Decision.ACCEPTED)).isEqualTo("Zwrot przyjęty");
        assertThat(ProposalLabels.expected(CaseType.RETURN, RoutingOutcome.READY_FOR_CONFIRMATION, Decision.REJECTED)).isEqualTo("Zwrot odrzucony");
        assertThat(ProposalLabels.expected(CaseType.COMPLAINT, RoutingOutcome.READY_FOR_CONFIRMATION, Decision.ACCEPTED)).isEqualTo("Reklamacja uznana — naprawa lub wymiana");
        assertThat(ProposalLabels.expected(CaseType.COMPLAINT, RoutingOutcome.READY_FOR_CONFIRMATION, Decision.REJECTED)).isEqualTo("Reklamacja odrzucona");
        assertThat(ProposalLabels.expected(CaseType.RETURN, RoutingOutcome.REQUIRES_HUMAN, Decision.PARTIAL_REFUND)).isEqualTo("Częściowy zwrot — do decyzji człowieka");
        assertThat(ProposalLabels.expected(CaseType.COMPLAINT, RoutingOutcome.REQUIRES_HUMAN, Decision.ACCEPTED)).isEqualTo("Wymaga decyzji człowieka");
        assertThat(ProposalLabels.expected(CaseType.COMPLAINT, RoutingOutcome.NEEDS_INFO, null)).isEqualTo("Potrzebne dodatkowe informacje");
    }
}
