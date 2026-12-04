package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.domain.CaseType;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Polish prompts and policies from {@code prompts/} and {@code policies/} on the classpath (ADR-000 D-09). */
public class PromptRepository {

    private final String imageComplaint = read("prompts/image-complaint.md");
    private final String imageReturn = read("prompts/image-return.md");
    private final String agentComplaint = read("prompts/agent-complaint.md")
            .replace("{{POLICY}}", read("policies/complaints-policy.md"));
    private final String agentReturn = read("prompts/agent-return.md")
            .replace("{{POLICY}}", read("policies/returns-policy.md"));
    private final String chatRules = read("prompts/chat-rules.md");

    public String image(CaseType type) {
        return type == CaseType.COMPLAINT ? imageComplaint : imageReturn;
    }

    public String agent(CaseType type) {
        return type == CaseType.COMPLAINT ? agentComplaint : agentReturn;
    }

    public String chat(CaseType type) {
        return agent(type) + "\n\n" + chatRules;
    }

    public static String read(String path) {
        try (InputStream in = PromptRepository.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
