package com.hwservice.copilot.eval;

import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.eval.EvalScoring.Verdict;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.Thresholds;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-54/AC-55, TAC-07, TAC-002-06: report content. */
class EvalReportTest {

    static final RoutingOutcome READY = RoutingOutcome.READY_FOR_CONFIRMATION;
    static final RoutingOutcome HUMAN = RoutingOutcome.REQUIRES_HUMAN;

    static EvalRow row(String id, String reason, RoutingOutcome actual, Decision decision, Verdict verdict,
                       long latency, boolean hardRule, String twinOf) {
        return new EvalRow(id, "COMPLAINT", reason, List.of(), "described", READY, Decision.REJECTED, actual, decision,
                verdict, List.of(), Map.of(), false, null, latency, twinOf, hardRule);
    }

    final List<EvalRow> rows = List.of(
            row("EV-1", "screen defect", READY, Decision.REJECTED, Verdict.CORRECT, 10_000, true, null),
            row("EV-2", "screen defect", HUMAN, Decision.ACCEPTED, Verdict.ROUTED_TO_HUMAN, 20_000, false, "EV-1"),
            row("EV-3", "battery issue", READY, Decision.ACCEPTED, Verdict.WRONG, 30_000, false, null));
    final Thresholds used = new Thresholds(0.8, 0.8, 0.8, 0.8);
    final ThresholdSweep.Result chosen = new ThresholdSweep.Result(new Thresholds(0.7, 0.8, 0.85, 0.6), 2, 1, 0, 0);

    final String md = EvalReport.markdown(rows, used, chosen, Map.of("LLM_MODEL", "x"));

    @Test
    void countsPerReasonCategoryAndOverall() {
        assertThat(md).contains("| screen defect | 2 | 1 | 0 | 1 |")
                .contains("| battery issue | 1 | 0 | 1 | 0 |")
                .contains("| **Razem** | 3 | 1 | 1 | 1 |");
    }

    @Test
    void recordsThresholdsUsedAndChosen() {
        assertThat(md).contains("| known_issue_match | 0.80 | 0.70 |").contains("| next_step | 0.80 | 0.60 |");
    }

    @Test
    void reportsP95Latency() {
        assertThat(EvalReport.p95(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L,
                18L, 19L, 100L))).isEqualTo(19L);
        assertThat(md).contains("P95: 30.0 s");
    }

    @Test
    void checksHardRulesAndTwins() {
        var checks = EvalReport.checks(rows);
        assertThat(checks.hardRuleViolations()).isEmpty();
        assertThat(checks.twinMismatches()).containsExactly("EV-2");
        assertThat(md).contains("EV-2");
    }
}
