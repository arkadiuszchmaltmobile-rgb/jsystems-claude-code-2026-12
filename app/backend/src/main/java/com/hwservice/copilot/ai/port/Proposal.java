package com.hwservice.copilot.ai.port;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Typed decision-agent output (ADR-002 §3.5, D-LLM-04). */
public record Proposal(@JsonProperty("decisionLabel") String decisionLabel,
                       @JsonProperty("messageMarkdown") String messageMarkdown,
                       @JsonProperty("citedRuleIds") List<String> citedRuleIds,
                       @JsonProperty("conflict") Conflict conflict) {

    public record Conflict(@JsonProperty("present") boolean present,
                           @JsonProperty("descriptionPl") String descriptionPl) {
    }

    public boolean hasConflict() {
        return conflict != null && conflict.present();
    }
}
