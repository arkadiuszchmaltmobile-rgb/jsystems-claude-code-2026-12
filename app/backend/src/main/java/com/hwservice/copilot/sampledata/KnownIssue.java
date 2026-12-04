package com.hwservice.copilot.sampledata;

import java.time.LocalDate;
import java.util.List;

/** A product-card known-issue entry with its policy label (PRD 11.2). Batch dates are inclusive and nullable. */
public record KnownIssue(String id, String productName, String title, Label label, LocalDate batchFrom,
                         LocalDate batchTo, List<String> reasons, String quote, String cardFile) {

    public enum Label { QUALIFYING, EXCLUDED }

    public boolean batchLimited() {
        return batchFrom != null || batchTo != null;
    }

    public boolean insideBatch(LocalDate purchaseDate) {
        return (batchFrom == null || !purchaseDate.isBefore(batchFrom))
                && (batchTo == null || !purchaseDate.isAfter(batchTo));
    }

    public boolean appliesTo(String reasonCategory) {
        return reasons.contains(reasonCategory);
    }

    public String labelPl() {
        return label == Label.QUALIFYING ? "kwalifikuje się" : "wyłączony";
    }
}
