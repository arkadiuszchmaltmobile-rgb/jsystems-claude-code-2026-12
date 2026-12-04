package com.hwservice.copilot.streaming;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AI SDK UI message stream v1 parts, byte-exact (ADR-001 §3.10, §8). */
class UiMessageStreamWriterTest {

    private final List<String> sent = new ArrayList<>();
    private final UiMessageStreamWriter writer = new UiMessageStreamWriter(sent::add, JsonMapper.builder().build());

    @Test
    void textMessageInTwoDeltas() throws IOException {
        writer.start("msg_1");
        writer.textStart("t1");
        writer.textDelta("t1", "Dzień ");
        writer.textDelta("t1", "dobry");
        writer.textEnd("t1");
        writer.finish();
        writer.done();

        assertThat(sent).containsExactly(
                "{\"type\":\"start\",\"messageId\":\"msg_1\"}",
                "{\"type\":\"text-start\",\"id\":\"t1\"}",
                "{\"type\":\"text-delta\",\"id\":\"t1\",\"delta\":\"Dzień \"}",
                "{\"type\":\"text-delta\",\"id\":\"t1\",\"delta\":\"dobry\"}",
                "{\"type\":\"text-end\",\"id\":\"t1\"}",
                "{\"type\":\"finish\"}",
                "[DONE]");
        assertThat(UiMessageStreamWriter.HEADER).isEqualTo("x-vercel-ai-ui-message-stream");
    }

    @Test
    void errorPartMidStream() throws IOException {
        writer.start("m");
        writer.error("Nie udało się uzyskać odpowiedzi.");
        writer.finish();
        writer.done();

        assertThat(sent.get(1)).isEqualTo("{\"type\":\"error\",\"errorText\":\"Nie udało się uzyskać odpowiedzi.\"}");
        assertThat(sent).endsWith("{\"type\":\"finish\"}", "[DONE]");
    }

    @Test
    void dataPartKeepsName() throws IOException {
        writer.data("sql", Map.of("text", "SELECT 1"));

        assertThat(sent).containsExactly("{\"type\":\"data-sql\",\"data\":{\"text\":\"SELECT 1\"}}");
    }

    @Test
    void escapesQuotesAndNewlines() throws IOException {
        writer.textDelta("t", "a\"b\nc");

        assertThat(sent).containsExactly("{\"type\":\"text-delta\",\"id\":\"t\",\"delta\":\"a\\\"b\\nc\"}");
    }

    @Test
    void writeFailureMarksClientGone() {
        var broken = new UiMessageStreamWriter(data -> {
            throw new IOException("closed");
        }, JsonMapper.builder().build());

        assertThatThrownBy(() -> broken.textDelta("t", "x")).isInstanceOf(IOException.class);
        assertThat(broken.clientGone()).isTrue();
    }
}
