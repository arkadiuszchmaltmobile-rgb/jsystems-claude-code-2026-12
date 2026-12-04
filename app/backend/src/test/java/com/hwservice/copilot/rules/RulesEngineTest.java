package com.hwservice.copilot.rules;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;
import com.hwservice.copilot.sampledata.ProductCardRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** PRD 11.2 rules, AC-13..AC-20, TAC-03 (one pass and one fail per rule id). */
class RulesEngineTest {

    static KnownIssueCatalog catalog;
    static final LocalDate BUSINESS = LocalDate.parse("2026-07-01");

    @BeforeAll
    static void loadCatalog() {
        catalog = KnownIssueCatalog.load(new ProductCardRepository(Path.of("../../course-materials/exercise-data/kb")));
    }

    static RulesEngine engine(LocalDate businessDate) {
        return new RulesEngine(() -> businessDate, catalog);
    }

    static RuleInput returnCase(LocalDate purchase, ImageDescription image) {
        return new RuleInput(CaseType.RETURN, "changed mind", purchase, OrderPresence.FOUND, "completed", "Nexon X15", image);
    }

    static RuleInput complaint(String product, String reason, LocalDate purchase) {
        return new RuleInput(CaseType.COMPLAINT, reason, purchase, OrderPresence.FOUND, "completed", product, cleanComplaintImage());
    }

    static ImageDescription cleanComplaintImage() {
        return ImageDescription.complaint(true, true, null, false, null, null, ImageDescription.Tri.NO, "Urzadzenie bez uszkodzen");
    }

    static ImageDescription returnImage(ImageDescription.SignsOfUse signs, ImageDescription.Tri complete, boolean box) {
        return ImageDescription.forReturn(true, true, null, signs, complete, box, ImageDescription.Tri.YES, "opis");
    }

    @Nested
    class Dates {
        @Test
        void returnOnDay14Passes() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-17"), returnImage(ImageDescription.SignsOfUse.NONE, ImageDescription.Tri.YES, true)));
            assertThat(r.daysSincePurchase()).isEqualTo(14);
            assertThat(r.rule("ZW-1").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.rule("ZW-1").value()).isEqualTo("14 dni");
            assertThat(r.failedHardRules()).isEmpty();
        }

