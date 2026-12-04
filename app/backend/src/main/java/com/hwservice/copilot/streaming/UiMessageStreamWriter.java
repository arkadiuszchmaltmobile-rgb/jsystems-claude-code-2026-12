package com.hwservice.copilot.streaming;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes AI SDK UI message stream v1 parts (ADR-001 §3.10). Each call emits one SSE {@code data:} payload through
 * {@link DataSink}; the transport adds the framing. A failed write marks the client as gone and rethrows, so the
 * caller can stop the upstream model stream.
 */
public class UiMessageStreamWriter {

    public static final String HEADER = "x-vercel-ai-ui-message-stream";
    public static final String VERSION = "v1";

    @FunctionalInterface
    public interface DataSink {
        void send(String data) throws IOException;
    }

    private final DataSink sink;
    private final JsonMapper json;
    private volatile boolean clientGone;

    public UiMessageStreamWriter(DataSink sink, JsonMapper json) {
        this.sink = sink;
        this.json = json;
    }

    public boolean clientGone() {
        return clientGone;
    }

    public void start(String messageId) throws IOException {
        part("start", "messageId", messageId);
    }

    public void textStart(String id) throws IOException {
        part("text-start", "id", id);
    }

    public void textDelta(String id, String delta) throws IOException {
        var m = new LinkedHashMap<String, Object>();
        m.put("type", "text-delta");
        m.put("id", id);
        m.put("delta", delta);
        write(json.writeValueAsString(m));
    }

    public void textEnd(String id) throws IOException {
        part("text-end", "id", id);
    }

    public void data(String name, Object data) throws IOException {
        var m = new LinkedHashMap<String, Object>();
        m.put("type", "data-" + name);
        m.put("data", data);
        write(json.writeValueAsString(m));
    }

    public void error(String errorText) throws IOException {
        part("error", "errorText", errorText);
    }

    public void finish() throws IOException {
        write(json.writeValueAsString(Map.of("type", "finish")));
    }

    public void done() throws IOException {
        write("[DONE]");
    }

    private void part(String type, String key, String value) throws IOException {
        var m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        m.put(key, value);
        write(json.writeValueAsString(m));
    }

    private void write(String data) throws IOException {
        try {
            sink.send(data);
        } catch (IOException | IllegalStateException e) {
            clientGone = true;
            throw e instanceof IOException io ? io : new IOException(e);
        }
    }
}
