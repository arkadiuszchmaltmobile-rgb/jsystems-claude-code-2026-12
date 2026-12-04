package com.hwservice.copilot.rules;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.domain.CaseType;

import java.time.LocalDate;

/**
 * Rule inputs (ADR-001 §3.5). {@code purchaseDate} is the order date when an order was loaded, otherwise the form date.
 * {@code image} is null when image analysis has not run or failed.
 */
public record RuleInput(CaseType type, String reasonCategory, LocalDate purchaseDate, OrderPresence order,
                        String orderStatus, String productName, ImageDescription image) {
}