        @Test
        void returnOnDay15FailsHard() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-16"), null));
            assertThat(r.rule("ZW-1").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.rule("ZW-1").hard()).isTrue();
            assertThat(r.rule("ZW-1").value()).isEqualTo("15 dni");
            assertThat(r.failedHardRules()).containsExactly("ZW-1");
        }

        @Test
        void purchaseOnBusinessDateIsDayZero() {
            var r = engine(BUSINESS).evaluate(returnCase(BUSINESS, null));
            assertThat(r.daysSincePurchase()).isZero();
        }

        @Test
        void changedBusinessDateChangesDays() {
            var r = engine(LocalDate.parse("2026-07-10")).evaluate(returnCase(LocalDate.parse("2026-06-17"), null));
            assertThat(r.daysSincePurchase()).isEqualTo(23);
            assertThat(r.rule("ZW-1").outcome()).isEqualTo(RuleOutcome.FAIL);
        }

        @Test
        void warrantyMonth24Passes() {
            var r = engine(BUSINESS).evaluate(complaint("Velar Slim 17", "performance issues", LocalDate.parse("2024-07-01")));
            assertThat(r.warrantyEnd()).isEqualTo(LocalDate.parse("2026-07-01"));
            assertThat(r.rule("RK-1").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.rule("RK-1").value()).isEqualTo("do 2026-07-01");
        }

        @Test
        void warrantyMonth25FailsHard() {
            var r = engine(BUSINESS).evaluate(complaint("Velar Slim 17", "performance issues", LocalDate.parse("2024-06-30")));
            assertThat(r.rule("RK-1").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.rule("RK-1").hard()).isTrue();
            assertThat(r.failedHardRules()).containsExactly("RK-1");
        }

        @Test
        void warrantyEndClampsToMonthEnd() {
            var r = engine(BUSINESS).evaluate(complaint("Velar Slim 17", "performance issues", LocalDate.parse("2024-02-29")));
            assertThat(r.warrantyEnd()).isEqualTo(LocalDate.parse("2026-02-28"));
        }
    }

    @Nested
    class OrderStatusRule {
        RuleInput withOrder(OrderPresence presence, String status) {
            return new RuleInput(CaseType.RETURN, "changed mind", LocalDate.parse("2026-06-25"), presence, status, "Nexon X15", null);
        }

        @Test
        void completedPasses() {
            var r = engine(BUSINESS).evaluate(withOrder(OrderPresence.FOUND, "completed"));
            assertThat(r.rule("OG-1").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.rule("OG-1").value()).isEqualTo("status: completed");
        }

        @Test
        void cancelledAndPendingFailHard() {
            for (String status : new String[]{"cancelled", "pending"}) {
                var r = engine(BUSINESS).evaluate(withOrder(OrderPresence.FOUND, status));
                assertThat(r.rule("OG-1").outcome()).isEqualTo(RuleOutcome.FAIL);
                assertThat(r.failedHardRules()).contains("OG-1");
            }
        }

        @Test
        void notFoundAndNotGivenAreNoData() {
            assertThat(engine(BUSINESS).evaluate(withOrder(OrderPresence.NOT_FOUND, null)).rule("OG-1").value())
                    .isEqualTo("nie znaleziono zamówienia");
            var notGiven = engine(BUSINESS).evaluate(withOrder(OrderPresence.NOT_GIVEN, null)).rule("OG-1");
            assertThat(notGiven.outcome()).isEqualTo(RuleOutcome.NO_DATA);
            assertThat(notGiven.value()).isEqualTo("nie podano numeru zamówienia");
        }
    }

    @Nested
    class KnownIssues {
        @Test
        void x15BatteryInsideBatchWindowQualifies() {
            var r = engine(BUSINESS).evaluate(complaint("Nexon X15", "battery issue", LocalDate.parse("2025-10-01")));
            assertThat(r.rule("RK-3").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.rule("RK-5").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.usedKnownIssue()).isPresent();
            assertThat(r.usedKnownIssue().get().quote()).contains("kwalifikuja sie do wymiany baterii");
        }

        @Test
        void x15BatteryBeforeBatchWindowDoesNotQualify() {
            var r = engine(BUSINESS).evaluate(complaint("Nexon X15", "battery issue", LocalDate.parse("2025-09-30")));
            assertThat(r.rule("RK-3").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.rule("RK-5").outcome()).isEqualTo(RuleOutcome.FAIL);
        }

        @Test
        void anc700BatchWindowEdges() {
            assertThat(engine(BUSINESS).evaluate(complaint("SonicWave ANC 700", "manufacturing defect", LocalDate.parse("2024-10-31"))).rule("RK-5").outcome())
                    .isEqualTo(RuleOutcome.PASS);
            assertThat(engine(BUSINESS).evaluate(complaint("SonicWave ANC 700", "manufacturing defect", LocalDate.parse("2024-11-01"))).rule("RK-5").outcome())
                    .isEqualTo(RuleOutcome.FAIL);
        }

        @Test
        void x15CreatorBatteryIsExcluded() {
            var r = engine(BUSINESS).evaluate(complaint("Nexon X15 Creator", "battery issue", LocalDate.parse("2025-12-01")));
            assertThat(r.rule("RK-4").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.rule("RK-3").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.usedKnownIssue()).isPresent();
        }

        @Test
        void excludedIssueNotMatchingReasonPasses() {
            var r = engine(BUSINESS).evaluate(complaint("Pixelon P9 Pro", "battery issue", LocalDate.parse("2026-01-10")));
            assertThat(r.rule("RK-4").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.rule("RK-5").value()).isEqualTo("nie dotyczy");
        }

        @Test
        void unknownProductHasNoCard() {
            var r = engine(BUSINESS).evaluate(complaint("Nieznany Model 1", "manufacturing defect", LocalDate.parse("2026-01-10")));
            assertThat(r.productCardPresent()).isFalse();
            assertThat(r.rule("RK-6").outcome()).isEqualTo(RuleOutcome.NO_DATA);
            assertThat(r.rule("RK-6").value()).isEqualTo("brak karty produktu");
            assertThat(r.rule("RK-3").outcome()).isEqualTo(RuleOutcome.NO_DATA);
        }

        @Test
        void cardWithoutIssuesPassesRk6() {
            var r = engine(BUSINESS).evaluate(complaint("Velar Slim 17", "manufacturing defect", LocalDate.parse("2026-01-10")));
            assertThat(r.rule("RK-6").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.productCardPresent()).isTrue();
        }

        @Test
        void productNameMatchingIgnoresCaseAndSpaces() {
            var r = engine(BUSINESS).evaluate(complaint("  nexon x15 ", "battery issue", LocalDate.parse("2025-11-03")));
            assertThat(r.rule("RK-3").outcome()).isEqualTo(RuleOutcome.PASS);
        }

        @Test
        void everyCatalogQuoteIsVerbatimInItsCard() {
            catalog.allIssues().forEach(issue ->
                    assertThat(catalog.cardText(issue.productName()).orElseThrow()).contains(issue.quote()));
        }
    }

    @Nested
    class ImageRules {
        @Test
        void userCausedDamageFailsRk2() {
            var image = ImageDescription.complaint(true, true, null, true, "pekniecie", "upadek", ImageDescription.Tri.YES, "pekniete szklo");
            var input = new RuleInput(CaseType.COMPLAINT, "screen defect", LocalDate.parse("2026-01-10"), OrderPresence.FOUND, "completed", "Pixelon P9 Pro", image);
            var r = engine(BUSINESS).evaluate(input);
            assertThat(r.rule("RK-2").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.rule("RK-2").hard()).isFalse();
        }

        @Test
        void noUserDamagePassesRk2() {
            assertThat(engine(BUSINESS).evaluate(complaint("Velar Slim 17", "manufacturing defect", LocalDate.parse("2026-01-10"))).rule("RK-2").outcome())
                    .isEqualTo(RuleOutcome.PASS);
        }

        @Test
        void unusedCompleteReturnPassesZw2AndZw3() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-22"), returnImage(ImageDescription.SignsOfUse.NONE, ImageDescription.Tri.YES, true)));
            assertThat(r.rule("ZW-2").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.rule("ZW-3").outcome()).isEqualTo(RuleOutcome.PASS);
            assertThat(r.partialRefundCandidate()).isFalse();
        }

        @Test
        void minorSignsInsideWindowMarkPartialRefundCandidate() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-22"), returnImage(ImageDescription.SignsOfUse.MINOR, ImageDescription.Tri.YES, true)));
            assertThat(r.rule("ZW-2").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.rule("ZW-4").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.partialRefundCandidate()).isTrue();
        }

        @Test
        void incompleteReturnFailsZw3AndIsCandidate() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-22"), returnImage(ImageDescription.SignsOfUse.NONE, ImageDescription.Tri.NO, false)));
            assertThat(r.rule("ZW-3").outcome()).isEqualTo(RuleOutcome.FAIL);
            assertThat(r.partialRefundCandidate()).isTrue();
        }

        @Test
        void minorSignsAfterWindowAreNotCandidate() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-01"), returnImage(ImageDescription.SignsOfUse.MINOR, ImageDescription.Tri.YES, true)));
            assertThat(r.partialRefundCandidate()).isFalse();
        }

        @Test
        void missingImageMakesImageRulesNoData() {
            var r = engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-22"), null));
            assertThat(r.rule("ZW-2").outcome()).isEqualTo(RuleOutcome.NO_DATA);
            assertThat(r.rule("ZW-3").outcome()).isEqualTo(RuleOutcome.NO_DATA);
            assertThat(r.rule("ZW-4").outcome()).isEqualTo(RuleOutcome.NO_DATA);
        }
    }

    @Test
    void numbersExposeEveryComputedValueForAc32() {
        var r = engine(BUSINESS).evaluate(complaint("Nexon X15", "battery issue", LocalDate.parse("2025-11-03")));
        assertThat(r.allowedNumbers()).contains("2025-11-03", "2027-11-03", "2026-07-01", "240 dni", "2025-10-01");
    }

    @Test
    void returnListsOnlyReturnRulesAndComplaintOnlyComplaintRules() {
        assertThat(engine(BUSINESS).evaluate(returnCase(LocalDate.parse("2026-06-22"), null)).rules())
                .extracting(RuleResult::id).containsExactly("OG-1", "ZW-1", "ZW-2", "ZW-3", "ZW-4");
        assertThat(engine(BUSINESS).evaluate(complaint("Nexon X15", "battery issue", LocalDate.parse("2025-11-03"))).rules())
                .extracting(RuleResult::id).containsExactly("OG-1", "RK-1", "RK-2", "RK-3", "RK-4", "RK-5", "RK-6");
    }
}
