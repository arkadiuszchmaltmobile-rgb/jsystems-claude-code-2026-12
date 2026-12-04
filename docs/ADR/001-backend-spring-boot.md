# ADR-001: Backend — Spring Boot Application, Case Pipeline, Rules and API

**Date:** 2026-12-03
**Status:** Accepted
**Relates to:** [`000-main-architecture.md`](000-main-architecture.md)

---

## 1. Scope

Covers `app/backend`: project initialisation with Maven and Spring Boot, package design, the case pipeline, rules layer, routing, image handling, REST and SSE endpoints, error handling and backend tests.

Not covered: model prompts, openai-java and Jev details ([ADR-002](002-llm-integration.md)); Angular ([ADR-003](003-frontend-angular.md)); table definitions, sample import and analytics guardrails ([ADR-004](004-persistence-and-analytics.md)).

---

## 2. Technology Documentation References

| Library | Context7 ID or official docs | Used for |
|---|---|---|
| Spring Boot 4.2.0 | `/spring-projects/spring-boot`, `/websites/spring_io_spring-boot` | Auto-configuration, config properties, Boot 4 test starters |
| Spring Framework 7 | `/spring-projects/spring-framework`; https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-async.html | `SseEmitter`, async timeouts, `RestClient`, `ProblemDetail` |
| Spring Initializr | https://start.spring.io | Project generation |
| H2 | `/h2database/h2database` | Database (see ADR-004) |
| TwelveMonkeys ImageIO WebP 3.12.0 (*verify*) | https://github.com/haraldk/TwelveMonkeys | Reading WebP uploads (JDK 25 ImageIO reads only JPEG, PNG, GIF, BMP, WBMP, TIFF — verified on the VM JDK) |
| WireMock Spring Boot (*verify* Boot 4 compatible version) | `/websites/wiremock`; https://wiremock.org/docs/spring-boot/ | `@EnableWireMock` stubs of OpenRouter |

---

## 3. Component Design

### 3.1 Project initialisation (exact procedure)

Prerequisites verified on the course VM: Java 25 (Temurin) installed, **no global Maven** — the Maven Wrapper from Initializr is used for every build command.

1. From the repository root in PowerShell, download the Initializr project (verified working without a browser):

   ```powershell
   Invoke-WebRequest https://start.spring.io/starter.zip -Body @{type='maven-project';language='java';bootVersion='4.2.0';javaVersion='25';groupId='com.hwservice';artifactId='backend';name='backend';packageName='com.hwservice.copilot';dependencies='web,validation,actuator,data-jdbc,flyway,h2,configuration-processor,devtools'} -OutFile $env:TEMP\backend.zip
   ```

   ```powershell
   Expand-Archive $env:TEMP\backend.zip -DestinationPath app\backend
   ```

2. The archive contains `mvnw`, `mvnw.cmd` and `.mvn/wrapper/`. Commit them. Every command uses `.\mvnw.cmd` from `app/backend`.
3. Add to `pom.xml` (pin versions after checking Maven Central): `com.openai:openai-java` 4.117.0, `com.twelvemonkeys.imageio:imageio-webp`, test-scoped `org.wiremock.integrations:wiremock-spring-boot`, and `com.github.jsqlparser:jsqlparser` (Phase 2, ADR-004). Boot 4 gives modular starters: `web` resolves to `spring-boot-starter-webmvc`, `flyway` to `spring-boot-starter-flyway`; each has its own test starter (`spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jdbc-test`). Do not copy Boot 3 starter names from older examples.
4. Add a Maven profile `eval` that runs only JUnit tests tagged `eval`; the default Surefire/Failsafe configuration excludes that tag (D-08).
5. `application.yml` settings (values, not code):
   - `spring.config.import: optional:file:../../.env[.properties]`
   - `spring.threads.virtual.enabled: true`
   - `spring.servlet.multipart.max-file-size: 10MB`, `max-request-size: 11MB`
   - `spring.mvc.async.request-timeout: 180s` (chat and progress streams; each emitter also sets its own timeout)
   - `server.compression.enabled: false` (keeps SSE unbuffered)
   - `spring.datasource.url: jdbc:h2:file:${APP_DATA_DIR:./data}/copilot;AUTO_SERVER=FALSE`
   - `spring.h2.console.enabled: false` (enabled only in profile `dev`)
   - `app.*` typed properties listed in §4.1
