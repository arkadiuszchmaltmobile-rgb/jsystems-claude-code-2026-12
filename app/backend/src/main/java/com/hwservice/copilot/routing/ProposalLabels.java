package com.hwservice.copilot.routing;

import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;

import java.util.List;

/** The seven decision labels of PRD 11.4 and the label the code routing requires (ADR-002 §3.5). */
public final class ProposalLabels {

    public static final String RETURN_ACCEPTED = "Zwrot przyjęty";
    public static final String RETURN_REJECTED = "Zwrot odrzucony";
    public static final String PARTIAL_REFUND = "Częściowy zwrot — do decyzji człowieka";
    public static final String COMPLAINT_ACCEPTED = "Reklamacja uznana — naprawa lub wymiana";
    public static final String COMPLAINT_REJECTED = "Reklamacja odrzucona";
    public static final String HUMAN = "Wymaga decyzji człowieka";
    public static final String NEEDS_INFO = "Potrzebne dodatkowe informacje";

    public static final List<String> ALL = List.of(RETURN_ACCEPTED, RETURN_REJECTED, PARTIAL_REFUND,
            COMPLAINT_ACCEPTED, COMPLAINT_REJECTED, HUMAN, NEEDS_INFO);

    private ProposalLabels() {
    }

    public static String expected(CaseType type, RoutingOutcome outcome, Decision decision) {
        return switch (outcome) {
            case NEEDS_INFO -> NEEDS_INFO;
            case REQUIRES_HUMAN -> decision == Decision.PARTIAL_REFUND ? PARTIAL_REFUND : HUMAN;
            case READY_FOR_CONFIRMATION -> {
                if (type == CaseType.RETURN) {
                    yield decision == Decision.ACCEPTED ? RETURN_ACCEPTED : RETURN_REJECTED;
                }
                yield decision == Decision.ACCEPTED ? COMPLAINT_ACCEPTED : COMPLAINT_REJECTED;
            }
        };
    }
}
