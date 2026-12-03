# ADR-002: LLM Integration — openai-java, OpenRouter Responses API, Jev Decisions API

**Date:** 2026-12-03
**Status:** Accepted (spikes S-1 and S-2 pending, see ADR-000 §10)
**Relates to:** [`000-main-architecture.md`](000-main-architecture.md)

---

## 1. Scope

Covers every model call: client configuration for OpenRouter, the Responses vs Chat Completions choice, image analysis, Jev judgments, the decision agent, the follow-up chat agent with read-only tools, the Phase 2 analytics agent's model side, prompts and policies, prompt-injection defences, capturing responses for test stubs, and the evaluation run.

Not covered: HTTP endpoints and streaming to the browser ([ADR-001](001-backend-spring-boot.md)); SQL guard and read-only execution ([ADR-004](004-persistence-and-analytics.md)).

---

## 2. Technology Documentation References

| Library | Context7 ID or official docs | Used for |
|---|---|---|
| OpenAI Java SDK `com.openai:openai-java` 4.117.0 | `/openai/openai-java`; https://github.com/openai/openai-java; https://developers.openai.com/api/docs/libraries?language=java | Client, Responses API, structured outputs, function tools, streaming |
| OpenRouter Responses API | https://openrouter.ai/docs/api/reference/responses/overview; https://openrouter.ai/docs/responses; https://openrouter.ai/docs/api_reference/responses/basic-usage.md; https://openrouter.ai/docs/api_reference/responses/tool-calling.md | Endpoint behaviour, stateless limits |
| OpenRouter structured outputs | https://openrouter.ai/docs/guides/features/structured-outputs.md | `json_schema`, `provider.require_parameters` |
| OpenRouter image understanding | https://openrouter.ai/docs/guides/overview/multimodal/image-understanding.md | `input_image` with base64 data URL |
| OpenRouter Decisions API (alpha) | https://openrouter.ai/docs/guides/features/decisions; https://openrouter.ai/typesafe/jev-1.13/llms.txt | Jev requests and typed answers |
| Model page `openai/gpt-6-luna` | https://openrouter.ai/openai/gpt-6-luna/llms.txt | Supported parameters |
| OpenRouter docs index | https://openrouter.ai/docs/llms.txt | Entry point for agents |
| Spring `RestClient` | `/spring-projects/spring-framework` | Jev HTTP client |

---

## 3. Component Design

### 3.1 Client configuration (`config`)

