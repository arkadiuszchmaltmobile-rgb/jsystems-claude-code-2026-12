package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.openai.client.OpenAIClient;
import com.openai.core.JsonValue;
import com.openai.core.http.StreamResponse;
import com.openai.errors.OpenAIException;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseOutputItem;
import com.openai.models.responses.ResponseStreamEvent;

import java.util.List;
import java.util.Map;

/**
 * Thin wrapper over openai-java's Responses API against OpenRouter (ADR-002 D-LLM-01). Input items, structured-output
 * format and OpenRouter-only fields are sent as raw JSON body properties so the exact wire format verified in spike
 * S-1 is used. Never sends {@code store} or {@code previous_response_id} (OpenRouter is stateless, TAC-002-03).
 */
public class ResponsesGateway {

    private final OpenAIClient client;

    public ResponsesGateway(OpenAIClient client) {
        this.client = client;
    }

    /** Non-streaming call; returns the concatenated output text. */
    public String createText(String step, String model, List<Map<String, Object>> input, Map<String, Object> jsonSchemaFormat) {
        var builder = ResponseCreateParams.builder()
                .model(model)
                .putAdditionalBodyProperty("input", JsonValue.from(input));
        if (jsonSchemaFormat != null) {
            builder.putAdditionalBodyProperty("text", JsonValue.from(Map.of("format", jsonSchemaFormat)));
            builder.putAdditionalBodyProperty("provider", JsonValue.from(Map.of("require_parameters", true)));
        }
        Response response;
        try {
            response = client.responses().create(builder.build());
        } catch (OpenAIException e) {
            throw new AiStepException(step, "Błąd wywołania modelu: " + e.getClass().getSimpleName(), e);
        }
        var text = new StringBuilder();
        for (ResponseOutputItem item : response.output()) {
            item.message().ifPresent(msg -> msg.content().forEach(c -> c.outputText().ifPresent(t -> text.append(t.text()))));
        }
        if (text.isEmpty()) {
            throw new AiStepException(step, "Model nie zwrócił odpowiedzi tekstowej.");
        }
        return text.toString();
    }

    /** Streaming call with function tools; the caller iterates and closes the stream. */
    public StreamResponse<ResponseStreamEvent> createStream(String step, String model, List<Map<String, Object>> input,
                                                            List<Map<String, Object>> tools) {
        var builder = ResponseCreateParams.builder()
                .model(model)
                .putAdditionalBodyProperty("input", JsonValue.from(input));
        if (tools != null && !tools.isEmpty()) {
            builder.putAdditionalBodyProperty("tools", JsonValue.from(tools));
        }
        try {
            return client.responses().createStreaming(builder.build());
        } catch (OpenAIException e) {
            throw new AiStepException(step, "Błąd wywołania modelu: " + e.getClass().getSimpleName(), e);
        }
    }

    public static Map<String, Object> system(String text) {
        return Map.of("role", "system", "content", text);
    }

    public static Map<String, Object> user(String text) {
        return Map.of("role", "user", "content", text);
    }

    /** Assistant history item; OpenRouter expects id and status on output messages (ADR-002 §3.6). */
    public static Map<String, Object> assistant(String id, String text) {
        return Map.of("type", "message", "role", "assistant", "id", id, "status", "completed",
                "content", List.of(Map.of("type", "output_text", "text", text, "annotations", List.of())));
    }

    public static Map<String, Object> jsonSchema(String name, Map<String, Object> schema) {
        return Map.of("type", "json_schema", "name", name, "strict", true, "schema", schema);
    }
}
