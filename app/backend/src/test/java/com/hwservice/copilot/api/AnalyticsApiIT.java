package com.hwservice.copilot.api;

import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.analytics.AnalyticsAgent;
import com.hwservice.copilot.analytics.AnalyticsTurn;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code POST /api/analytics/chat}: UI message stream with text, then {@code data-table} and {@code data-sql} parts
 * from a query really executed as ANALYST; "pokaż SQL" answered from the session without the model (AC-56, AC-64).
 * The model port is replaced; the guard, executor and audit are real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalyticsApiIT {

    static final String SQL = "SELECT supplier AS dostawca, COUNT(*) AS liczba FROM products GROUP BY supplier ORDER BY supplier";

    @MockitoBean
    AnalyticsAgent agent;
    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;

    static String body(String session, String text) {
        return """
                {"id":"%s","messages":[{"id":"u1","role":"user","parts":[{"type":"text","text":"%s"}]}]}"""
                .formatted(session, text);
    }

    String stream(String session, String text) throws Exception {
        MvcResult async = mvc.perform(post("/api/analytics/chat").contentType(MediaType.APPLICATION_JSON)
                        .content(body(session, text)))
                .andExpect(request().asyncStarted())
                .andExpect(header().string("x-vercel-ai-ui-message-stream", "v1"))
                .andReturn();
        for (int i = 0; i < 100; i++) {
            String s = async.getResponse().getContentAsString(StandardCharsets.UTF_8);
            if (s.contains("[DONE]")) {
                return s;
            }
            Thread.sleep(50);
        }
        return async.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void answerStreamsTextThenTableAndSqlParts() throws Exception {
        String session = "s" + UUID.randomUUID().toString().replace("-", "");
        when(agent.answer(any(), any(), any())).thenAnswer(inv -> {
            AnalyticsTurn turn = inv.getArgument(1);
            ChatSink sink = inv.getArgument(2);
            turn.runSql("{\"sql\":\"" + SQL + "\"}");
            sink.delta("Produkty dostarcza 6 dostawców.");
            return new AnalyticsAgent.Result("Produkty dostarcza 6 dostawców.", false, false);
        });

        String s = stream(session, "Ilu jest dostawców?");

        assertThat(s).contains("\"type\":\"text-delta\"").contains("\"type\":\"data-table\"")
                .contains("\"DOSTAWCA\"").contains("TechSource Shenzhen").contains("\"type\":\"data-sql\"")
                .contains("data: [DONE]");
        assertThat(s.indexOf("\"type\":\"text-end\"")).isLessThan(s.indexOf("\"type\":\"data-table\""));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM analytics_query_log WHERE session_id = ?").param(session)
                .query(Integer.class).single()).isEqualTo(1);

        String show = stream(session, "pokaż SQL");
        assertThat(show).contains("\"type\":\"data-sql\"").contains("GROUP BY supplier");
    }

    @Test
    void showSqlNeverCallsTheModel() throws Exception {
        String show = stream("fresh-session", "Pokaż SQL");
        assertThat(show).contains("nie wykonano jeszcze").doesNotContain("data-sql");
        verifyNoInteractions(agent);
    }

    @Test
    void thirdFailureEndsWithoutATable() throws Exception {
        when(agent.answer(any(), any(), any())).thenAnswer(inv -> {
            AnalyticsTurn turn = inv.getArgument(1);
            ChatSink sink = inv.getArgument(2);
            turn.runSql("{\"sql\":\"SELECT a FROM products\"}");
            turn.runSql("{\"sql\":\"SELECT b FROM products\"}");
            turn.runSql("{\"sql\":\"SELECT c FROM products\"}");
            sink.delta(AnalyticsAgent.FAILED_PL);
            return new AnalyticsAgent.Result(AnalyticsAgent.FAILED_PL, false, turn.exhausted());
        });

        String s = stream("fail-session", "Pytanie");

        assertThat(s).contains("Nie udało się odpowiedzieć na pytanie").doesNotContain("data-table");
    }

    @Test
    void missingSessionIdIsRejected() throws Exception {
        mvc.perform(post("/api/analytics/chat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[{\"id\":\"u\",\"role\":\"user\",\"parts\":[{\"type\":\"text\",\"text\":\"x\"}]}]}"))
                .andExpect(status().isBadRequest());
    }
}
