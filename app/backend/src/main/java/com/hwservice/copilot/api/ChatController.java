package com.hwservice.copilot.api;

import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.hwservice.copilot.ai.port.AiPorts.ChatAgent;
import com.hwservice.copilot.ai.port.AiPorts.ChatContext;
import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.ai.port.AiPorts.ChatTurnResult;
import com.hwservice.copilot.ai.port.AiPorts.HistoryItem;
import com.hwservice.copilot.cases.CaseRecord;
import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.cases.CaseRepository.MessageRow;
import com.hwservice.copilot.cases.CaseService;
import com.hwservice.copilot.cases.EvaluationRow;
import com.hwservice.copilot.pipeline.CaseFacts;
import com.hwservice.copilot.pipeline.CasePipeline;
import com.hwservice.copilot.streaming.ProgressHub;
import com.hwservice.copilot.streaming.UiMessageStreamWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

/** Follow-up chat about a case as an AI SDK UI message stream v1 (ADR-001 §3.10, D-BE-03). */
@RestController
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    static final int MAX_TEXT = 2000;

    private final CaseService service;
    private final CaseRepository cases;
    private final ChatAgent agent;
    private final ProgressHub hub;
    private final ExecutorService executor;
    private final JsonMapper json;

    public ChatController(CaseService service, CaseRepository cases, ChatAgent agent, ProgressHub hub,
                          ExecutorService pipelineExecutor, JsonMapper json) {
        this.service = service;
        this.cases = cases;
        this.agent = agent;
        this.hub = hub;
        this.executor = pipelineExecutor;
        this.json = json;
    }

    /** Text of the last message only; the server's stored history is authoritative. */
    static String lastUserText(JsonNode body) {
        JsonNode messages = body == null ? null : body.path("messages");
        if (messages == null || !messages.isArray() || messages.isEmpty()) {
            return "";
        }
        JsonNode last = messages.get(messages.size() - 1);
        if (!"user".equals(last.path("role").asString(""))) {
            return "";
        }
        var text = new StringBuilder();
        for (JsonNode part : last.path("parts")) {
            if ("text".equals(part.path("type").asString(""))) {
                text.append(part.path("text").asString(""));
            }
        }
        return text.toString().trim();
    }

    @PostMapping("/api/cases/{id}/chat")
    ResponseEntity<SseEmitter> chat(@PathVariable UUID id, @RequestBody JsonNode body) {
        CaseRecord c = service.require(id);
        String text = lastUserText(body);
        if (text.isEmpty()) {
            throw new ApiProblem(400, "Wpisz treść wiadomości");
        }
        if (text.length() > MAX_TEXT) {
            throw new ApiProblem(400, "Wiadomość może mieć najwyżej 2000 znaków");
        }
        if (hub.isActive(id)) {
            throw ApiProblem.conflict("Ocena sprawy trwa — poczekaj na jej zakończenie");
        }
        EvaluationRow e = cases.latestEvaluation(id).orElse(null);
        if (e == null || e.rules == null || e.routingOutcome == null) {
            throw ApiProblem.conflict("Sprawa nie ma jeszcze oceny");
        }
        List<MessageRow> stored = cases.messages(id);
        var history = new ArrayList<HistoryItem>();
        var additions = new ArrayList<String>();
        for (MessageRow m : stored) {
            history.add(new HistoryItem(m.id(), m.role(), m.text()));
            if ("user".equals(m.role()) && "chat".equals(m.kind())) {
                additions.add(m.text());
            }
        }
        cases.insertMessage(new MessageRow(CasePipeline.messageId(), id, "user", "chat", text, null, null,
                Instant.now()));
        String facts = CaseFacts.proposalFacts(c, e, CaseFacts.routingOf(e), additions).toFactsBlock();
        Integer customerId = c.orderSnapshot() == null ? null : c.orderSnapshot().customer().id();
        var context = new ChatContext(c.type(), facts, List.copyOf(history), customerId, c.orderId());

        var emitter = new SseEmitter(180_000L);
        var writer = new UiMessageStreamWriter(data -> emitter.send(SseEmitter.event().data(data)), json);
        String messageId = CasePipeline.messageId();
        executor.submit(() -> run(id, context, text, writer, emitter, messageId));
        return ResponseEntity.ok()
                .header(UiMessageStreamWriter.HEADER, UiMessageStreamWriter.VERSION)
                .header("Cache-Control", "no-cache")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    private void run(UUID caseId, ChatContext context, String text, UiMessageStreamWriter writer, SseEmitter emitter,
                     String messageId) {
        String textId = "text-1";
        ChatTurnResult result = null;
        var produced = new StringBuilder();
        try {
            writer.start(messageId);
            writer.textStart(textId);
            ChatSink sink = new ChatSink() {
                @Override
                public void delta(String delta) {
                    produced.append(delta);
                    try {
                        writer.textDelta(textId, delta);
                    } catch (IOException ignored) {
                        // clientGone() turns true; the agent stops at its next check.
                    }
                }

                @Override
                public boolean cancelled() {
                    return writer.clientGone();
                }
            };
            result = agent.stream(context, text, sink);
            writer.textEnd(textId);
            writer.finish();
            writer.done();
            emitter.complete();
        } catch (AiStepException ex) {
            log.warn("Chat for case {} failed: {}", caseId, ex.getMessage());
            try {
                writer.error("Nie udało się uzyskać odpowiedzi agenta. Spróbuj ponownie.");
                writer.finish();
                writer.done();
                emitter.complete();
            } catch (IOException ignored) {
                // client already gone
            }
        } catch (IOException ex) {
            log.info("Chat client for case {} disconnected; upstream stream closed", caseId);
        } catch (RuntimeException ex) {
            log.error("Chat for case {} failed unexpectedly", caseId, ex);
            emitter.complete();
        } finally {
            boolean aborted = writer.clientGone() || (result != null && result.aborted());
            String answer = result != null ? result.text() : produced.toString();
            if (!answer.isBlank()) {
                cases.insertMessage(new MessageRow(messageId, caseId, "assistant", "chat",
                        aborted ? answer + " (przerwano)" : answer, null, null, Instant.now()));
            }
        }
    }
}
