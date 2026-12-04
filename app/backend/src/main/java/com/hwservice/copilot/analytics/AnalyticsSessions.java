package com.hwservice.copilot.analytics;

import com.hwservice.copilot.ai.port.AiPorts.HistoryItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-memory analytics chat sessions (ADR-004 §3.4: PoC, not persisted; only the audit log is). Keeps the text history
 * and the last executed query, which answers "pokaż SQL" without the model (AC-64).
 */
public class AnalyticsSessions {

    static final int MAX_SESSIONS = 200;
    static final int MAX_HISTORY = 20;

    public static final class Session {
        private final List<HistoryItem> history = new ArrayList<>();
        private AnalyticsTurn.Executed lastExecuted;

        public synchronized List<HistoryItem> history() {
            return List.copyOf(history);
        }

        public synchronized void add(HistoryItem item) {
            history.add(item);
            while (history.size() > MAX_HISTORY) {
                history.removeFirst();
            }
        }

        public synchronized AnalyticsTurn.Executed lastExecuted() {
            return lastExecuted;
        }

        public synchronized void lastExecuted(AnalyticsTurn.Executed executed) {
            this.lastExecuted = executed;
        }
    }

    private final Map<String, Session> sessions = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Session> eldest) {
            return size() > MAX_SESSIONS;
        }
    };

    public synchronized Session get(String id) {
        return sessions.computeIfAbsent(id, k -> new Session());
    }
}
