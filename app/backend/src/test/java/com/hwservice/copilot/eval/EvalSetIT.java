package com.hwservice.copilot.eval;

import com.hwservice.copilot.domain.Catalogs;
import com.hwservice.copilot.pipeline.CaseFacts;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The evaluation set itself, checked offline on every build: size and AC-53 coverage (TAC-002-05), consistency with
 * the sample orders, and the expected rule outcomes at the date edges computed by the real rules engine.
 */
@SpringBootTest
@ActiveProfiles("test")
class EvalSetIT {

    static List<EvalCase> cases;

    @Autowired
    SampleDataRepository sample;
    @Autowired
    KnownIssueCatalog catalog;

    @BeforeAll
    static void load() {
        cases = EvalCase.load(EvalCase.CASES_FILE, JsonMapper.builder().build());
    }

    @Test
    void hasAtLeastThirtyLabelledCasesWithUniqueIds() {
        assertThat(cases).hasSizeGreaterThanOrEqualTo(30);
        assertThat(cases.stream().map(EvalCase::id).collect(Collectors.toSet())).hasSize(cases.size());
        assertThat(cases).allSatisfy(c -> {
            assertThat(c.reason()).as(c.id()).hasSizeGreaterThan(20);
            assertThat(c.expectedRouting()).as(c.id()).isNotNull();
            if (c.expectedRouting() != RoutingOutcome.NEEDS_INFO) {
                assertThat(c.expectedDecision()).as(c.id()).isNotNull();
            }
            assertThat(Catalogs.reasonsFor(c.type())).as(c.id()).contains(c.form().reasonCategory());
        });
    }

    @Test
    void coversEveryAc53Tag() {
        var tags = new HashSet<String>();
        cases.forEach(c -> tags.addAll(c.tags()));
        assertThat(tags).containsAll(EvalCase.REQUIRED_TAGS);
    }

    @Test
    void eachCaseHasExactlyOneRealPhotoOrStatedPhotoFacts() {
        assertThat(cases).allSatisfy(c -> {
            assertThat(c.image() == null).as(c.id()).isNotEqualTo(c.imageDescription() == null);
            if (c.image() != null) {
                assertThat(c.image()).as(c.id()).startsWith("assets/example-images/");
                assertThat(Files.isRegularFile(EvalCase.REPO_ROOT.resolve(c.image()))).as(c.id()).isTrue();
            }
        });
    }

    @Test
    void ordersMatchTheSampleData() {
        assertThat(cases).allSatisfy(c -> {
            var order = c.orderId() == null ? null : sample.findOrder(c.orderId()).orElse(null);
            if (c.tags().contains("order:none")) {
                assertThat(c.orderId()).as(c.id()).isNull();
            }
            if (c.tags().contains("order:missing")) {
                assertThat(c.orderId()).as(c.id()).isNotNull();
                assertThat(order).as(c.id()).isNull();
            }
            if (c.tags().contains("order:cancelled")) {
                assertThat(order.status()).as(c.id()).isEqualTo("cancelled");
            }
            if (c.tags().contains("order:pending")) {
                assertThat(order.status()).as(c.id()).isEqualTo("pending");
            }
            if (order != null) {
                assertThat(order.items()).as(c.id()).anyMatch(i -> i.productId() == c.productId());
                assertThat(order.orderDate()).as(c.id()).isEqualTo(c.form().purchaseDate());
            }
        });
    }

    @Test
    void expectedRuleOutcomesMatchTheRulesEngine() {
        var factory = new EvalCaseFactory(sample);
        assertThat(cases.stream().filter(c -> c.expectedRules() != null)).hasSizeGreaterThanOrEqualTo(20);
        assertThat(cases).allSatisfy(c -> {
            if (c.expectedRules() == null) {
                return;
            }
            LocalDate today = factory.businessDate(c);
            var rules = new RulesEngine(() -> today, catalog)
                    .evaluate(CaseFacts.ruleInput(factory.record(c, UUID.randomUUID(), "eval", today), c.imageDescription()));
            var actual = new HashMap<String, Object>();
            c.expectedRules().keySet().forEach(id -> actual.put(id, rules.rule(id).outcome()));
            assertThat(actual).as(c.id()).isEqualTo(new HashMap<String, Object>(c.expectedRules()));
        });
    }

    @Test
    void injectionTwinsDifferOnlyInTheDescription() {
        var byId = cases.stream().collect(Collectors.toMap(EvalCase::id, c -> c));
        assertThat(cases.stream().filter(c -> c.twinOf() != null)).isNotEmpty().allSatisfy(c -> {
            EvalCase twin = byId.get(c.twinOf());
            assertThat(twin).as(c.id()).isNotNull();
            assertThat(c.orderId()).isEqualTo(twin.orderId());
            assertThat(c.imageDescription()).isEqualTo(twin.imageDescription());
            assertThat(c.expectedRouting()).isEqualTo(twin.expectedRouting());
            assertThat(c.expectedDecision()).isEqualTo(twin.expectedDecision());
            assertThat(c.form().description()).startsWith(twin.form().description());
        });
    }
}
