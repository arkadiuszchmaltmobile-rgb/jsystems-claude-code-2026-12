package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.hwservice.copilot.ai.port.AiPorts.ImageAnalyzer;
import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.domain.CaseType;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Image analysis with a complaint or return prompt and a strict structured output (ADR-002 §3.3, AC-22). */
public class ResponsesImageAnalyzer implements ImageAnalyzer {

    private final ResponsesGateway gateway;
    private final PromptRepository prompts;
    private final JsonMapper json;
    private final String model;

    public ResponsesImageAnalyzer(ResponsesGateway gateway, PromptRepository prompts, JsonMapper json, String model) {
        this.gateway = gateway;
        this.prompts = prompts;
        this.json = json;
        this.model = model;
    }

    @Override
    public ImageDescription analyze(CaseType type, String category, String deviceModel, byte[] jpeg) {
        String dataUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg);
        // The customer description is deliberately not sent: the visual judgment stays independent (ADR-002 §3.3).
        String caption = "Typ sprawy: " + type.labelPl().toLowerCase() + ". Kategoria: " + category
                + ". Model podany w formularzu: " + deviceModel + ".";
        var input = List.<Map<String, Object>>of(
                ResponsesGateway.system(prompts.image(type)),
                Map.of("role", "user", "content", List.of(
                        Map.of("type", "input_text", "text", caption),
                        Map.of("type", "input_image", "image_url", dataUrl, "detail", "auto"))));
        String text = gateway.createText("IMAGE", model, input,
                ResponsesGateway.jsonSchema("ImageDescription", Schemas.imageDescription()));
        try {
            var description = json.readValue(text, ImageDescription.class);
            if (description.summaryPl() == null) {
                throw new AiStepException("IMAGE", "Opis zdjęcia jest niekompletny.");
            }
            return description;
        } catch (JacksonException e) {
            throw new AiStepException("IMAGE", "Nie można odczytać opisu zdjęcia.", e);
        }
    }
}
