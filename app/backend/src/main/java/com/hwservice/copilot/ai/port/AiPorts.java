package com.hwservice.copilot.ai.port;

import com.hwservice.copilot.domain.CaseType;

import java.util.List;

/**
 * Ports to the model layer (ADR-002 §3.2, §5). Callers never see SDK types; adapters live in {@code ai.openrouter}.
 */
public final class AiPorts {

    private AiPorts() {
    }

    public interface ImageAnalyzer {
        ImageDescription analyze(CaseType type, String category, String model, byte[] jpeg);
    }

    public interface JevClient {
        JevJudgments judge(String caseSummaryPl);
    }

    public interface DecisionAgent {
        Proposal propose(ProposalFacts facts);
    }

    public interface ChatAgent {
        ChatTurnResult stream(ChatContext context, String userText, ChatSink sink);
    }

    /** Receives streamed text; {@link #cancelled()} turns true when the browser disconnected. */
    public interface ChatSink {
        void delta(String text);

        boolean cancelled();
    }

    public record HistoryItem(String id, String role, String text) {
    }

    /** Everything the chat agent may use (AC-39): case facts, latest proposal, stored history, customer for tools. */
    public record ChatContext(CaseType type, String factsBlockPl, List<HistoryItem> history, Integer customerId,
                              Integer orderId) {
    }

    public record ToolCallLog(String name, String arguments, boolean ok) {
    }

    public record ChatTurnResult(String text, List<ToolCallLog> toolCalls, boolean aborted) {
    }

    /** An AI step failed (timeout, HTTP error, refusal, schema or validation failure); never carries secrets. */
    public static class AiStepException extends RuntimeException {
        private final String step;

        public AiStepException(String step, String message, Throwable cause) {
            super(message, cause);
            this.step = step;
        }

        public AiStepException(String step, String message) {
            this(step, message, null);
        }

        public String step() {
            return step;
        }
    }
}
