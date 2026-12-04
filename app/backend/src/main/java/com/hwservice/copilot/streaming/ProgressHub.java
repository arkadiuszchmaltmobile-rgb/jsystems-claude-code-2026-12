package com.hwservice.copilot.streaming;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Pipeline progress fan-out keyed by case id (ADR-001 §3.7, §3.10). Keeps the last event so a late subscriber gets
 * the current step at once, and guards one active run per case.
 */
public class ProgressHub implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ProgressHub.class);
    static final long EMITTER_TIMEOUT_MS = 180_000;

    public record Event(String name, Object data) {
        public boolean terminal() {
            return "done".equals(name) || "failed".equals(name);
        }
    }

    private final Map<UUID, List<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final Map<UUID, Event> last = new ConcurrentHashMap<>();
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService heartbeat =
            Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("sse-heartbeat").factory());

    public ProgressHub(long heartbeatSeconds) {
        heartbeat.scheduleAtFixedRate(this::beat, heartbeatSeconds, heartbeatSeconds, TimeUnit.SECONDS);
    }

    /** Claims the case for one pipeline run; false when a run is already active (→ 409). */
    public boolean tryClaim(UUID caseId) {
        boolean claimed = active.add(caseId);
        if (claimed) {
            last.remove(caseId);
        }
        return claimed;
    }

    public void release(UUID caseId) {
        active.remove(caseId);
    }

    public boolean isActive(UUID caseId) {
        return active.contains(caseId);
    }

    public SseEmitter subscribe(UUID caseId, Event currentWhenIdle) {
        var emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        Event current = last.get(caseId);
        if (current == null && !active.contains(caseId)) {
            current = currentWhenIdle;
        }
        if (current != null && current.terminal()) {
            send(emitter, current);
            emitter.complete();
            return emitter;
        }
        var list = emitters.computeIfAbsent(caseId, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        Runnable remove = () -> list.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        if (current != null) {
            send(emitter, current);
        }
        return emitter;
    }

    public void publish(UUID caseId, String name, Object data) {
        var event = new Event(name, data);
        last.put(caseId, event);
        var list = emitters.getOrDefault(caseId, List.of());
        for (SseEmitter emitter : list) {
            if (!send(emitter, event)) {
                list.remove(emitter);
            } else if (event.terminal()) {
                emitter.complete();
            }
        }
        if (event.terminal()) {
            emitters.remove(caseId);
        }
    }

    private boolean send(SseEmitter emitter, Event event) {
        try {
            emitter.send(SseEmitter.event().name(event.name()).data(event.data()));
            return true;
        } catch (IOException | IllegalStateException e) {
            return false;
        }
    }

    private void beat() {
        emitters.values().forEach(list -> list.forEach(emitter -> {
            try {
                emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                list.remove(emitter);
            }
        }));
    }

    @Override
    public void close() {
        heartbeat.shutdownNow();
        log.debug("Progress hub closed");
    }
}
