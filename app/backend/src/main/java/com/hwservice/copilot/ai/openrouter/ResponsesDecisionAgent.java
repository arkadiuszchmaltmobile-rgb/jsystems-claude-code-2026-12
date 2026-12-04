package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.hwservice.copilot.ai.port.AiPorts.DecisionAgent;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.ai.port.ProposalFacts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Typed proposal + code post-validation + one regeneration (ADR-002 §3.5, D-LLM-04). */
public class ResponsesDecisionAgent implements DecisionAgent {

    private static final Logger log = LoggerFactory.getLogger(ResponsesDecisionAgent.class);

    private final ResponsesGateway gateway;
    private final PromptRepository prompts;
    private final ProposalValidator validator;
    private final JsonMapper json;
    private final String model;

    public ResponsesDecisionAgent(ResponsesGateway gateway, PromptRepository prompts, ProposalValidator validator,
                                  JsonMapper json, String model) {
        this.gateway = gateway;
        this.prompts = prompts;
        this.validator = validator;
        this.json = json;
        this.model = model;
    }

    @Override
    public Proposal propose(ProposalFacts facts) {
        var input = new ArrayList<Map<String, Object>>();
        input.add(ResponsesGateway.system(prompts.agent(facts.type())));
        input.add(ResponsesGateway.user(facts.toFactsBlock()));

        Proposal first = call(input);
        List<String> errors = validator.validate(facts, first);
        if (errors.isEmpty()) {
            return first;
        }
        log.info("Proposal for {} failed validation, regenerating: {}", facts.caseNumber(), errors);
        input.add(ResponsesGateway.user("Poprzednia odpowiedź nie przeszła kontroli:\n- " + String.join("\n- ", errors)
                + "\nPoprzednia odpowiedź:\n" + json.writeValueAsString(first)
                + "\nNapisz poprawioną odpowiedź zgodnie z zasadami i blokiem faktów."));
        Proposal second = call(input);
        List<String> secondErrors = validator.validate(facts, second);
        if (!secondErrors.isEmpty()) {
            log.warn("Proposal for {} failed validation twice: {}", facts.caseNumber(), secondErrors);
            throw new AiStepException("PROPOSAL", "Propozycja nie przeszła kontroli: " + String.join(" ", secondErrors));
        }
        return second;
    }

    private Proposal call(List<Map<String, Object>> input) {
        String text = gateway.createText("PROPOSAL", model, input, ResponsesGateway.jsonSchema("Proposal", Schemas.proposal()));
        try {
            return json.readValue(text, Proposal.class);
        } catch (JacksonException e) {
            throw new AiStepException("PROPOSAL", "Nie można odczytać propozycji decyzji.", e);
        }
    }
}
