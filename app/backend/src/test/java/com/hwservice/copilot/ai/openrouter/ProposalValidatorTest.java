package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.ai.port.ProposalFacts;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.RoutingResult;
import com.hwservice.copilot.routing.Thresholds;
import com.hwservice.copilot.rules.OrderPresence;
import com.hwservice.copilot.rules.RuleInput;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;
import com.hwservice.copilot.sampledata.ProductCardRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-002 §3.5 post-validation: label, citations, numbers, notice, emoji, card quote (AC-30..AC-32). */
class ProposalValidatorTest {

    static RulesEngine rules;
    static final String NOTICE = "To jest propozycja decyzji. Ostateczną decyzję podejmuje pracownik.";
    static final String QUOTE = "Reklamacje z tym objawem kwalifikuja sie do wymiany baterii lub urzadzenia w ramach gwarancji.";

    @BeforeAll
    static void setUp() {
        rules = new RulesEngine(() -> LocalDate.parse("2026-07-01"),
                KnownIssueCatalog.load(new ProductCardRepository(Path.of("../../course-materials/exercise-data/kb"))));
    }

    static ProposalFacts x15Facts() {
        var image = ImageDescription.complaint(true, true, null, false, null, null, ImageDescription.Tri.NO, "laptop");
        var r = rules.evaluate(new RuleInput(CaseType.COMPLAINT, "battery issue", LocalDate.parse("2025-11-03"),
                OrderPresence.FOUND, "completed", "Nexon X15", image));
        var jev = new JevJudgments(new Judgment(Judgment.KNOWN_ISSUE_MATCH, "yes", 0.93), new Judgment(Judgment.USER_CAUSED_DAMAGE, "no", 0.88),
                new Judgment(Judgment.RECOMMENDED_DECISION, "accept", 0.9), new Judgment(Judgment.NEXT_STEP, "decide_automatically", 0.86), "m", "{}");
        var routing = new RoutingResult(RoutingOutcome.READY_FOR_CONFIRMATION, Decision.ACCEPTED, "ok", List.of());
        return new ProposalFacts(CaseType.COMPLAINT, "SP-000001", "Nexon X15", "laptop", "Nexon X15", "battery issue",
                "Bateria spada do 50% po 5 miesiącach, laptop wyłącza się przy 25%", List.of(), "zamówienie 4", r, jev,
                new Thresholds(0.8, 0.8, 0.8, 0.8), routing, image, List.of());
    }

    static String validMessage() {
        return """
                Dzień dobry,

                **Decyzja**
                Reklamacja uznana — naprawa lub wymiana

                **Uzasadnienie**
                Zakup 2025-11-03, gwarancja do 2027-11-03 (`RK-1`). Objawy po 5 miesiącach odpowiadają znanemu problemowi (`RK-3`): "%s"

                **Kolejne kroki**
                Klient dostarcza laptop do serwisu.

                %s""".formatted(QUOTE, NOTICE);
    }

    static Proposal proposal(String label, String text, List<String> cited) {
        return new Proposal(label, text, cited, new Proposal.Conflict(false, null));
    }

    final ProposalValidator validator = new ProposalValidator();

    /** Regression: months since purchase equal to a policy constant (6 or 24) or 14 days must not crash. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"2026-01-01", "2024-07-01", "2026-06-17"})
    void countsEqualToPolicyConstantsDoNotCrash(String purchase) {
        var base = x15Facts();
        var r = rules.evaluate(new RuleInput(CaseType.COMPLAINT, "battery issue", LocalDate.parse(purchase),
                OrderPresence.FOUND, "completed", "Nexon X15", base.image()));
        var facts = new ProposalFacts(base.type(), base.caseNumber(), base.productName(), base.category(), base.model(),
                base.reasonCategory(), base.description(), base.warnings(), base.orderSummaryPl(), r, base.jev(),
                base.thresholds(), base.routing(), base.image(), base.chatAdditions());

        assertThat(validator.validate(facts, proposal("Reklamacja uznana — naprawa lub wymiana", validMessage(),
                List.of("RK-1", "RK-3")))).isNotNull();
    }

    @Test
    void validProposalPasses() {
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", validMessage(), List.of("RK-1", "RK-3"))))
                .isEmpty();
    }

    @Test
    void wrongLabelIsRejected() {
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja odrzucona", validMessage(), List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("etykieta"));
    }

    @Test
    void conflictRequiresHumanLabel() {
        var p = new Proposal("Reklamacja uznana — naprawa lub wymiana", validMessage(), List.of("RK-1", "RK-3"), new Proposal.Conflict(true, "zdjęcie pokazuje pęknięcie"));
        assertThat(validator.validate(x15Facts(), p)).anyMatch(e -> e.contains("Wymaga decyzji człowieka"));
    }

    @Test
    void inventedDateIsRejected() {
        var text = validMessage().replace("Zakup 2025-11-03", "Zakup 2026-06-20");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", text, List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("2026-06-20"));
    }

    @Test
    void inventedDayCountIsRejectedButComputedOneAccepted() {
        var ok = validMessage().replace("Klient dostarcza", "Od zakupu minęło 240 dni. Klient dostarcza");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", ok, List.of("RK-1", "RK-3")))).isEmpty();
        var bad = validMessage().replace("Klient dostarcza", "Od zakupu minęło 230 dni. Klient dostarcza");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", bad, List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("230 dni"));
    }

    @Test
    void missingNoticeIsRejected() {
        var text = validMessage().replace(NOTICE, "");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", text, List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("propozycja decyzji"));
    }

    @Test
    void emojiIsRejected() {
        var text = validMessage().replace("Dzień dobry,", "Dzień dobry 😀,");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", text, List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("emoji"));
    }

    @Test
    void missingCardQuoteIsRejected() {
        var text = validMessage().replace(QUOTE, "kwalifikuje się do wymiany");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", text, List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("cytat"));
    }

    @Test
    void decidingRuleMustBeCited() {
        var facts = x15Facts();
        var rejected = new ProposalFacts(facts.type(), facts.caseNumber(), facts.productName(), facts.category(), facts.model(),
                facts.reasonCategory(), facts.description(), facts.warnings(), facts.orderSummaryPl(), facts.rules(), facts.jev(),
                facts.thresholds(), new RoutingResult(RoutingOutcome.READY_FOR_CONFIRMATION, Decision.REJECTED, "x", List.of("RK-1")),
                facts.image(), List.of());
        var text = validMessage().replace("(`RK-1`)", "");
        assertThat(validator.validate(rejected, proposal("Reklamacja odrzucona", text, List.of("RK-3"))))
                .anyMatch(e -> e.contains("RK-1"));
    }

    @Test
    void sectionsMustAppearInOrder() {
        var text = validMessage().replace("**Uzasadnienie**", "Uzasadnienie:");
        assertThat(validator.validate(x15Facts(), proposal("Reklamacja uznana — naprawa lub wymiana", text, List.of("RK-1", "RK-3"))))
                .anyMatch(e -> e.contains("Uzasadnienie"));
    }
}