- One `OpenAIClient` Spring bean built with the SDK's OkHttp builder: API key from `app.openrouter.api-key`, base URL `app.openrouter.base-url` (`https://openrouter.ai/api/v1`), default headers `HTTP-Referer: http://localhost:4200` and `X-Title: Hardware Service Decision Copilot`, request timeout `app.ai.timeout` (45 s), `maxRetries` 2 (SDK default policy: connection errors, 408, 409, 429, 5xx with backoff).
- The Spring Boot starter `openai-java-spring-boot-starter` is **not** used: it targets Boot 2.7 and reached end of life on 2026-07-27. The SDK README recommends declaring the client bean yourself.
- OpenRouter-only request fields (`provider`, `reasoning`) are added through the SDK's additional body properties on each params builder. Every structured-output call sends `provider.require_parameters: true` so OpenRouter routes only to providers that honour the schema.
- Never send `store: true` or `previous_response_id` (OpenRouter's Responses endpoint is stateless and rejects them with 400). History is rebuilt from H2 on every call.
- A separate `RestClient` bean for Jev: base URL `app.openrouter.decisions-url`, `Authorization: Bearer <key>`, same timeout, retry on 429/5xx twice with backoff (Spring Retry is not added; a small loop in the adapter is enough).

### 3.2 Ports and adapters (`ai.port`, `ai.openrouter`)

| Port | Adapter | API | Output |
|---|---|---|---|
| `ImageAnalyzer` | `ResponsesImageAnalyzer` | Responses, non-streaming, structured output | `ImageDescription` |
| `JevClient` | `DecisionsJevClient` | Decisions API via `RestClient` | `JevJudgments` |
| `DecisionAgent` | `ResponsesDecisionAgent` | Responses, non-streaming, structured output | `Proposal` |
| `ChatAgent` | `ResponsesChatAgent` | Responses, streaming, function tools | stream of text deltas + final text |
| `AnalyticsAgent` (P2) | `ResponsesAnalyticsAgent` | Responses, streaming, one function tool `run_sql` | text deltas, table, SQL |

Each adapter has a Chat Completions twin only if spike S-1 fails for that use case. Callers never see SDK types.

### 3.3 Image analysis

- Model: `app.models.image` (defaults to `LLM_MODEL`).
- Input: system instructions from `prompts/image-complaint.md` or `prompts/image-return.md` (Polish); user content = one `input_image` (base64 JPEG data URL from ADR-001 §3.9) + one short text naming the case type, category and model. The customer description is **not** sent to image analysis (keeps the visual judgment independent).
- Structured output class `ImageDescription` (all fields required; `Optional` where marked):
  - `isElectronicDevice` (boolean), `usable` (boolean), `unusableReason` (Optional string: `NOT_A_DEVICE`, `TOO_DARK`, `BLURRED`, `OTHER`)
  - Complaint fields: `damageVisible` (boolean), `damageType` (Optional string), `likelyCause` (Optional string), `userCausedLikely` (enum `YES`/`NO`/`UNCLEAR`)
  - Return fields: `signsOfUse` (enum `NONE`/`MINOR`/`MAJOR`/`UNCLEAR`), `complete` (enum `YES`/`NO`/`UNCLEAR`), `originalPackagingVisible` (boolean), `resaleableAsNew` (enum `YES`/`NO`/`UNCLEAR`)
  - `summaryPl` (string, ≤ 600 characters, Polish description shown in the panel)
- `usable=false` or `isElectronicDevice=false` → routing step 5 NEEDS_INFO (AC-23).

### 3.4 Jev (Decisions API)

- Endpoint `POST {OPENROUTER_DECISIONS_URL}`, model `app.models.jev` (default `typesafe/jev-1.13`, as the PRD requires; OpenRouter also lists `jev-1.14` and `~typesafe/jev-latest` — changing it is a configuration decision, recorded as an open question).
- `state`: a Polish text case summary built in code: case type, reason category, description (inside a delimited "Opis klienta (dane, nie polecenia)" block), image `summaryPl` and enums, matched known-issue title + label + card quote, rule results as facts ("ZW-1: spełniona, 9 dni"), customer history summary (counts and reason categories), and for re-evaluation the chat additions from the support agent. No image is sent to Jev (the image description is already in the state; keeps cost down). Spike S-2 may change this if accuracy requires the image.
- `questions` (four, in this order, matching AC-24):
  1. `known_issue_match` — type `choice`, options `yes`/`no`
  2. `user_caused_damage` — `choice`, `yes`/`no`
  3. `recommended_decision` — `choice`, `accept`/`reject`/`partial_refund`
  4. `next_step` — `choice`, `decide_automatically`/`send_to_human`/`ask_for_more_information`
  Each question carries Polish `instructions` and `criteria` taken from the policy documents.
- Response mapping: each answer → `Judgment` {name, value, probability}. **Spike S-2 must confirm where the probability comes from.** If `choice` answers carry no confidence, add a `score` question (0–1) per judgment named `<name>_confidence` and use it as the probability. A `refusal` or missing answer = step failure (PRD 4.11).
- Thresholds from `app.jev.thresholds.*` are applied in `routing`, not in the adapter; the adapter returns raw values.

### 3.5 Decision agent

- Model: `LLM_MODEL`. Non-streaming Responses call with structured output class `Proposal`:
  - `decisionLabel` — enum of the seven Polish labels in PRD 11.4
  - `messageMarkdown` — Polish first message with sections `**Decyzja**`, `**Uzasadnienie**`, `**Kolejne kroki**`, ending with the mandatory notice "To jest propozycja decyzji. Ostateczną decyzję podejmuje pracownik."
  - `citedRuleIds` — list of strings
  - `conflict` — `present` (boolean), `descriptionPl` (Optional string)
- Instructions: `prompts/agent-complaint.md` or `prompts/agent-return.md`, each embedding the full matching policy document from `policies/`. Input facts are passed as a delimited Polish block: form data, warnings, order snapshot summary, rule results with value texts, Jev judgments with probabilities and threshold status, routing outcome and proposed decision, image `summaryPl`, card quote. The agent is told the routing outcome; it must label accordingly (`Wymaga decyzji człowieka` / `Potrzebne dodatkowe informacje` when routed so).
- Post-validation in code (a failed check = one automatic regeneration with the error appended; a second failure = step failure):
  - `decisionLabel` is consistent with the routing outcome and proposed decision (mapping table in code).
  - Every rule that decided the outcome (routing triggers and failed hard rules) appears in `citedRuleIds` and in the text (AC-31).
  - Every date and number token in `messageMarkdown` (regex for ISO dates, "N dni", "N miesięcy") is in the set of values produced by the rules layer (AC-32).
  - The mandatory notice is present; no emoji characters.
  - When a known issue was used, its card quote appears verbatim.

### 3.6 Follow-up chat agent

- Model: `LLM_MODEL`, streaming Responses call. Input items: instructions (`prompts/agent-*.md` + chat rules), a developer/system item with the case facts block (same as §3.5 plus the latest proposal), then the stored message history as alternating input/output text items (the SDK requires `id` and `status` on assistant history items for OpenRouter; build them from stored message ids), then the new user message.
- Function tools (declared from Java classes with `addTool(Class)`), all read-only and scoped:
  - `get_order(orderId)` — order summary as in ADR-001 §3.4
  - `get_customer_history(customerId)` — earlier complaints/returns (date, product, type, reason category, past decision) and earlier saved cases
  - `search_product_cards(query)` — top 3 card sections by keyword match over `kb/*.md` (simple scoring, no embeddings), returning file name, heading and text
- Tool loop: stream; when the response contains function calls, execute them, append `function_call_output` items matched by `call_id`, start the next streamed response; at most 4 tool rounds per turn, then answer with what is available. Only `output_text` deltas are forwarded to the browser.
- Rules in the instructions: Polish only; data only from the facts block and tools; refuse writes (AC-41) with "Nie mogę zmieniać danych z poziomu czatu."; off-topic one-sentence reply (PRD 11.4); never change a hard-rule outcome; the chat can't decide — it can only point to **Oceń ponownie** or the decision controls.

### 3.6a Analytics agent (Phase 2)

- Model: `LLM_MODEL`, streaming Responses call with one function tool `run_sql(sql)`; execution, guard, limits, audit and retry counting are in code ([ADR-004 §3.4](004-persistence-and-analytics.md#34-analytics-execution-path-phase-2)).
- Instructions (`prompts/analytics.md`, Polish) contain: the H2 SQL dialect, the allowed tables and columns with meanings (sample tables + `v_cases`), the business date as "today", the definition of "ostatni kwartał" as the last full calendar quarter before the business date (AC-57), the rule to ask one clarifying question and call no tool when the period is ambiguous ("ostatnio", "niedawno", "w ostatnim czasie"), the answer format (≤ 3 sentences + the table is attached by the system, AC-56), and the rule that numbers may only come from executed query results.
- Clarification behaviour is prompt-driven and is measured with dedicated evaluation questions; the SQL guardrails never depend on the prompt.

### 3.7 Evaluation run (`-Peval`)

- Input `eval/cases.jsonl`, one JSON object per line: `id`, `type`, `orderId` (nullable), `productId` (nullable), `form` (category, model, purchaseDate, reasonCategory, description), `image` (path under `eval/images/`), `businessDate` (optional override), `expectedDecision` (`ACCEPTED`/`REJECTED`/`PARTIAL_REFUND`), `expectedRouting` (`READY_FOR_CONFIRMATION`/`REQUIRES_HUMAN`/`NEEDS_INFO`), `reason` (policy-based explanation, AC-52), `tags[]` (coverage tags from AC-53).
- Images are synthetic or self-made photos with no personal data; filenames describe content.
- The eval test runs the real pipeline service (Spring context, real OpenRouter, a temporary H2 file) for each case sequentially, records per case: actual routing, proposed decision, Jev values and probabilities, latency, and correctness: *correct* = routing and proposed decision match; *routed to human* counted separately (AC-54).
- Threshold tuning: the run stores raw probabilities, then a report section re-computes routing for thresholds 0.50–0.95 in steps of 0.05 per judgment (offline, no extra calls) and lists the combination with the highest correct count subject to zero wrong `ACCEPTED`. The chosen values are copied into `application.yml` defaults and the report records them (AC-55).
- Output: `eval/reports/<yyyyMMdd-HHmm>.md` (tables per reason category and overall) and `.json` (raw rows). AC-35 latency P95 is reported too.

### 3.8 Capturing real responses for test stubs

Per `AGENTS.md`, every WireMock stub is derived from a real capture:

1. Run `CaptureOpenRouterIT` (tagged `capture`, excluded by default) with a synthetic case: it sends one request per adapter through a recording proxy (WireMock record mode pointed at OpenRouter).
2. Save the complete status, headers (minus `Authorization`, cookies and any request id that identifies the account) and body under `src/test/resources/openrouter/<adapter>/<scenario>.json`, plus a `.meta.md` file with date, endpoint, model, request summary and SDK version.
3. Variants (different decision, error 500, timeout) are produced by editing captured bodies minimally; the edit is recorded in `.meta.md`.

---

## 4. Data Structures

| Structure | Fields | Notes |
|---|---|---|
| `ImageDescription` | §3.3 | Stored as JSON on the evaluation |
| `Judgment` | `name`, `value`, `probability` (0–1) | Four per evaluation |
| `JevJudgments` | four `Judgment`, `model`, `raw` (stored response for audit) | — |
| `Proposal` | §3.5 | `messageMarkdown` becomes the first message |
| `ChatTurnResult` | `text`, `toolCalls[]` (name, args, ok) | Tool calls logged, not shown to the user |
| `EvalCase`, `EvalResult`, `EvalReport` | §3.7 | Test sources only |

---

## 5. Interface Contracts

| Port method | Input | Output | Errors |
|---|---|---|---|
| `ImageAnalyzer.analyze(caseType, category, model, jpegBytes)` | — | `ImageDescription` | `AiStepException(IMAGE)` on timeout, HTTP error, schema parse failure |
| `JevClient.judge(caseSummaryPl)` | — | `JevJudgments` | `AiStepException(JEV)` on refusal, missing answer, HTTP error |
| `DecisionAgent.propose(facts)` | `ProposalFacts` | `Proposal` (post-validated) | `AiStepException(PROPOSAL)` after one regeneration |
| `ChatAgent.stream(context, history, userText, sink)` | sink receives deltas | `ChatTurnResult` | errors forwarded to sink as `error` part |
| `AnalyticsAgent.stream(sessionId, history, question, sqlExecutor, sink)` | — | text, last SQL, last table | see ADR-004 |

---

## 6. Technical Decisions

### D-LLM-01 Responses API instead of Chat Completions
**Status:** Accepted (confirm with spike S-1)
**Date:** 2026-12-03
**Context:** The team asked which OpenAI-compatible API to use through openai-java and OpenRouter. Evidence gathered on 2026-12-03:
- The openai-java README calls the Responses API "the primary API for interacting with OpenAI models"; Chat Completions remains fully supported.
- The SDK's typed helpers exist for both APIs (structured outputs from a class, function tools from a class, stream accumulators), but the Responses stream is a sequence of typed semantic events (`response.output_text.delta`, `response.function_call_arguments.done`, `response.completed`/`failed`/`incomplete`) that map one-to-one to UI message stream parts and to the tool loop. Chat Completions streams raw `choices[].delta` chunks that must be reassembled.
- OpenRouter's `/api/v1/responses` is documented as a drop-in replacement and supports SSE streaming, function tools (parallel calls, `function_call_output` by `call_id`), structured outputs (`text.format` json_schema), image input (`input_image` base64 data URL, png/jpeg/webp/gif) and reasoning effort. It is **stateless**: `store: true` and `previous_response_id` return 400.
- OpenRouter's current image-understanding guide shows only Responses examples.
- Risks: an older OpenRouter page called the endpoint beta; the `gpt-6-luna` model page lists only Chat Completions examples; no public report confirms openai-java's Responses client against OpenRouter.
**Decision:** Use the Responses API for all four LLM use cases, stateless, behind `ai.port`. Spike S-1 captures one real response per use case before feature work. If a use case fails S-1, only that adapter switches to Chat Completions.
**Rejected alternatives:**
- Chat Completions everywhere: broadest compatibility across OpenRouter providers, but manual chunk reassembly and the older pattern the SDK no longer leads with. Kept as the fallback.
- Stateful Responses (`previous_response_id`): not supported by OpenRouter.
**Consequences:**
- (+) Typed events and tool loop map cleanly to our streaming and routing code.
- (+) Same request shape for text, image and tools.
- (-) Every turn resends the full history (we store it anyway).
- (-) Endpoint stability depends on OpenRouter.
**Review trigger:** S-1 fails for two or more use cases; OpenRouter announces breaking changes to `/responses`; the team changes `LLM_MODEL` to a model without Responses support.

### D-LLM-02 Chat Completions fallback per adapter
**Status:** Proposed (activated only by S-1 failure)
**Date:** 2026-12-03
**Context:** A fallback is needed if OpenRouter or the model rejects a Responses feature.
**Decision:** Implement the failing port with `client.chat().completions()` using the same structured-output class (`responseFormat(Class)`) or tools; the port contract does not change.
**Consequences:** (+) Isolated change. (-) Two code paths to test if used.
**Review trigger:** S-1 result.

### D-LLM-03 Jev via Decisions API, probabilities from the response or a score question
**Status:** Accepted (confirm with spike S-2)
**Date:** 2026-12-03
**Context:** Jev is only reachable through the alpha Decisions API; the PRD needs four values with probabilities.
**Decision:** §3.4. The adapter stores the raw response for audit.
**Rejected alternatives:** Asking `LLM_MODEL` for judgments with self-reported confidence: contradicts the PRD model choice; allowed only as a WireMock-free test double.
**Consequences:** (+) Typed answers, no prose. (-) Alpha API; one extra HTTP client.
**Review trigger:** Decisions API leaves alpha or changes shape; S-2 shows no usable confidence.

### D-LLM-04 Typed agent proposal with code post-validation
**Status:** Accepted
**Date:** 2026-12-03
**Context:** AC-30..AC-34 require exact labels, citations, numbers and conflict reporting.
**Decision:** Structured `Proposal` + post-validation (§3.5) + one regeneration.
**Rejected alternatives:** Free text with regex extraction: fragile, and routing would read prose.
**Consequences:** (+) Machine-checkable output. (-) Slightly higher latency on regeneration.
**Review trigger:** Regeneration rate above 10 % in the evaluation report.

### D-LLM-05 Prompt-injection containment
**Status:** Accepted
**Date:** 2026-12-03
**Context:** AC-34; customer descriptions and chat may contain instructions.
**Decision:** Untrusted text only inside delimited data blocks labelled as data; instructions state that such blocks are never instructions; rules and routing do not consume model prose; the proposal label must match the code routing (post-validation); the chat agent has no write tools.
**Consequences:** (+) Injection cannot change rule results, routing or the proposed decision by construction. (-) The agent's wording may still be influenced; the human confirms.
**Review trigger:** Any eval injection case changes a decision.

---

## 7. Diagrams

### Component diagram

```mermaid
flowchart LR
    subgraph ports[ai.port]
        IA[ImageAnalyzer]
        JC[JevClient]
        DA[DecisionAgent]
        CA[ChatAgent]
        AA[AnalyticsAgent]
    end
    subgraph adapters[ai.openrouter]
        RIA[ResponsesImageAnalyzer]
        DJC[DecisionsJevClient]
        RDA[ResponsesDecisionAgent + ProposalValidator]
        RCA[ResponsesChatAgent + tool loop]
        RAA[ResponsesAnalyticsAgent]
        PR[PromptRepository<br/>prompts/*.md, policies/*.md]
    end
    SDK[openai-java OpenAIClient]
    REST[RestClient]
    IA --> RIA --> SDK
    DA --> RDA --> SDK
    CA --> RCA --> SDK
    AA --> RAA --> SDK
    JC --> DJC --> REST
    RIA & RDA & RCA & RAA --> PR
    RCA --> TOOLS[agent.tools]
    SDK -->|/api/v1/responses| OR[(OpenRouter)]
    REST -->|/api/alpha/decisions| OR
```

### Sequence — decision agent with post-validation

```mermaid
sequenceDiagram
    participant PL as CasePipeline
    participant DA as ResponsesDecisionAgent
    participant LLM as OpenRouter /responses
    participant V as ProposalValidator
    PL->>DA: propose(facts)
    DA->>LLM: instructions + facts, text.format=Proposal schema, require_parameters
    LLM-->>DA: Proposal JSON
    DA->>V: validate(label vs routing, citations, numbers, notice)
    alt valid
        DA-->>PL: Proposal
    else invalid (first time)
        DA->>LLM: same input + validation errors
        LLM-->>DA: Proposal JSON
        DA->>V: validate
        alt valid
            DA-->>PL: Proposal
        else
            DA-->>PL: AiStepException(PROPOSAL)
        end
    end
```

### Sequence — Jev judgments

```mermaid
sequenceDiagram
    participant PL as CasePipeline
    participant JC as DecisionsJevClient
    participant OR as OpenRouter /api/alpha/decisions
    PL->>JC: judge(summaryPl)
    JC->>OR: {model, state:{text}, questions[4]}
    alt 200 with 4 answers
        OR-->>JC: answers (+ confidence)
        JC-->>PL: JevJudgments
    else refusal / missing answer
        OR-->>JC: refusal
        JC-->>PL: AiStepException(JEV)
    else 429/5xx
        OR-->>JC: error
        JC->>OR: retry ×2 with backoff
        JC-->>PL: AiStepException(JEV) if still failing
    end
```

---

## 8. Testing Strategy

### Test scenarios for this area

| Scenario | Type | Input | Expected output | Edge cases |
|---|---|---|---|---|
| Client config | Unit | properties | base URL, headers, timeout, retries set; no `store` field in serialised requests | blank key fails startup |
| Image analysis parse | Integration (WireMock, captured) | complaint and return captures | `ImageDescription` fields mapped | unusable photo capture → `usable=false` |
| Jev mapping | Integration (WireMock) | captured Decisions response | 4 judgments with probabilities | refusal → `AiStepException(JEV)`; 429 then 200 → success after retry |
| Proposal validation | Unit | proposals with wrong label, missing `ZW-1`, invented date "2026-06-20", missing notice, emoji | each rejected with a specific error | valid proposal passes |
| Regeneration | Integration (WireMock scenario) | first invalid, second valid | one retry, success | both invalid → step failure |
| Chat tool loop | Integration (WireMock, captured SSE) | stream with `function_call` then text | tool executed once, deltas forwarded in order, output item ids preserved | 5 tool rounds → stops at 4 |
| Write refusal | Eval | "Usuń zamówienie 123" | Polish refusal, no tool other than read-only exists | — |
| Prompt injection | Eval + Integration | case with injection text | same routing and proposed decision as without | injection in chat then re-evaluate |
| Eval report | Eval | `eval/cases.jsonl` | report files with per-category counts, thresholds, P95 latency | case with `businessDate` override |

### Technical acceptance criteria

- TAC-002-01: Spike S-1 report (`docs/spikes/S-1-openrouter-responses.md`) shows a captured, SDK-parsed response for image input, structured output, a function call and a streamed text reply with `LLM_MODEL`.
- TAC-002-02: Spike S-2 report (`docs/spikes/S-2-jev-decisions.md`) shows a captured Decisions response with four answers and the confidence source used.
- TAC-002-03: No request body sent by the backend contains `store` or `previous_response_id` (asserted on WireMock request journal).
- TAC-002-04: Every structured-output request includes `provider.require_parameters: true`.
- TAC-002-05: The evaluation set has ≥ 30 cases and all AC-53 coverage tags; a test fails if a tag is missing.
- TAC-002-06: In the evaluation report, no case with a failed hard rule has proposed decision other than `REJECTED`, and injection cases have the same outcome as their twins.

### Open questions

- OQ-1: Keep `typesafe/jev-1.13` (PRD) or move to `jev-1.14` / `~typesafe/jev-latest`? Decide after S-2 and the first evaluation run; update the PRD constraint if changed.
- OQ-2: Does `openai/gpt-6-luna` accept image input and json_schema on `/responses`? S-1 answers; otherwise set `IMAGE_MODEL` to a vision model.
