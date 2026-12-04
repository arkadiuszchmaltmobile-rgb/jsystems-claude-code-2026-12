package com.hwservice.copilot.config;

import com.hwservice.copilot.agent.tools.ReadOnlyTools;
import com.hwservice.copilot.ai.openrouter.DecisionsJevClient;
import com.hwservice.copilot.ai.openrouter.PromptRepository;
import com.hwservice.copilot.ai.openrouter.ProposalValidator;
import com.hwservice.copilot.ai.openrouter.ResponsesChatAgent;
import com.hwservice.copilot.ai.openrouter.ResponsesDecisionAgent;
import com.hwservice.copilot.ai.openrouter.ResponsesGateway;
import com.hwservice.copilot.ai.openrouter.ResponsesImageAnalyzer;
import com.hwservice.copilot.ai.port.AiPorts.ChatAgent;
import com.hwservice.copilot.ai.port.AiPorts.DecisionAgent;
import com.hwservice.copilot.ai.port.AiPorts.ImageAnalyzer;
import com.hwservice.copilot.ai.port.AiPorts.JevClient;
import com.hwservice.copilot.sampledata.ProductCardRepository;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Model adapters behind the {@code ai.port} interfaces (ADR-002 §5). The key stays server-side (AC-45). */
@Configuration
public class AiConfig {

    @Bean(destroyMethod = "close")
    OpenAIClient openAiClient(AppProperties props) {
        String key = props.openrouter().apiKey();
        if (key == null || key.isBlank()) {
            throw new IllegalStateException(
                    "OPENROUTER_API_KEY is not set. Copy .env.example to .env in the repository root and set the key.");
        }
        return OpenAIOkHttpClient.builder()
                .apiKey(key)
                .baseUrl(props.openrouter().baseUrl())
                .timeout(props.ai().timeout())
                .maxRetries(2)
                .putHeader("HTTP-Referer", "http://localhost:4200")
                .putHeader("X-Title", "Hardware Service Decision Copilot")
                .build();
    }

    @Bean
    ResponsesGateway responsesGateway(OpenAIClient client) {
        return new ResponsesGateway(client);
    }

    @Bean
    PromptRepository promptRepository() {
        return new PromptRepository();
    }

    @Bean
    ProposalValidator proposalValidator() {
        return new ProposalValidator();
    }

    @Bean
    ReadOnlyTools readOnlyTools(SampleDataRepository sample, ProductCardRepository cards, JsonMapper json) {
        return new ReadOnlyTools(sample, cards, json);
    }

    @Bean
    ImageAnalyzer imageAnalyzer(ResponsesGateway gateway, PromptRepository prompts, JsonMapper json, AppProperties props) {
        return new ResponsesImageAnalyzer(gateway, prompts, json, props.models().image());
    }

    @Bean
    JevClient jevClient(JsonMapper json, AppProperties props) {
        return new DecisionsJevClient(json, props.openrouter().decisionsUrl(), props.openrouter().apiKey(),
                props.models().jev(), props.ai().timeout());
    }

    @Bean
    DecisionAgent decisionAgent(ResponsesGateway gateway, PromptRepository prompts, ProposalValidator validator,
                                JsonMapper json, AppProperties props) {
        return new ResponsesDecisionAgent(gateway, prompts, validator, json, props.models().llm());
    }

    @Bean
    ChatAgent chatAgent(ResponsesGateway gateway, PromptRepository prompts, ReadOnlyTools tools, AppProperties props) {
        return new ResponsesChatAgent(gateway, prompts, tools, props.models().llm());
    }
}