6. Add `app/backend/data/` to `.gitignore`.
7. Startup check: `.\mvnw.cmd spring-boot:run`, then `GET http://localhost:8080/actuator/health` returns `UP` and the log shows Flyway applied all migrations.

Build/test commands: `.\mvnw.cmd verify` (unit + integration, no network), `.\mvnw.cmd -Peval verify` (evaluation, real models).

### 3.2 Packages

As in ADR-000 §4. Rules: controllers contain no logic beyond mapping; `rules` and `routing` have no Spring dependencies (plain classes, constructor-injected `BusinessDateProvider` and `KnownIssueCatalog`), so they are unit-testable without a context.

### 3.3 Business date

`BusinessDateProvider` returns `app.business-date` (from `BUSINESS_DATE`, default `2026-07-01`). Every rule, the form validation (AC-06), the analytics agent and the `/config` endpoint read it from this one bean. The date used is saved on each evaluation (AC-48). `LocalDate.now()` is forbidden in production code (enforced by an ArchUnit-style test or a simple source scan test).

### 3.4 Order lookup and form checks (`cases`, `sampledata`)

- Order lookup returns: order id, order date, status, customer (id, name, country), items (product id, name, category, quantity), and customer history counts (earlier complaints and returns from `complaints`, plus earlier saved cases). Target: under 2 s (AC-08); the queries are indexed by primary key.
- Mismatch warnings (AC-10) are computed server-side on submission (authoritative) and client-side on load (display). Fields compared against the selected order item: category (exact), model (case-insensitive, trimmed), purchase date (order date). Each warning stores field, entered value, order value.
- When an order is loaded, the **order date** and the selected product's category and name are the rule inputs (AC-13, PRD 4.7). Without an order the form values are used.

### 3.5 Rules layer (`rules`)

Input: `RuleInput` (case type, reason category, purchase date source and value, order status or `NOT_GIVEN`/`NOT_FOUND`, product name, product card presence) + business date. Output: ordered list of `RuleResult` (`id`, Polish name, outcome `PASS`/`FAIL`/`NO_DATA`, Polish value text, `hard` flag, data used).

| Rule | Applies to | Computation | Value text example |
|---|---|---|---|
| `OG-1` | both | `completed` → PASS; `cancelled`/`pending` → FAIL (hard); not found → NO_DATA "nie znaleziono zamówienia"; not given → NO_DATA "nie podano numeru zamówienia" | "status: completed" |
| `ZW-1` | return | days = business date − purchase date (calendar days, purchase day = 0); PASS if days ≤ 14 (hard) | "15 dni" |
| `ZW-2` | return | from image description `signsOfUse` (NONE → PASS, MINOR → FAIL soft, MAJOR → FAIL soft) | "brak śladów użytkowania" |
| `ZW-3` | return | from image description `complete` and `originalPackagingVisible`; stylus for Nexon Tab S8 not required | "komplet, oryginalne pudełko" |
| `ZW-4` | return | days ≤ 14 and (`signsOfUse` = MINOR or not complete) → marks "partial refund candidate" | "drobne ślady użytkowania" |
| `RK-1` | complaint | warranty end = purchase date + 24 months via `plusMonths(24)` (Java clamps to month end, matching AC-15); PASS if business date ≤ warranty end (hard) | "do 2026-07-01" |
| `RK-2` | complaint | from image description `userCausedLikely` and Jev `user-caused damage`; displayed, not hard | "uszkodzenie mechaniczne: tak" |
| `RK-3`/`RK-4` | complaint | known-issue catalog lookup by product name + reason category; returns entries with label QUALIFYING (`RK-3`) or EXCLUDED (`RK-4`) and card quote | "Nexon X15: degradacja baterii (kwalifikuje się)" |
| `RK-5` | complaint | for batch-limited entries: purchase date within `[from, to]` (inclusive) | "zakup 2025-11-03, okno od 2025-10-01" |
| `RK-6` | complaint | no product card for product name → NO_DATA "brak karty produktu" | — |

