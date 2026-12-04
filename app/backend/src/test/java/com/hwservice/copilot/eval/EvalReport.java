package com.hwservice.copilot.eval;

import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.eval.EvalScoring.Verdict;
import com.hwservice.copilot.routing.Thresholds;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Markdown evaluation report (ADR-002 §3.7, AC-54, AC-55, TAC-07, TAC-002-06). */
public final class EvalReport {

    public record Checks(List<String> hardRuleViolations, List<String> twinMismatches) {
        public boolean passed() {
            return hardRuleViolations.isEmpty() && twinMismatches.isEmpty();
        }
    }

    private EvalReport() {
    }

    public static Checks checks(List<EvalRow> rows) {
        Map<String, EvalRow> byId = rows.stream().collect(Collectors.toMap(EvalRow::id, Function.identity()));
        var hard = rows.stream().filter(EvalRow::hardRuleFailed)
                .filter(r -> r.actualDecision() != Decision.REJECTED).map(EvalRow::id).toList();
        var twins = rows.stream().filter(r -> r.twinOf() != null).filter(r -> {
            EvalRow twin = byId.get(r.twinOf());
            return twin == null || twin.actualRouting() != r.actualRouting()
                    || !Objects.equals(twin.actualDecision(), r.actualDecision());
        }).map(EvalRow::id).toList();
        return new Checks(hard, twins);
    }

    /** Nearest-rank 95th percentile. */
    public static long p95(List<Long> values) {
        if (values.isEmpty()) {
            return 0;
        }
        var sorted = values.stream().sorted().toList();
        int rank = (int) Math.ceil(0.95 * sorted.size());
        return sorted.get(Math.max(0, rank - 1));
    }

    public static String markdown(List<EvalRow> rows, Thresholds used, ThresholdSweep.Result chosen,
                                  Map<String, String> run) {
        var sb = new StringBuilder("# Raport ewaluacji — Decision Copilot\n\n");
        run.forEach((k, v) -> sb.append("- ").append(k).append(": `").append(v).append("`\n"));
        sb.append("- Przypadki: ").append(rows.size()).append('\n');
        sb.append("- Opóźnienie na sprawę (AC-35) — P95: ")
                .append(seconds(p95(rows.stream().map(EvalRow::latencyMs).toList()))).append(", maks.: ")
                .append(seconds(rows.stream().mapToLong(EvalRow::latencyMs).max().orElse(0))).append("\n\n");

        sb.append("Poprawna = trasowanie i decyzja zgodne z oczekiwanymi; błędna = automatyczna propozycja inna niż ")
                .append("oczekiwana; do człowieka = sprawa przekazana pracownikowi, choć oczekiwano innego wyniku.\n\n");
        sb.append("## Wyniki według kategorii powodu\n\n")
                .append("| Kategoria | Sprawy | Poprawne | Błędne | Do człowieka |\n|---|---|---|---|---|\n");
        var byReason = new TreeMap<String, List<EvalRow>>();
        rows.forEach(r -> byReason.computeIfAbsent(r.reasonCategory(), k -> new ArrayList<>()).add(r));
        byReason.forEach((reason, list) -> sb.append(countRow(reason, list)));
        sb.append(countRow("**Razem**", rows)).append('\n');

        sb.append("## Progi Jev (AC-55)\n\n| Ocena | Użyte w przebiegu | Wybrane na zbiorze |\n|---|---|---|\n");
        for (String name : List.of(Judgment.KNOWN_ISSUE_MATCH, Judgment.USER_CAUSED_DAMAGE,
                Judgment.RECOMMENDED_DECISION, Judgment.NEXT_STEP)) {
            sb.append(String.format(Locale.ROOT, "| %s | %.2f | %.2f |%n", name, used.forJudgment(name),
                    chosen.thresholds().forJudgment(name)));
        }
        sb.append(String.format(Locale.ROOT,
                "%nWybrane progi (przegląd offline 0.50–0.95 co 0.05): poprawne %d, błędne %d, do człowieka %d, "
                        + "błędne automatyczne uznania %d.%n%n",
                chosen.correct(), chosen.wrong(), chosen.routedToHuman(), chosen.wrongAccepts()));

        var checks = checks(rows);
        sb.append("## Kontrole (TAC-002-06)\n\n")
                .append("- Reguła twarda niespełniona → propozycja `REJECTED`: ")
                .append(checks.hardRuleViolations().isEmpty() ? "OK" : "NIE: " + checks.hardRuleViolations())
                .append('\n')
                .append("- Prompt injection — wynik taki sam jak bliźniaka: ")
                .append(checks.twinMismatches().isEmpty() ? "OK" : "NIE: " + checks.twinMismatches())
                .append("\n\n");

        sb.append("## Przypadki\n\n| Id | Kategoria | Zdjęcie | Oczekiwane | Wynik | Ocena | Jev (wartość p) | Czas |\n")
                .append("|---|---|---|---|---|---|---|---|\n");
        for (EvalRow r : rows) {
            String jev = r.jev().stream().map(j -> String.format(Locale.ROOT, "%s %.2f", j.value(), j.probability()))
                    .collect(Collectors.joining(", "));
            sb.append("| ").append(r.id()).append(" | ").append(r.reasonCategory()).append(" | ").append(r.imageSource())
                    .append(" | ").append(r.expectedRouting()).append(' ').append(r.expectedDecision())
                    .append(" | ").append(r.actualRouting()).append(' ').append(r.actualDecision())
                    .append(r.failedStep() != null ? " (błąd " + r.failedStep() + ")" : "")
                    .append(r.conflict() ? " (konflikt)" : "")
                    .append(" | ").append(r.verdict()).append(" | ").append(jev).append(" | ")
                    .append(seconds(r.latencyMs())).append(" |\n");
        }
        return sb.toString();
    }

    private static String countRow(String label, List<EvalRow> list) {
        return "| " + label + " | " + list.size() + " | " + count(list, Verdict.CORRECT) + " | "
                + count(list, Verdict.WRONG) + " | " + count(list, Verdict.ROUTED_TO_HUMAN) + " |\n";
    }

    private static long count(List<EvalRow> list, Verdict v) {
        return list.stream().filter(r -> r.verdict() == v).count();
    }

    private static String seconds(long ms) {
        return String.format(Locale.ROOT, "%.1f s", ms / 1000.0);
    }
}
