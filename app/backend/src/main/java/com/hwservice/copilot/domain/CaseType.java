package com.hwservice.copilot.domain;

public enum CaseType {
    COMPLAINT("Reklamacja"),
    RETURN("Zwrot");

    private final String labelPl;

    CaseType(String labelPl) {
        this.labelPl = labelPl;
    }

    public String labelPl() {
        return labelPl;
    }
}