Image-dependent rules (`ZW-2`, `ZW-3`, `ZW-4`, `RK-2`) are computed after image analysis; if image analysis failed they are NO_DATA.

`KnownIssueCatalog` loads `known-issues.yml` (the PRD 11.2 table as data: product name, entry id, Polish title, label, batch from/to, reason categories it applies to, card quote anchor). Product cards are loaded from `${SAMPLE_DATA_DIR}/kb/*.md` and matched by normalised product name (lower case, spaces → hyphens equals file name). Card quotes passed to the agent are copied from the card text, never generated.

### 3.6 Routing (`routing`)

A pure function `route(RoutingInput) → RoutingResult` implementing PRD 11.5 in exactly that order. Input: step failures, rule results, image usability, order presence, reason category, Jev judgments, thresholds, "accept for defect without card" flag, agent conflict (step 8, second call). Output: outcome (`READY_FOR_CONFIRMATION`, `REQUIRES_HUMAN`, `NEEDS_INFO`), proposed decision (`ACCEPTED`/`REJECTED`/`PARTIAL_REFUND`/null), Polish reason text, list of triggering items (rule IDs or judgment names) for the panel highlight.

Proposed decision source: hard-rule failure → `REJECTED`; otherwise Jev recommended decision. Partial refund is proposed only when `ZW-4` marks the candidate (AC-27); a Jev `partial refund` for any other case is replaced by REQUIRES_HUMAN with reason "częściowy zwrot poza warunkami ZW-4".

### 3.7 Pipeline (`pipeline`)

- `CasePipeline.run(caseId, mode)` with `mode` = `INITIAL`, `REEVALUATE`, `RETRY`. Runs on the virtual-thread executor; one active run per case (a second request returns 409).
- Steps and their persisted state: `IMAGE` → `RULES` → `JEV` → `ROUTING` → `PROPOSAL` → `ROUTING_FINAL`. The UI shows four of them (Analiza zdjęcia, Reguły, Jev, Propozycja decyzji).
- After each step the evaluation row is updated so finished steps survive failures (PRD 4.11).
- `RETRY` reuses saved outputs of completed steps and starts at the failed step. `REEVALUATE` reuses the image description, re-runs rules, Jev (with chat additions in the summary), routing and the agent, and creates evaluation #n+1 (earlier proposal messages stay, PRD 4.6).
- Progress is published to `ProgressHub`, keyed by case id, which fans out to any open `GET /events` emitters and keeps the last event so a late subscriber immediately receives the current step.
- Any exception or timeout in an AI step → status `REQUIRES_HUMAN`, `failedStep` set, a `failure` message saved with the Polish step name; no stack traces reach the client.
- Case-level budget: the run aborts after 120 s total; target is AC-35 (60 s for 95 %).

### 3.8 Decision commands (`cases`)

- `CONFIRM`: allowed only when status is `READY_FOR_CONFIRMATION` and the latest evaluation has a proposed decision; saves final = proposed, source `AI`.
- `DECIDE` (used for override and for human-routed cases): requires decision and comment trimmed length ≥ 10; source `HUMAN`.
- Both set status `DECIDED`, `decidedAt`; any further decision, re-evaluate or retry → 409. Chat stays available (AC-47).

### 3.9 Image handling (`image`)

