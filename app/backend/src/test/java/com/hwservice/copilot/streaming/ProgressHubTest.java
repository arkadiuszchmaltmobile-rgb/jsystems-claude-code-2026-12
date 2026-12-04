package com.hwservice.copilot.streaming;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A subscriber that connects mid-run must see every step already reported, not only the last one. */
class ProgressHubTest {

    final ProgressHub hub = new ProgressHub(3600);
    final UUID id = UUID.randomUUID();
    final ProgressHub.Event idle = new ProgressHub.Event("done", Map.of("status", "READY_FOR_CONFIRMATION"));

    @AfterEach
    void close() {
        hub.close();
    }

    @Test
    void lateSubscriberGetsAllStepsOfTheActiveRun() {
        hub.tryClaim(id);
        hub.publish(id, "step", Map.of("step", "IMAGE", "state", "DONE"));
        hub.publish(id, "step", Map.of("step", "RULES", "state", "DONE"));
        hub.publish(id, "step", Map.of("step", "JEV", "state", "RUNNING"));

        assertThat(hub.replay(id, idle)).extracting(e -> (Object) ((Map<?, ?>) e.data()).get("step"))
                .containsExactly("IMAGE", "RULES", "JEV");
    }

    @Test
    void newRunForgetsPreviousRunEvents() {
        hub.tryClaim(id);
        hub.publish(id, "step", Map.of("step", "IMAGE", "state", "DONE"));
        hub.publish(id, "done", Map.of("status", "REQUIRES_HUMAN"));
        hub.release(id);

        hub.tryClaim(id);
        hub.publish(id, "step", Map.of("step", "IMAGE", "state", "RUNNING"));

        assertThat(hub.replay(id, idle)).hasSize(1).first()
                .extracting(e -> (Object) ((Map<?, ?>) e.data()).get("state")).isEqualTo("RUNNING");
    }

    @Test
    void finishedRunReplaysOnlyTheTerminalEvent() {
        hub.tryClaim(id);
        hub.publish(id, "step", Map.of("step", "IMAGE", "state", "DONE"));
        hub.publish(id, "failed", Map.of("step", "JEV", "message", "x"));
        hub.release(id);

        assertThat(hub.replay(id, idle)).extracting(ProgressHub.Event::name).containsExactly("failed");
    }

    @Test
    void idleCaseWithoutHistoryReplaysCurrentState() {
        assertThat(hub.replay(id, idle)).containsExactly(idle);
    }
}
