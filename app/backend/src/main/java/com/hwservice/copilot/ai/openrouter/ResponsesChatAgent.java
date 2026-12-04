package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.agent.tools.ReadOnlyTools;
import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.hwservice.copilot.ai.port.AiPorts.ChatAgent;
import com.hwservice.copilot.ai.port.AiPorts.ChatContext;
import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.ai.port.AiPorts.ChatTurnResult;
import com.hwservice.copilot.ai.port.AiPorts.HistoryItem;
import com.hwservice.copilot.ai.port.AiPorts.ToolCallLog;
import com.openai.errors.OpenAIException;
import com.openai.models.responses.ResponseFunctionToolCall;
import com.openai.models.responses.ResponseStreamEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chat about a case: streamed text, read-only tools, at most {@value #MAX_ROUNDS} model rounds (ADR-002 §3.6). The
 * facts block is part of the system context, so the model sees the same facts as the proposal (AC-39).
 */
public class ResponsesChatAgent implements ChatAgent {

    static final int MAX_ROUNDS = 4;

    private final ResponsesGateway gateway;
    private final PromptRepository prompts;
    private final ReadOnlyTools tools;
    private final String model;

    public ResponsesChatAgent(ResponsesGateway gateway, PromptRepository prompts, ReadOnlyTools tools, String model) {
        this.gateway = gateway;
        this.prompts = prompts;
        this.tools = tools;
        this.model = model;
    }

    @Override
    public ChatTurnResult stream(ChatContext context, String userText, ChatSink sink) {
        var input = new ArrayList<Map<String, Object>>();
        input.add(ResponsesGateway.system(prompts.chat(context.type())));
        input.add(ResponsesGateway.user("Blok faktów sprawy:\n" + context.factsBlockPl()));
        for (HistoryItem h : context.history()) {
            input.add("assistant".equals(h.role())
                    ? ResponsesGateway.assistant(h.id(), h.text())
                    : ResponsesGateway.user(h.text()));
        }
        input.add(ResponsesGateway.user(userText));

        var text = new StringBuilder();
        var log = new ArrayList<ToolCallLog>();
        for (int round = 1; round <= MAX_ROUNDS; round++) {
            var calls = new ArrayList<ResponseFunctionToolCall>();
            boolean completed = false;
            try (var stream = gateway.createStream("CHAT", model, input, ReadOnlyTools.declarations())) {
                var it = stream.stream().iterator();
                while (it.hasNext()) {
                    if (sink.cancelled()) {
                        return new ChatTurnResult(text.toString(), log, true);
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
                        throw new AiStepException("CHAT", "Model przerwał odpowiedź.");
                    }
                }
            } catch (OpenAIException e) {
                throw new AiStepException("CHAT", "Błąd wywołania modelu: " + e.getClass().getSimpleName(), e);
            }
            if (calls.isEmpty()) {
                if (!completed && text.isEmpty()) {
                    throw new AiStepException("CHAT", "Model nie zwrócił odpowiedzi.");
                }
                return new ChatTurnResult(text.toString(), log, false);
            }
            for (ResponseFunctionToolCall call : calls) {
                Integer scope = context.customerId();
                var result = tools.execute(call.name(), call.arguments(), scope);
                log.add(new ToolCallLog(call.name(), call.arguments(), result.ok()));
                var fc = new LinkedHashMap<String, Object>();
                fc.put("type", "function_call");
                call.id().ifPresent(id -> fc.put("id", id));
                fc.put("call_id", call.callId());
                fc.put("name", call.name());
                fc.put("arguments", call.arguments());
                input.add(fc);
                input.add(Map.of("type", "function_call_output", "call_id", call.callId(), "output", result.outputJson()));
            }
        }
        if (text.isEmpty()) {
            String fallback = "Nie udało się ustalić odpowiedzi w dozwolonej liczbie kroków. Spróbuj zadać pytanie inaczej.";
            sink.delta(fallback);
            text.append(fallback);
        }
        return new ChatTurnResult(text.toString(), List.copyOf(log), false);
    }
}