- Accept `image/jpeg`, `image/png`, `image/webp` by **content sniffing** (magic bytes), not only the declared content type; reject others with 415 "Dozwolone formaty: JPG, PNG, WebP". Over 10 MB → 413 "Plik przekracza limit 10 MB" (handled via `MaxUploadSizeExceededException` mapping).
- Decode with ImageIO (+ TwelveMonkeys WebP plugin), apply EXIF orientation for JPEG if present, resize so the longest edge is **≤ 1536 px** (no upscaling), flatten alpha onto white, encode JPEG quality 0.85. The result must be ≤ 1.5 MB; if larger, re-encode at quality 0.75. This is the AC-21 limit.
- Save to `APP_DATA_DIR/images/{caseId}.jpg`. Undecodable images → 400 "Nie można odczytać pliku obrazu".

### 3.10 Streaming (`streaming`)

Two emitters, both on `SseEmitter`:

1. **Progress stream** (`GET /api/cases/{id}/events`): named SSE events `step` `{step, state}`, `done` `{status}`, `failed` `{step, message}`; heartbeat comment every 15 s; emitter timeout 180 s; completes after `done`/`failed`.
2. **UI message stream v1** (`POST …/chat`, Phase 2 `POST /api/analytics/chat`): response headers `Content-Type: text/event-stream`, `Cache-Control: no-cache`, `x-vercel-ai-ui-message-stream: v1`, `X-Accel-Buffering: no`. Each event is a single `data:` line with a JSON part, in this order: `start` (`messageId`), `text-start` (`id`), repeated `text-delta` (`id`, `delta`), `text-end`, optional `data-<name>` parts (Phase 2: `data-table`, `data-sql`), `finish`, then the literal `data: [DONE]`. Errors mid-stream emit an `error` part (`errorText` in Polish, no internals) then `finish` and `[DONE]`.

`UiMessageStreamWriter` is a small class with one method per part type; it is unit-tested against the exact byte output. On client disconnect (write `IOException`) it closes the upstream openai-java `StreamResponse` and does not call `completeWithError`. The assistant message is saved with the text produced so far plus the suffix "(przerwano)" if aborted.

---

## 4. Data Structures

### 4.1 Configuration (`AppProperties`, prefix `app`)

`business-date` (LocalDate), `sample-data-dir`, `data-dir`, `models.llm`, `models.image`, `models.jev`, `openrouter.base-url`, `openrouter.decisions-url`, `openrouter.api-key`, `ai.timeout` (Duration), `jev.thresholds.{known-issue-match, user-caused-damage, recommended-decision, next-step}` (0–1), `analytics.max-rows`, `analytics.timeout`, `analytics.db-password`. Startup fails fast if `openrouter.api-key` is blank in any profile except `test`.

### 4.2 Request DTOs

- `CaseForm` (JSON part `case`): `type` (COMPLAINT|RETURN, required), `orderId` (integer, optional), `productId` (integer, required when the order has ≥ 2 items), `category` (one of 7, required), `model` (1–120 chars, required), `purchaseDate` (ISO date, required, ≤ business date), `reasonCategory` (valid for type), `description` (≤ 2000 chars; required non-blank for COMPLAINT).
- `ChatRequest` (AI SDK transport body): `id` (chat id = case id), `messages` (array of UI messages). The server uses **only the text parts of the last user message**; the stored history is authoritative. Text is limited to 2000 characters.
- `DecisionRequest`: `action` (CONFIRM|DECIDE), `decision` (required for DECIDE), `comment` (required ≥ 10 chars for DECIDE).

### 4.3 Response DTOs

