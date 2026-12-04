package com.hwservice.copilot.cases;

import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.domain.DecisionSource;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderSnapshot;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One saved case (ADR-004 §4). Form values are kept as entered; {@code productName}, {@code category} and
 * {@code purchaseDate} of the rule input come from the order when one was loaded (AC-13).
 */
public record CaseRecord(UUID id, String number, CaseType type, Integer orderId, Boolean orderFound, Integer productId,
                         String productName, String category, String model, LocalDate purchaseDate,
                         String reasonCategory, String description, OrderSnapshot orderSnapshot,
                         List<FieldWarning> warnings, String imagePath, CaseStatus status,
                         Decision proposedDecision, Decision finalDecision, DecisionSource decisionSource,
                         String decisionComment, Instant decidedAt, LocalDate businessDate, Instant createdAt,
                         Instant updatedAt) {

    /** Form value that differs from the selected order product (AC-10). */
    public record FieldWarning(String field, String entered, String order) {
    }

    /** Purchase date used by the rules: order date when an order was loaded, otherwise the form date. */
    public LocalDate effectivePurchaseDate() {
        return orderSnapshot != null ? orderSnapshot.orderDate() : purchaseDate;
    }
}
