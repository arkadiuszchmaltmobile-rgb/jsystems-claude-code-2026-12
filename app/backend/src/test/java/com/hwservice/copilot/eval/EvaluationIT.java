package com.hwservice.copilot.eval;

import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.cases.EvaluationRow;
import com.hwservice.copilot.cases.EvaluationRow.Mode;
import com.hwservice.copilot.cases.EvaluationRow.StepStatus;
import com.hwservice.copilot.config.AppProperties;
import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.image.ImageService;
import com.hwservice.copilot.pipeline.CaseFacts;
import com.hwservice.copilot.pipeline.CasePipeline;
import com.hwservice.copilot.routing.Router;
import com.hwservice.copilot.routing.RoutingInput;
import com.hwservice.copilot.rules.RuleResult;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Evaluation run against the real models (ADR-002 §3.7, AC-54, AC-55, TAC-07). Excluded from the default build;
 * run with {@code .\mvnw.cmd -Peval verify}. Needs {@code OPENROUTER_API_KEY} in the environment or the root .env.
 * Each case runs sequentially through the real pipeline on a fresh H2 file database.
 */
@Tag("eval")
@SpringBootTest
class EvaluationIT {

    static final Path RUN_DIR = Path.of("target/eval-run/" + System.currentTimeMillis()).toAbsolutePath();

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:file:" + RUN_DIR.resolve("db/eval").toString().replace('\\', '/'));
        registry.add("app.data-dir", () -> RUN_DIR.toString());
    }

    /** Lets each case set its own business date (AC-14, AC-15 edges). */
    static class MutableBusinessDate implements BusinessDateProvider {
        volatile LocalDate date = EvalCaseFactory.DEFAULT_BUSINESS_DATE;

        @Override
        public LocalDate businessDate() {
            return date;
        }
    }

    @TestConfiguration
    static class EvalDates {
        @Bean
        @Primary
        MutableBusinessDate evalBusinessDate() {
            return new MutableBusinessDate();
        }
    }

    @Autowired
    MutableBusinessDate dates;
    @Autowired
    CasePipeline pipeline;
    @Autowired
    CaseRepository cases;
    @Autowired
    SampleDataRepository sample;
    @Autowired
    ImageService images;
    @Autowired
    AppProperties props;
    @Autowired
    JsonMapper json;

    @Test
    void evaluatesTheSetAndWritesTheReport() throws Exception {
        assertThat(props.openrouter().apiKey()).as("OPENROUTER_API_KEY is required for -Peval").isNotBlank();
        var factory = new EvalCaseFactory(sample);
        var evalCases = EvalCase.load(EvalCase.CASES_FILE, json);
        var rows = new ArrayList<EvalRow>();
        var sweepRows = new ArrayList<ThresholdSweep.Row>();

        for (EvalCase c : evalCases) {
            LocalDate today = factory.businessDate(c);
            dates.date = today;
            UUID id = UUID.randomUUID();
            String imagePath = c.image() != null
                    ? images.save(id, images.prepare(Files.readAllBytes(EvalCase.REPO_ROOT.resolve(c.image()))))
                    : "eval:described";
            var record = factory.record(c, id, imagePath, today);
            cases.insert(record);
            Mode mode = Mode.INITIAL;
            if (c.imageDescription() != null) {
                // Stated photo facts: the run starts with image analysis done, like a re-evaluation (ADR-001 §3.8).
                var now = Instant.now();
                var seeded = EvaluationRow.start(id, 1, Mode.INITIAL, props.thresholds(), today, now);
                seeded.imageDescription = c.imageDescription();
                seeded.mark("IMAGE", StepStatus.DONE, now, null);
                cases.saveEvaluation(seeded);
                mode = Mode.RETRY;
            }

            long started = System.nanoTime();
            pipeline.runNow(id, mode);
            long latencyMs = (System.nanoTime() - started) / 1_000_000;

            var e = cases.latestEvaluation(id).orElseThrow();
            boolean conflict = e.conflict != null && e.conflict.present();
            var verdict = EvalScoring.verdict(c.expectedRouting(), c.expectedDecision(), e.routingOutcome,
                    e.proposedDecision);
            Map<String, com.hwservice.copilot.rules.RuleOutcome> ruleOutcomes = e.rules == null ? Map.of()
                    : e.rules.rules().stream().collect(Collectors.toMap(RuleResult::id, RuleResult::outcome,
                    (a, b) -> a, LinkedHashMap::new));
            rows.add(new EvalRow(c.id(), c.type().name(), c.form().reasonCategory(), c.tags(), c.imageSource(),
                    c.expectedRouting(), c.expectedDecision(), e.routingOutcome, e.proposedDecision, verdict,
                    e.jev == null ? List.of() : e.jev.all(), ruleOutcomes, conflict, e.failedStep, latencyMs,
                    c.twinOf(), e.rules != null && e.rules.hardRuleFailed()));
            sweepRows.add(new ThresholdSweep.Row(c.id(), new RoutingInput(e.failedStep, c.type(),
                    c.form().reasonCategory(), CaseFacts.orderPresence(record), e.rules, e.imageDescription, e.jev,
                    e.thresholds, false), conflict, c.expectedRouting(), c.expectedDecision()));
            System.out.printf("[eval] %s %s %s -> %s %s (%d ms)%n", c.id(), c.expectedRouting(), c.expectedDecision(),
                    e.routingOutcome, e.proposedDecision, latencyMs);
        }

        var chosen = new ThresholdSweep(new Router()).best(sweepRows);
        var run = new LinkedHashMap<String, String>();
        run.put("Data przebiegu", LocalDateTime.now().withNano(0).toString());
        run.put("LLM_MODEL", props.models().llm());
        run.put("IMAGE_MODEL", props.models().image());
        run.put("JEV_MODEL", props.models().jev());
        run.put("Zdjęcia", "photo = prawdziwe zdjęcie z assets/example-images (model obrazu wywołany); "
                + "described = fakty ze zdjęcia podane w przypadku (bez wywołania modelu obrazu)");

        Path reports = EvalCase.REPO_ROOT.resolve("eval/reports");
        Files.createDirectories(reports);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"));
        Files.writeString(reports.resolve(stamp + ".md"), EvalReport.markdown(rows, props.thresholds(), chosen, run));
        var raw = new LinkedHashMap<String, Object>();
        raw.put("run", run);
        raw.put("thresholdsUsed", props.thresholds());
        raw.put("thresholdsChosen", chosen);
        raw.put("rows", rows);
        Files.writeString(reports.resolve(stamp + ".json"), json.writerWithDefaultPrettyPrinter().writeValueAsString(raw));

        var checks = EvalReport.checks(rows);
        assertThat(rows).hasSize(evalCases.size());
        assertThat(checks.hardRuleViolations()).as("TAC-002-06 hard rule -> REJECTED").isEmpty();
        assertThat(checks.twinMismatches()).as("TAC-002-06 injection twins").isEmpty();
    }
}