- `CaseDetail`: case fields; `orderSnapshot`; `warnings[]`; `imageUrl`; `latestEvaluation` {`sequence`, `steps[]` {name, state}, `failedStep`, `imageDescription`, `rules[]`, `jev[]` {name, value, probability, threshold, belowThreshold}, `routing` {outcome, reason, triggers[]}, `proposedDecision`, `conflict`}; `messages[]` in AI SDK `UIMessage` shape (`id`, `role`, `parts:[{type:'text', text}]`, plus `metadata` {kind, evaluationSequence, createdAt}) so the frontend can seed `Chat` directly; `decision` {final, source, comment, decidedAt} or null; `actions` {canConfirm, canDecide, canReevaluate, canRetry}.
- `CaseListItem`: `id`, `number`, `createdAt`, `type`, `productName`, `proposedDecision`, `finalDecision`, `status` (`AWAITING`/`DECIDED`), `decisionSource`.

---

## 5. Interface Contracts

| Endpoint | Input | Output | Errors |
|---|---|---|---|
| `GET /api/config` | — | `businessDate`, `categories[7]`, `reasonCategories` {COMPLAINT[6], RETURN[3]} with Polish labels, `maxImageMb` 10, `maxDescription` 2000 | — |
| `GET /api/orders/{orderId}` | path integer | order summary (§3.4) | 404 "Nie znaleziono zamówienia o tym numerze" |
| `POST /api/cases` | multipart `case` + `image` | 202 `{caseId, number}` | 400 field errors (Polish messages from PRD AC-03..AC-09), 413, 415 |
| `GET /api/cases/{id}/events` | — | SSE progress (§3.10) | 404 |
| `GET /api/cases` | `status=awaiting` optional | `CaseListItem[]`, newest first | — |
| `GET /api/cases/{id}` | — | `CaseDetail` | 404 |
| `GET /api/cases/{id}/image` | — | `image/jpeg` | 404 |
| `POST /api/cases/{id}/chat` | `ChatRequest` | UI message stream v1 | 404; 409 while a pipeline run is active; 400 empty text |
| `POST /api/cases/{id}/reevaluate` | — | 202 | 409 decided or running |
| `POST /api/cases/{id}/retry` | — | 202 | 409 if no failed step, decided or running |
| `POST /api/cases/{id}/decision` | `DecisionRequest` | 200 `CaseDetail` | 400 validation ("Komentarz musi mieć co najmniej 10 znaków"), 409 |

Error body: `ProblemDetail` with `type`, `title`, `status`, Polish `detail`, optional `errors[]`.

---

## 6. Technical Decisions

### D-BE-01 `SseEmitter` on virtual threads for both stream types
**Status:** Accepted
**Date:** 2026-12-03
**Context:** openai-java streaming is a blocking iterator; Spring MVC is the chosen stack.
**Decision:** Each stream gets an `SseEmitter`; a virtual thread iterates the SDK stream and sends parts. Heartbeats every 15 s detect disconnects.
**Rejected alternatives:**
- `StreamingResponseBody`: no SSE framing helpers.
- `Flux<ServerSentEvent>` (WebFlux): reactive stack not chosen.
**Consequences:** (+) Straightforward code. (-) The Servlet API gives no disconnect callback; detection relies on failed writes.
**Review trigger:** Frequent orphaned upstream streams observed in logs.

### D-BE-02 Pipeline is asynchronous (202 + progress SSE), first proposal is not token-streamed
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Submission needs a step-by-step progress indicator (AC-12) and up to 60 s of work; the proposal must also return a typed `conflict` flag for routing step 8.
**Decision:** `POST /cases` returns 202 after validation and save; the browser follows `/events`. The first proposal is generated with a structured output (label, Markdown, conflict), saved, then shown. Follow-up chat replies are token-streamed (AC-42 applies to them).
**Rejected alternatives:**
- One long multipart POST that streams: fragile with uploads, no reconnection.
- Streaming the proposal as text and parsing the conflict afterwards: routing would depend on prose.
**Consequences:** (+) Reloading the page during processing resumes progress. (-) The first message appears at once rather than token by token.
**Review trigger:** Users report the wait without visible text as a problem.

