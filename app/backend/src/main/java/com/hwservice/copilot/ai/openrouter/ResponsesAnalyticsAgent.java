package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.ai.port.AiPorts.HistoryItem;
import com.hwservice.copilot.analytics.AnalyticsAgent;
import com.hwservice.copilot.analytics.AnalyticsPeriods;
import com.hwservice.copilot.analytics.AnalyticsTurn;
import com.openai.errors.OpenAIException;
import com.openai.models.responses.ResponseFunctionToolCall;
import com.openai.models.responses.ResponseStreamEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Analytics chat (ADR-002 §3.6a): streamed text and one function tool {@code run_sql}. Guard, limits, audit and the
 * attempt counter live in {@link AnalyticsTurn}; this loop only stops when the turn is exhausted.
 */
public class ResponsesAnalyticsAgent implements AnalyticsAgent {

    static final int MAX_ROUNDS = 5;

    private final ResponsesGateway gateway;
    private final String instructionsTemplate;
    private final String model;

    public ResponsesAnalyticsAgent(ResponsesGateway gateway, String instructionsTemplate, String model) {
        this.gateway = gateway;
        this.instructionsTemplate = instructionsTemplate;
        this.model = model;
    }

    static List<Map<String, Object>> declarations() {
        var params = new LinkedHashMap<String, Object>();
        params.put("type", "object");
        params.put("additionalProperties", false);
        params.put("required", List.of("sql"));
        params.put("properties", Map.of("sql", Map.of("type", "string",
                "description", "Jedno zapytanie SELECT w dialekcie H2, bez średnika")));
        return List.of(Map.of("type", "function", "name", "run_sql",
                "description", "Wykonuje jedno zapytanie SELECT (tylko odczyt) i zwraca kolumny oraz wiersze.",
                "strict", true, "parameters", params));
    }

    String instructions(Request request) {
        var quarter = AnalyticsPeriods.lastFullQuarter(request.businessDate());
        return instructionsTemplate.replace("{{businessDate}}", request.businessDate().toString())
                .replace("{{lastQuarterFrom}}", quarter.from().toString())
                .replace("{{lastQuarterTo}}", quarter.to().toString());
    }

    @Override
    public Result answer(Request request, AnalyticsTurn turn, ChatSink sink) {
        var input = new ArrayList<Map<String, Object>>();
        input.add(ResponsesGateway.system(instructions(request)));
        for (HistoryItem h : request.history()) {
            input.add("assistant".equals(h.role())
                    ? ResponsesGateway.assistant(h.id(), h.text())
                    : ResponsesGateway.user(h.text()));
        }
        input.add(ResponsesGateway.user(request.question()));

        var text = new StringBuilder();
        for (int round = 1; round <= MAX_ROUNDS; round++) {
            var calls = new ArrayList<ResponseFunctionToolCall>();
            boolean completed = false;
            try (var stream = gateway.createStream("ANALYTICS", model, input, declarations())) {
                var it = stream.stream().iterator();
                while (it.hasNext()) {
                    if (sink.cancelled()) {
                        return new Result(text.toString(), true, false);
                    }
                    ResponseStreamEvent event = it.next();
                    if (event.isOutputTextDelta()) {
                        String delta = event.asOutputTextDelta().delta();
                        text.append(delta);
                        sink.delta(delta);
                    } else if (event.isOutputItemDone()) {
                        event.asOutputItemDone().item().functionCall().ifPresent(calls::add);
                    } else if (event.isCompleted()) {
                        completed = true;
                    } else if (event.isFailed() || event.isError()) {
                        throw new AiStepException("ANALYTICS", "Model przerwał odpowiedź.");
                    }
                }
            } catch (OpenAIException e) {
                throw new AiStepException("ANALYTICS", "Błąd wywołania modelu: " + e.getClass().getSimpleName(), e);
            }
            if (calls.isEmpty()) {
                if (!completed && text.isEmpty()) {
                    throw new AiStepException("ANALYTICS", "Model nie zwrócił odpowiedzi.");
                }
                return new Result(text.toString(), false, false);
            }
            for (ResponseFunctionToolCall call : calls) {
                String output = "run_sql".equals(call.name())
                        ? turn.runSql(call.arguments())
                        : "{\"ok\":false,\"error\":\"Nieznane narzędzie\"}";
                var fc = new LinkedHashMap<String, Object>();
                fc.put("type", "function_call");
                call.id().ifPresent(id -> fc.put("id", id));
                fc.put("call_id", call.callId());
                fc.put("name", call.name());
                fc.put("arguments", call.arguments());
                input.add(fc);
                input.add(Map.of("type", "function_call_output", "call_id", call.callId(), "output", output));
            }
            if (turn.exhausted()) {
                String failed = (text.isEmpty() ? "" : "\n\n") + FAILED_PL;
                sink.delta(failed);
                text.append(failed);
                return new Result(text.toString(), false, true);
            }
        }
        if (text.isEmpty()) {
            sink.delta(FAILED_PL);
            text.append(FAILED_PL);
        }
        return new Result(text.toString(), false, turn.lastExecuted().isEmpty());
    }
}
