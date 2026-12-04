package com.hwservice.copilot.analytics;

import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.ai.port.AiPorts.HistoryItem;

import java.time.LocalDate;
import java.util.List;

/** Phase 2 analytics agent port (ADR-002 §3.6a). Tool calls go through the given {@link AnalyticsTurn}. */
public interface AnalyticsAgent {

    String FAILED_PL = "Nie udało się odpowiedzieć na pytanie.";

    Result answer(Request request, AnalyticsTurn turn, ChatSink sink);

    record Request(String question, List<HistoryItem> history, LocalDate businessDate) {
    }

    /** {@code exhausted}: the turn ended after the third failed attempt (AC-63). */
    record Result(String text, boolean aborted, boolean exhausted) {
    }
}
