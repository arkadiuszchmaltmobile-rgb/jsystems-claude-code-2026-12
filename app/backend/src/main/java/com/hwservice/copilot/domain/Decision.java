package com.hwservice.copilot.domain;

public enum Decision {
    ACCEPTED, REJECTED, PARTIAL_REFUND;

    /** Maps a Jev {@code recommended_decision} value. */
    public static Decision fromJev(String value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case "accept" -> ACCEPTED;
            case "reject" -> REJECTED;
            case "partial_refund" -> PARTIAL_REFUND;
            default -> null;
        };
    }
}
