package com.hwservice.copilot.eval;

import com.hwservice.copilot.cases.CaseRecord;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderSnapshot;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Builds the saved case for an evaluation line the same way {@code CaseService.submit} does: the product name comes
 * from the chosen order item, the rules use the order date (AC-13). Default business date: 2026-07-01 (PRD 4).
 */
public class EvalCaseFactory {

    public static final LocalDate DEFAULT_BUSINESS_DATE = LocalDate.parse("2026-07-01");

    private final SampleDataRepository sample;

    public EvalCaseFactory(SampleDataRepository sample) {
        this.sample = sample;
    }

    public LocalDate businessDate(EvalCase c) {
        return c.businessDate() != null ? c.businessDate() : DEFAULT_BUSINESS_DATE;
    }

    public CaseRecord record(EvalCase c, UUID id, String imagePath, LocalDate businessDate) {
        OrderSnapshot order = c.orderId() == null ? null : sample.findOrder(c.orderId()).orElse(null);
        Boolean found = c.orderId() == null ? null : order != null;
        String productName = c.form().model();
        if (order != null && c.productId() != null) {
            productName = order.items().stream().filter(i -> i.productId() == c.productId()).findFirst()
                    .orElseThrow(() -> new IllegalStateException(c.id() + ": product not in order")).name();
        }
        var now = Instant.now();
        return new CaseRecord(id, c.id(), c.type(), c.orderId(), found, order == null ? null : c.productId(),
                productName, c.form().category(), c.form().model(), c.form().purchaseDate(),
                c.form().reasonCategory(), c.form().description(), order, List.of(), imagePath,
                CaseStatus.PROCESSING, null, null, null, null, null, businessDate, now, now);
    }
}
