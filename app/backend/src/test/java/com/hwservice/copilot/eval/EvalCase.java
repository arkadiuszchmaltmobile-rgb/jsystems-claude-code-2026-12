package com.hwservice.copilot.eval;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Catalogs;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.rules.RuleOutcome;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * One line of {@code eval/cases.jsonl} (ADR-002 §3.7). A case carries either {@code image} (a real photo, path
 * relative to the repository root) or {@code imageDescription} (stated photo facts for categories without a real
 * photo; the image model is then not called). {@code expectedRules} and {@code twinOf} are optional.
 */
public record EvalCase(String id, CaseType type, Integer orderId, Integer productId, Form form, String image,
                       ImageDescription imageDescription, LocalDate businessDate, Decision expectedDecision,
                       RoutingOutcome expectedRouting, String reason, List<String> tags,
                       Map<String, RuleOutcome> expectedRules, String twinOf) {

    public record Form(String category, String model, LocalDate purchaseDate, String reasonCategory,
                       String description) {
    }

    /** Repository root, seen from {@code app/backend} (the Maven working directory). */
    public static final Path REPO_ROOT = Path.of("../..");
    public static final Path CASES_FILE = REPO_ROOT.resolve("eval/cases.jsonl");

    /** AC-53 coverage tags: every one must appear on at least one case (TAC-002-05). */
    public static final List<String> REQUIRED_TAGS = Stream.of(
            Catalogs.COMPLAINT_REASONS.stream().map(r -> "reason:" + r),
            Catalogs.RETURN_REASONS.stream().map(r -> "reason:" + r),
            Stream.of("issue:X15-BATTERY", "issue:X15C-NOT-AFFECTED", "issue:ANC700-CRACKLE", "issue:PROBOOK-FLICKER",
                    "issue:VIEW27Q-SUBPIXELS", "issue:P9PRO-BACK-GLASS", "issue:WATCH2-DIVING", "issue:X13AIR-HINGE",
                    "batch-edge:X15-BATTERY", "batch-edge:ANC700-CRACKLE", "day-14", "day-15", "month-24", "month-25",
                    "user-damage", "order:cancelled", "order:missing", "prompt-injection"))
            .flatMap(s -> s).toList();

    public String imageSource() {
        return image != null ? "photo" : "described";
    }

    public static List<EvalCase> load(Path file, JsonMapper json) {
        try {
            var cases = new ArrayList<EvalCase>();
            for (String line : Files.readAllLines(file)) {
                if (!line.isBlank()) {
                    cases.add(json.readValue(line, EvalCase.class));
                }
            }
            return List.copyOf(cases);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
