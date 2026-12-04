package com.hwservice.copilot.eval;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.eval.EvalScoring.Verdict;
import com.hwservice.copilot.routing.Router;
import com.hwservice.copilot.routing.RoutingInput;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.Thresholds;
import com.hwservice.copilot.rules.OrderPresence;
import com.hwservice.copilot.rules.RuleInput;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;
import com.hwservice.copilot.sampledata.ProductCardRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-002 §3.7 offline threshold tuning and AC-54 scoring. */
class ThresholdSweepTest {

    static final RulesEngine RULES = new RulesEngine(() -> LocalDate.parse("2026-07-01"),
            KnownIssueCatalog.load(new ProductCardRepository(Path.of("../../course-materials/exercise-data/kb"))));
    static final ImageDescription PHOTO = ImageDescription.complaint(true, true, null, false, null, null,
            ImageDescription.Tri.NO, "Laptop bez uszkodzeń.");
    static final Thresholds DEFAULT = new Thresholds(0.8, 0.8, 0.8, 0.8);

    static RoutingInput input(double decisionP, double nextStepP) {
        var rules = RULES.evaluate(new RuleInput(CaseType.COMPLAINT, "battery issue", LocalDate.parse("2025-10-18"),
                OrderPresence.FOUND, "completed", "Nexon X15", PHOTO));
        var jev = new JevJudgments(new Judgment(Judgment.KNOWN_ISSUE_MATCH, "yes", 0.95),
                new Judgment(Judgment.USER_CAUSED_DAMAGE, "no", 0.95),
                new Judgment(Judgment.RECOMMENDED_DECISION, "accept", decisionP),
                new Judgment(Judgment.NEXT_STEP, "decide_automatically", nextStepP), "m", "{}");
        return new RoutingInput(null, CaseType.COMPLAINT, "battery issue", OrderPresence.FOUND, rules, PHOTO, jev,
                DEFAULT, false);
    }

    final ThresholdSweep sweep = new ThresholdSweep(new Router());

    /** A: should be accepted, but next_step is only 0.70. B: policy says human, Jev accepts with 0.60. */
    final List<ThresholdSweep.Row> rows = List.of(
            new ThresholdSweep.Row("A", input(0.95, 0.70), false, RoutingOutcome.READY_FOR_CONFIRMATION, Decision.ACCEPTED),
            new ThresholdSweep.Row("B", input(0.60, 0.95), false, RoutingOutcome.REQUIRES_HUMAN, Decision.ACCEPTED),
            new ThresholdSweep.Row("C", input(0.95, 0.95), true, RoutingOutcome.REQUIRES_HUMAN, Decision.ACCEPTED));

    @Test
    void scoresTheGivenThresholds() {
        var result = sweep.score(rows, DEFAULT);

        assertThat(result.correct()).isEqualTo(2);
        assertThat(result.routedToHuman()).isEqualTo(1);
        assertThat(result.wrong()).isZero();
        assertThat(result.wrongAccepts()).isZero();
    }

    @Test
    void bestCombinationMaximisesCorrectWithoutWrongAccepts() {
        var best = sweep.best(rows);

        assertThat(best.correct()).isEqualTo(3);
        assertThat(best.wrongAccepts()).isZero();
        assertThat(best.thresholds().nextStep()).isLessThanOrEqualTo(0.70);
        assertThat(best.thresholds().recommendedDecision()).isGreaterThan(0.60);
    }

    @Test
    void lowThresholdsThatAcceptBAreCountedAsWrongAccept() {
        var result = sweep.score(rows, new Thresholds(0.5, 0.5, 0.5, 0.5));

        assertThat(result.wrongAccepts()).isEqualTo(1);
        assertThat(result.wrong()).isEqualTo(1);
    }

    @Test
    void gridCoversFiftyToNinetyFivePercentInFivePointSteps() {
        assertThat(ThresholdSweep.GRID).hasSize(10).startsWith(0.50).endsWith(0.95);
    }

    @Test
    void verdictRules() {
        var ready = RoutingOutcome.READY_FOR_CONFIRMATION;
        var human = RoutingOutcome.REQUIRES_HUMAN;
        assertThat(EvalScoring.verdict(ready, Decision.ACCEPTED, ready, Decision.ACCEPTED)).isEqualTo(Verdict.CORRECT);
        assertThat(EvalScoring.verdict(ready, Decision.ACCEPTED, ready, Decision.REJECTED)).isEqualTo(Verdict.WRONG);
        assertThat(EvalScoring.verdict(human, Decision.ACCEPTED, ready, Decision.ACCEPTED)).isEqualTo(Verdict.WRONG);
        assertThat(EvalScoring.verdict(ready, Decision.ACCEPTED, human, Decision.ACCEPTED))
                .isEqualTo(Verdict.ROUTED_TO_HUMAN);
        assertThat(EvalScoring.verdict(human, Decision.REJECTED, human, Decision.ACCEPTED)).isEqualTo(Verdict.CORRECT);
    }
}