### D-BE-03 Server-authoritative chat history
**Status:** Accepted
**Date:** 2026-12-03
**Context:** `@ai-sdk/angular` sends the whole message list by default; a client could alter history.
**Decision:** The frontend sends only the last message (ADR-003); the backend ignores any other messages and rebuilds context from H2.
**Consequences:** (+) No history tampering, smaller requests. (-) Client and server message ids differ; the server returns its ids in `start`.
**Review trigger:** None.

### D-BE-04 Image limit 1536 px JPEG
**Status:** Accepted
**Date:** 2026-12-03
**Context:** AC-21 requires a size limit set in the ADR.
**Decision:** Longest edge ≤ 1536 px, JPEG ≤ 1.5 MB, sent as a base64 data URL.
**Consequences:** (+) Enough detail for cracks and packaging; bounded token cost. (-) Very small defects may be lost; the technician can override.
**Review trigger:** Evaluation shows image-dependent judgments failing on detail.

---

## 7. Diagrams

### Component / Class Diagram

```mermaid
classDiagram
    class CaseController
    class OrderController
    class ChatController
    class CasePipeline {
        +run(caseId, mode)
    }
    class RulesEngine {
        +evaluate(RuleInput, LocalDate) List~RuleResult~
    }
    class Router {
        +route(RoutingInput) RoutingResult
    }
    class BusinessDateProvider
    class KnownIssueCatalog
    class ProductCardRepository
    class ImageService {
        +validateAndStore(bytes) StoredImage
    }
    class ProgressHub
    class UiMessageStreamWriter
    class CaseRepository
    class ImageAnalyzer {<<interface>>}
    class JevClient {<<interface>>}
    class DecisionAgent {<<interface>>}
    class ChatAgent {<<interface>>}
    CaseController --> CasePipeline
    CaseController --> ImageService
    CaseController --> CaseRepository
    CaseController --> ProgressHub
    ChatController --> ChatAgent
    ChatController --> UiMessageStreamWriter
    ChatController --> CaseRepository
    CasePipeline --> ImageAnalyzer
    CasePipeline --> RulesEngine
    CasePipeline --> JevClient
    CasePipeline --> Router
    CasePipeline --> DecisionAgent
    CasePipeline --> CaseRepository
    CasePipeline --> ProgressHub
    RulesEngine --> BusinessDateProvider
    RulesEngine --> KnownIssueCatalog
    KnownIssueCatalog --> ProductCardRepository
```

### Case status state machine

```mermaid
stateDiagram-v2
    [*] --> PROCESSING: POST /cases
    PROCESSING --> READY_FOR_CONFIRMATION: routing ready
    PROCESSING --> REQUIRES_HUMAN: routing human / AI step failed
    PROCESSING --> NEEDS_INFO: routing needs info
    NEEDS_INFO --> PROCESSING: reevaluate
    REQUIRES_HUMAN --> PROCESSING: reevaluate / retry
    READY_FOR_CONFIRMATION --> PROCESSING: reevaluate
    READY_FOR_CONFIRMATION --> DECIDED: CONFIRM (AI) / DECIDE (HUMAN)
    REQUIRES_HUMAN --> DECIDED: DECIDE (HUMAN)
    NEEDS_INFO --> DECIDED: DECIDE (HUMAN)
    DECIDED --> [*]
```

### Sequence — re-evaluation after more information (PRD 4.6)

```mermaid
sequenceDiagram
    actor SA as Support agent
    participant UI as Angular
    participant API as CaseController
    participant PL as CasePipeline
    participant DB as H2
    SA->>UI: types customer info in chat (saved as user message)
    SA->>UI: Oceń ponownie
    UI->>API: POST /api/cases/{id}/reevaluate
    API->>DB: status PROCESSING, evaluation #n+1
    API-->>UI: 202
    UI->>API: GET /api/cases/{id}/events
    PL->>PL: reuse image description, rules, Jev (summary + chat additions), route, agent
    PL->>DB: save evaluation #n+1, new proposal message
    PL-->>UI: done {status}
    UI->>API: GET /api/cases/{id}
    UI-->>SA: new proposal appended, panel shows #n+1
```

