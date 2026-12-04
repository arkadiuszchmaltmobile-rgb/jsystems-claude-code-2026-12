package com.hwservice.copilot.eval;

import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.eval.EvalScoring.Verdict;
import com.hwservice.copilot.routing.Router;
import com.hwservice.copilot.routing.RoutingInput;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.RoutingResult;
import com.hwservice.copilot.routing.Thresholds;

import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Offline threshold tuning (ADR-002 §3.7): re-runs the real {@link Router} on the stored rule results and Jev
 * probabilities for every threshold combination; no model calls. The agent's conflict flag is replayed as recorded
 * (approximation: the agent saw the routing of the thresholds used in the run).
 */
public class ThresholdSweep {

    public static final List<Double> GRID = IntStream.rangeClosed(10, 19).mapToObj(i -> i * 5 / 100.0).toList();

    public record Row(String caseId, RoutingInput input, boolean conflict, RoutingOutcome expectedRouting,
                      Decision expectedDecision) {
    }

    public record Result(Thresholds thresholds, int correct, int wrong, int routedToHuman, int wrongAccepts) {
    }

    private final Router router;

    public ThresholdSweep(Router router) {
        this.router = router;
    }

    public Result score(List<Row> rows, Thresholds t) {
        int correct = 0;
        int wrong = 0;
        int human = 0;
        int wrongAccepts = 0;
        for (Row row : rows) {
            RoutingResult r = route(row, t);
            Verdict v = EvalScoring.verdict(row.expectedRouting(), row.expectedDecision(), r.outcome(),
                    r.proposedDecision());
            switch (v) {
                case CORRECT -> correct++;
                case WRONG -> wrong++;
                case ROUTED_TO_HUMAN -> human++;
            }
            if (EvalScoring.wrongAccept(v, r.outcome(), r.proposedDecision())) {
                wrongAccepts++;
            }
        }
        return new Result(t, correct, wrong, human, wrongAccepts);
    }

    /**
     * Highest correct count with no wrong automatic accept; ties go to fewer wrong decisions, then to the most
     * conservative (highest) thresholds. If every combination has a wrong accept, the fewest wrong accepts win.
     */
    public Result best(List<Row> rows) {
        Comparator<Result> order = Comparator.comparingInt(Result::wrongAccepts)
                .thenComparing(Comparator.comparingInt(Result::correct).reversed())
                .thenComparingInt(Result::wrong)
                .thenComparing(Comparator.comparingDouble(ThresholdSweep::sum).reversed());
        Result best = null;
        for (double k : GRID) {
            for (double u : GRID) {
                for (double d : GRID) {
                    for (double n : GRID) {
                        Result r = score(rows, new Thresholds(k, u, d, n));
                        if (best == null || order.compare(r, best) < 0) {
                            best = r;
                        }
                    }
                }
            }
        }
        return best;
    }

    private RoutingResult route(Row row, Thresholds t) {
        RoutingInput in = row.input();
        RoutingResult r = router.route(new RoutingInput(in.failedStep(), in.type(), in.reasonCategory(), in.order(),
                in.rules(), in.image(), in.jev(), t, false));
        return router.applyConflict(r, row.conflict());
    }

    private static double sum(Result r) {
        Thresholds t = r.thresholds();
        return t.knownIssueMatch() + t.userCausedDamage() + t.recommendedDecision() + t.nextStep();
    }
}
