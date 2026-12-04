package com.hwservice.copilot.ai.openrouter;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.hwservice.copilot.agent.tools.ReadOnlyTools;
import com.hwservice.copilot.ai.port.AiPorts.AiStepException;
import com.hwservice.copilot.ai.port.AiPorts.ChatContext;
import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.domain.CaseType;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Adapters against WireMock stubs derived from the real OpenRouter captures in {@code openrouter/} (TAC-04). */
class OpenRouterAdaptersTest {

    private static final String KEY = "sk-or-test-sentinel-0000";

    private WireMockServer wm;
    private OpenAIClient client;
    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void start() {
        wm = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wm.start();
        client = OpenAIOkHttpClient.builder().apiKey(KEY).baseUrl(wm.baseUrl()).maxRetries(0)
                .timeout(Duration.ofSeconds(5)).build();
    }

    @AfterEach
    void stop() {
        client.close();
        wm.stop();
    }

    private static String resource(String path) {
        try (InputStream in = OpenRouterAdaptersTest.class.getClassLoader().getResourceAsStream("openrouter/" + path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private DecisionsJevClient jev() {
        return new DecisionsJevClient(json, wm.baseUrl() + "/decisions", KEY, "typesafe/jev-1.13", Duration.ofSeconds(5));
    }

    @Test
    void jevParsesCapturedDecisionsResponse() {
        wm.stubFor(post("/decisions").willReturn(okJson(resource("jev/accept-complaint.json"))));

        var judgments = jev().judge("Typ sprawy: reklamacja");

        assertThat(judgments.knownIssueMatch().value()).isEqualTo("yes");
        assertThat(judgments.knownIssueMatch().probability()).isEqualTo(1.0);
        assertThat(judgments.recommendedDecision().value()).isEqualTo("accept");
        assertThat(judgments.nextStep().value()).isEqualTo("decide_automatically");
        assertThat(judgments.nextStep().probability()).isEqualTo(0.99);
        assertThat(judgments.model()).isEqualTo("typesafe/jev-1.13-20260917");
        wm.verify(postRequestedFor(urlEqualTo("/decisions"))
                .withHeader("Authorization", equalTo("Bearer " + KEY))
                .withRequestBody(matchingJsonPath("$.questions.known_issue_match.type", equalTo("choice")))
                .withRequestBody(matchingJsonPath("$.questions.next_step.criteria.send_to_human"))
                .withRequestBody(matchingJsonPath("$.state", equalTo("Typ sprawy: reklamacja"))));
    }

    @Test
    void jevRetriesServerErrorsThenFails() {
        wm.stubFor(post("/decisions").willReturn(serverError()));

        assertThatThrownBy(() -> jev().judge("x"))
                .isInstanceOf(AiStepException.class)
                .hasMessageContaining("500")
                .satisfies(e -> assertThat(((AiStepException) e).step()).isEqualTo("JEV"));
        wm.verify(3, postRequestedFor(urlEqualTo("/decisions")));
    }

    @Test
    void jevMissingAnswerIsAStepFailure() {
        wm.stubFor(post("/decisions").willReturn(okJson("""
                {"model":"m","answers":{"known_issue_match":{"type":"refusal","reason":"no"}}}""")));

        assertThatThrownBy(() -> jev().judge("x")).isInstanceOf(AiStepException.class);
    }

    @Test
    void imageAnalyzerSendsSchemaAndParsesCapturedResponse() {
        wm.stubFor(post("/responses").willReturn(okJson(resource("image/complaint-phone.json"))));
        var analyzer = new ResponsesImageAnalyzer(new ResponsesGateway(client), new PromptRepository(), json, "openai/gpt-6-luna");

        ImageDescription d = analyzer.analyze(CaseType.COMPLAINT, "screen issue", "Nexon P8", new byte[]{1, 2, 3});

        assertThat(d.isElectronicDevice()).isTrue();
        assertThat(d.summaryPl()).isNotBlank();
        wm.verify(postRequestedFor(urlEqualTo("/responses"))
                .withRequestBody(matchingJsonPath("$.text.format.type", equalTo("json_schema")))
                .withRequestBody(matchingJsonPath("$.text.format.strict", equalTo("true")))
                .withRequestBody(matchingJsonPath("$.provider.require_parameters", equalTo("true")))
                .withRequestBody(matchingJsonPath("$.input[1].content[1].type", equalTo("input_image")))
                .withRequestBody(notContaining("\"store\"")));
    }

    @Test
    void chatRunsToolRoundAndStreamsText() {
        wm.stubFor(post("/responses").inScenario("chat").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok(resource("chat/tool-call.sse")).withHeader("Content-Type", "text/event-stream"))
                .willSetStateTo("tool-done"));
        wm.stubFor(post("/responses").inScenario("chat").whenScenarioStateIs("tool-done")
                .willReturn(ok(resource("chat/text-after-tool.sse")).withHeader("Content-Type", "text/event-stream")));
        var calls = new ArrayList<String>();
        var tools = new ReadOnlyTools(null, null, json) {
            @Override
            public Result execute(String name, String argumentsJson, Integer scope) {
                calls.add(name + argumentsJson + "@" + scope);
                return new Result("{\"orderId\":4,\"status\":\"completed\"}", true);
            }
        };
        var agent = new ResponsesChatAgent(new ResponsesGateway(client), new PromptRepository(), tools, "openai/gpt-6-luna");
        var deltas = new ArrayList<String>();
        ChatSink sink = new ChatSink() {
            public void delta(String text) {
                deltas.add(text);
            }

            public boolean cancelled() {
                return false;
            }
        };

        var result = agent.stream(new ChatContext(CaseType.COMPLAINT, "FAKTY", List.of(), 12, 4), "Jaki status?", sink);

        assertThat(calls).containsExactly("get_order{\"orderId\":4}@12");
        assertThat(result.toolCalls()).hasSize(1);
        assertThat(result.text()).startsWith("Zamówienie");
        assertThat(String.join("", deltas)).isEqualTo(result.text());
        wm.verify(postRequestedFor(urlEqualTo("/responses"))
                .withRequestBody(matchingJsonPath("$.input[?(@.type == 'function_call_output')].call_id",
                        equalTo("call_jpRXGhHwA863rqB9NDOcVgh0"))));
    }

    @Test
    void chatStopsWhenClientDisconnects() {
        wm.stubFor(post("/responses").willReturn(ok(resource("chat/text-after-tool.sse"))
                .withHeader("Content-Type", "text/event-stream")));
        var agent = new ResponsesChatAgent(new ResponsesGateway(client), new PromptRepository(),
                new ReadOnlyTools(null, null, json), "openai/gpt-6-luna");
        ChatSink sink = new ChatSink() {
            public void delta(String text) {
            }

            public boolean cancelled() {
                return true;
            }
        };

        var result = agent.stream(new ChatContext(CaseType.RETURN, "F", List.of(), null, null), "?", sink);

        assertThat(result.aborted()).isTrue();
    }
}