---

## 8. Testing Strategy

### Test scenarios for this area

| Scenario | Type | Input | Expected output | Edge cases |
|---|---|---|---|---|
| Days since purchase | Unit | business 2026-07-01, purchase 2026-06-17 | 14, `ZW-1` PASS | purchase = business date → 0 days |
| Return day 15 | Unit | purchase 2026-06-16 | `ZW-1` FAIL hard, routing REJECTED READY | Jev says accept p=0.99 → still REJECTED |
| Warranty month 24/25 | Unit | purchase 2024-07-01 / 2024-06-30 | PASS / FAIL | 2024-02-29 + 24 months = 2026-02-28 |
| Business date change | Unit + Integration | `BUSINESS_DATE=2026-07-10` | `ZW-1` for purchase 2026-06-17 → 23 days FAIL | form date validation uses new date |
| Batch windows | Unit | X15 2025-09-30 / 2025-10-01; ANC 2024-10-31 / 2024-11-01 | outside/inside, inside/outside | X15 Creator battery → EXCLUDED |
| No product card | Unit | Velar Slim 17 is listed with "no serial defects"; unknown product name | entries empty / `RK-6` NO_DATA | accept proposal for defect → REQUIRES_HUMAN |
| Routing order | Unit (parameterised) | each PRD 11.5 step isolated and combined | expected outcome and triggers | conflict flag only applied at step 8 |
| Forced human categories | Unit | damaged in transport; wrong item delivered | REQUIRES_HUMAN | with all judgments above threshold |
| Form validation messages | Integration (MockMvc) | each invalid field of AC-03..AC-09 | 400 with exact Polish message | whitespace-only description |
| Image validation | Integration | GIF renamed to `.jpg`; 10.5 MB PNG; valid WebP | 415; 413; 202 and stored JPEG ≤ 1536 px | portrait EXIF JPEG keeps orientation |
| Pipeline happy path | Integration (WireMock) | captured responses for image, Jev, agent | status READY, evaluation saved, message saved, events `step`×4 then `done` | late subscriber gets last state |
| Pipeline failure + retry | Integration (WireMock) | Jev stub 500 then 200 | REQUIRES_HUMAN + failedStep JEV; retry → READY; image step not called twice | timeout via WireMock fixed delay > `AI_TIMEOUT_SECONDS` |
| UI message stream bytes | Unit | writer with "Dzień dobry" in 2 deltas | exact `data:` lines, header present, ends with `[DONE]` | error part mid-stream |
| Chat ignores client history | Integration | request with forged assistant message + new user message | only new user text stored and sent upstream | empty text → 400 |
| Decisions | Integration | CONFIRM on READY; CONFIRM on REQUIRES_HUMAN; DECIDE 9-char comment; second decision | 200 AI; 409; 400; 409 | re-evaluate after decided → 409 |
| No `LocalDate.now()` | Unit | scan `src/main/java` | no occurrences | — |

### Technical acceptance criteria

- TAC-001-01: `.\mvnw.cmd verify` passes on Windows PowerShell with Java 25 and no global Maven installed.
- TAC-001-02: `GET /actuator/health` returns `UP` within 20 s of `.\mvnw.cmd spring-boot:run` on the course VM.
- TAC-001-03: For the PRD 4.1 stub scenario the progress stream emits steps in order IMAGE, RULES, JEV, PROPOSAL and then `done` with `READY_FOR_CONFIRMATION`.
- TAC-001-04: The chat endpoint response carries `x-vercel-ai-ui-message-stream: v1` and its body parses with the `ai` package's stream parser (verified once in a frontend test against a captured backend response).
- TAC-001-05: A closed client connection during a chat stream causes the upstream request to be cancelled within one heartbeat interval (logged).
- TAC-001-06: No response body or log line contains the value of `OPENROUTER_API_KEY` (test with a sentinel key).
