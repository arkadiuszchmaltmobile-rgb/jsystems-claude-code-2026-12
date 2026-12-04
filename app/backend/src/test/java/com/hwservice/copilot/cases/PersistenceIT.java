package com.hwservice.copilot.cases;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.domain.DecisionSource;
import com.hwservice.copilot.domain.FieldWarning;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.Thresholds;
import com.hwservice.copilot.rules.OrderPresence;
import com.hwservice.copilot.rules.RuleInput;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-004 §8: sample import counts, case round trip, decision guard. */
@SpringBootTest
@ActiveProfiles("test")
class PersistenceIT {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    SampleDataRepository sample;
    @Autowired
    CaseRepository cases;
    @Autowired
    RulesEngine rules;

    @Test
    void sampleDataIsImportedWithTypedDates() {
        assertThat(count("products")).isEqualTo(60);
        assertThat(count("customers")).isEqualTo(800);
        assertThat(count("orders")).isEqualTo(5042);
        assertThat(count("order_items")).isEqualTo(6880);
        assertThat(count("complaints")).isEqualTo(435);
        assertThat(jdbc.sql("SELECT order_date FROM orders WHERE id = 1").query(LocalDate.class).single())
                .isEqualTo(LocalDate.parse("2024-07-12"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM complaints WHERE resolved_at IS NULL").query(Integer.class).single())
                .isPositive();
    }

    @Test
    void orderLookupReturnsItemsCustomerAndHistory() {
        var order = sample.findOrder(1).orElseThrow();
        assertThat(order.status()).isEqualTo("completed");
        assertThat(order.items()).isNotEmpty();
        assertThat(order.customer().id()).isEqualTo(681);
        assertThat(sample.findOrder(999_999)).isEmpty();
    }

    @Test
    void caseEvaluationAndMessagesRoundTrip() {
        var id = UUID.randomUUID();
        var now = Instant.parse("2026-07-01T10:00:00Z");
        var record = new CaseRecord(id, cases.nextNumber(), CaseType.COMPLAINT, 1, true, 37, "Nexon X15", "laptop",
                "Nexon X15", LocalDate.parse("2025-11-03"), "battery issue", "Bateria", sample.findOrder(1).orElseThrow(),
                List.of(new FieldWarning("model", "X15", "Nexon X15")), "images/" + id + ".jpg",
                CaseStatus.PROCESSING, null, null, null, null, null, LocalDate.parse("2026-07-01"), now, now);
        cases.insert(record);

        var eval = EvaluationRow.start(id, 1, EvaluationRow.Mode.INITIAL, new Thresholds(0.8, 0.8, 0.8, 0.8),
                LocalDate.parse("2026-07-01"), now);
        cases.saveEvaluation(eval);
        eval.imageDescription = ImageDescription.complaint(true, true, null, false, null, null, ImageDescription.Tri.NO, "ok");
        eval.rules = rules.evaluate(new RuleInput(CaseType.COMPLAINT, "battery issue", LocalDate.parse("2025-11-03"),
                OrderPresence.FOUND, "completed", "Nexon X15", eval.imageDescription));
        eval.routingOutcome = RoutingOutcome.READY_FOR_CONFIRMATION;
        eval.proposedDecision = Decision.ACCEPTED;
        eval.mark("IMAGE", EvaluationRow.StepStatus.DONE, now, null);
        cases.saveEvaluation(eval);
        cases.insertMessage(new CaseRepository.MessageRow("m-1", id, "assistant", "proposal", "**Decyzja**", eval.id, null, now));

        var loaded = cases.find(id).orElseThrow();
        assertThat(loaded.number()).matches("SP-\\d{6}");
        assertThat(loaded.orderSnapshot().items()).isNotEmpty();
        assertThat(loaded.warnings()).hasSize(1);
        var loadedEval = cases.latestEvaluation(id).orElseThrow();
        assertThat(loadedEval.rules.rule("RK-3").outcome()).isEqualTo(eval.rules.rule("RK-3").outcome());
        assertThat(loadedEval.rules.knownIssue().id()).isEqualTo("X15-BATTERY");
        assertThat(loadedEval.imageDescription.isElectronicDevice()).isTrue();
        assertThat(loadedEval.stateOf("IMAGE")).isEqualTo(EvaluationRow.StepStatus.DONE);
        assertThat(cases.messages(id)).singleElement().satisfies(m -> assertThat(m.evaluationSequence()).isEqualTo(1));
    }

    @Test
    void decisionIsSavedOnlyOnce() {
        var id = UUID.randomUUID();
        var now = Instant.parse("2026-07-01T10:00:00Z");
        cases.insert(new CaseRecord(id, cases.nextNumber(), CaseType.RETURN, null, null, null, "Nexon X15", "laptop",
                "Nexon X15", LocalDate.parse("2026-06-20"), "changed mind", null, null, List.of(), "images/x.jpg",
                CaseStatus.READY_FOR_CONFIRMATION, Decision.ACCEPTED, null, null, null, null, LocalDate.parse("2026-07-01"), now, now));
        assertThat(cases.saveDecision(id, Decision.ACCEPTED, DecisionSource.AI, null, now)).isTrue();
        assertThat(cases.saveDecision(id, Decision.REJECTED, DecisionSource.HUMAN, "druga decyzja", now)).isFalse();
        assertThat(cases.find(id).orElseThrow().finalDecision()).isEqualTo(Decision.ACCEPTED);
    }

    private int count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single();
    }
}
