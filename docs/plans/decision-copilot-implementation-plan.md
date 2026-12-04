# Implementation Plan — Hardware Service Decision Copilot

**Date:** 2026-12-04
**Sources:** [PRD](../PRD.md), [ADR-000](../ADR/000-main-architecture.md), [ADR-001](../ADR/001-backend-spring-boot.md), [ADR-002](../ADR/002-llm-integration.md), [ADR-003](../ADR/003-frontend-angular.md), [ADR-004](../ADR/004-persistence-and-analytics.md)
**Branch:** `app-implementation`

The plan orders the work so every milestone ends in a working, tested, committed state. Behaviour comes from the PRD (AC-xx); technical choices come from the ADRs and are not restated here. TDD applies to every milestone (`AGENTS.md`): test first, watch it fail, implement, verify.

---

## Ground rules

- Backend commands from `app/backend`: `.\mvnw.cmd verify` (no network), `.\mvnw.cmd spring-boot:run`, `.\mvnw.cmd -Peval verify` (real models).
- Frontend commands from `app/frontend`: `npm test`, `npm run build`, `npm start`, `npm run e2e`.
- Secrets: `OPENROUTER_API_KEY` from the environment or the git-ignored root `.env`; never in code, stubs or logs.
- One commit per milestone (or smaller), `Area: summary`, named paths only.
- `LocalDate.now()` is banned in production code; all dates come from `BusinessDateProvider`.
- Sample data under `course-materials/exercise-data/` is read-only input.

---

## M0 — Scaffolding and spikes

| # | Task | Done when |
|---|---|---|
| 0.1 | Generate `app/backend` with Spring Initializr (ADR-001 §3.1), add openai-java, TwelveMonkeys WebP, WireMock (test), JSqlParser; `eval` profile excluding/including the `eval` tag | `.\mvnw.cmd verify` green on an empty context test |
| 0.2 | `application.yml` per ADR-001 §3.1 + `AppProperties` (ADR-001 §4.1); fail fast on blank key outside `test` | context test with `test` profile passes |
| 0.3 | Extend `.env.example` with every ADR-000 §7 variable; ignore `app/backend/data/` | diff reviewed |
| 0.4 | Spike S-1: openai-java Responses vs OpenRouter with `LLM_MODEL` — image input, structured output, function tool, streaming. Report `docs/spikes/S-1-openrouter-responses.md`; save sanitized captures under `src/test/resources/openrouter/` with `.meta.md` | each use case parsed or fallback (D-LLM-02) recorded |
| 0.5 | Spike S-2: Jev Decisions API — four `choice` answers and probability source. Report `docs/spikes/S-2-jev-decisions.md` + capture | confidence source decided (native or `*_confidence` score questions) |
| 0.6 | Generate `app/frontend` (ADR-003 §3.1): Angular 22, Material, `@ai-sdk/angular`, `ai`, `ngx-markdown`, date-fns adapter, Playwright; proxy config; nested `app/frontend/CLAUDE.md` from `--ai-config` | `npm test` and `npm run build` green |

## M1 — Persistence and sample data (ADR-004)

| # | Task | Done when |
|---|---|---|
| 1.1 | Flyway `V1__sample_schema.sql`, `V2__sample_import.sql` (`CSVREAD` with `sampleDataDir` placeholder), `V3__case_schema.sql`, `V4__sample_indexes.sql` | integration test asserts 60 / 800 / 5042 / 6880 / 435 rows |
| 1.2 | `SampleDataRepository` (read-only): order snapshot, customer history, products | repository tests on the import |
| 1.3 | `ProductCardRepository` (kb/*.md) + `known-issues.yml` + `KnownIssueCatalog` (PRD 11.2 table) | card/catalog unit tests, every product in the table resolved |
| 1.4 | `CaseRepository` for `cases`, `case_evaluations`, `case_messages` (JSON columns) | save/load round trip test; TAC-06 via restart test |
| 1.5 | Source-scan test: no writes to sample tables outside migrations (TAC-004-02); no `LocalDate.now()` | tests green |

## M2 — Rules layer and routing (pure Java)

| # | Task | Done when |
|---|---|---|
| 2.1 | `BusinessDateProvider`, date maths (days since purchase, warranty end via `plusMonths(24)`) | AC-14, AC-15, 2024-02-29 edge, AC-20 tests |
| 2.2 | `RulesEngine`: `OG-1`, `ZW-1..4`, `RK-1..6` with Polish names/value texts, hard flags, `NO_DATA` cases | TAC-03: pass + fail test per rule ID |
| 2.3 | `Router.route` implementing PRD 11.5 steps 1–8 in order, triggers, partial-refund guard (ADR-001 §3.6) | parameterised test per step, combinations, forced-human categories, AC-29 |

## M3 — AI adapters (ADR-002)

| # | Task | Done when |
|---|---|---|
| 3.1 | `ai.port` interfaces + records (`ImageDescription`, `JevJudgments`, `Proposal`, `ChatTurnResult`) | compile |
| 3.2 | Client beans: `OpenAIClient` (OpenRouter base URL, headers, timeout, retries), Jev `RestClient` | config unit test; no `store`/`previous_response_id` (TAC-002-03) |
| 3.3 | Polish policies `policies/returns-policy.md`, `complaints-policy.md`; prompts `image-*.md`, `agent-*.md`, `analytics.md`; `PromptRepository` | prompts load test |
| 3.4 | `ResponsesImageAnalyzer` (structured output, `require_parameters`) | WireMock test from S-1 capture, unusable-photo variant |
| 3.5 | `DecisionsJevClient` + case summary builder with delimited untrusted blocks | WireMock test from S-2 capture; refusal and 429→200 retry |
| 3.6 | `ResponsesDecisionAgent` + `ProposalValidator` + one regeneration | validator unit tests (label, citations, numbers, notice, emoji); regeneration WireMock scenario |
| 3.7 | `agent.tools` (`get_order`, `get_customer_history`, `search_product_cards`) + `ResponsesChatAgent` streaming tool loop (max 4 rounds) | tool-loop WireMock test from captured SSE |

## M4 — Pipeline, image handling, REST/SSE API (ADR-001)

| # | Task | Done when |
|---|---|---|
| 4.1 | `ImageService`: magic-byte sniffing, WebP, EXIF orientation, resize ≤ 1536 px, JPEG ≤ 1.5 MB, store on disk | image tests incl. GIF-as-jpg 415, > 10 MB 413 |
| 4.2 | `ProgressHub` + progress `SseEmitter`; `UiMessageStreamWriter` (byte-exact tests) | stream unit tests |
| 4.3 | `CasePipeline` (INITIAL / REEVALUATE / RETRY), per-step persistence, failure handling, 120 s budget, one run per case | WireMock integration: happy path events order (TAC-001-03), Jev 500 → retry |
| 4.4 | Controllers: `/config`, `/orders/{id}`, `POST /cases` (validation messages AC-03..AC-09, mismatch warnings AC-10), `/cases`, `/cases/{id}`, `/image`, `/events`, `/chat`, `/reevaluate`, `/retry`, `/decision`; `ProblemDetail` mapping | MockMvc tests per endpoint and error |
| 4.5 | Decision commands CONFIRM / DECIDE (AC-44..47) | 200 / 409 / 400 tests |
| 4.6 | Startup check: `spring-boot:run`, `/actuator/health` UP, Flyway log; one real case via curl with a synthetic image | evidence recorded |

## M5 — Frontend (ADR-003)

| # | Task | Done when |
|---|---|---|
| 5.1 | Theme (maroon M3, Poppins, pill buttons), top bar with logo and business date, routes, `labels.ts`, locale `pl` | build + shell test |
| 5.2 | API services, `CaseProgressService` (EventSource), TS interfaces | service tests |
| 5.3 | Case form: fields, per-type reasons, order lookup + prefill + product picker + warnings, image drop zone, validation messages, progress step list, navigation | Vitest form tests (ADR-003 §8) |
| 5.4 | Case detail: chat (`@ai-sdk/angular` `Chat`, last-message transport, markdown, stop, errors), decision panel tables, action bar per status, failure state, re-evaluate/retry with progress | component tests; captured-stream protocol test (TAC-001-04) |
| 5.5 | Case list with "Oczekuje na decyzję" filter and empty state | component test |
| 5.6 | Manual QA with Playwright CLI: flows 4.1, 4.3, 4.5, 4.12, 4.13; screenshots vs `assets/homepage.png`; TAC-05 streaming through proxy (spike S-3) | screenshots + notes in the task summary |

## M6 — Evaluation set (AC-52..55)

| # | Task | Done when |
|---|---|---|
| 6.1 | `eval/cases.jsonl` ≥ 30 policy-labelled cases covering every AC-53 tag; synthetic images in `eval/images/` | tag-coverage unit test (TAC-002-05) |
| 6.2 | `EvaluationIT` (tag `eval`) + offline threshold sweep + reports `eval/reports/<ts>.md/.json` | `-Peval verify` produces a report (TAC-07) |
| 6.3 | Copy chosen thresholds into `application.yml`; record in report | AC-55 |

## M7 — Phase 2: analytics chat (ADR-004 §3.4, ADR-002 §3.6a)

| # | Task | Done when |
|---|---|---|
| 7.1 | `V5__analytics_user.sql` (`v_cases`, `ANALYST`, grants); analytics `DataSource` read-only | write attempt fails (AC-59, TAC-004-04) |
| 7.2 | `SqlGuard` (JSqlParser), `ReadOnlySqlExecutor` (timeout, max rows + truncation), fail-closed `QueryAuditLog` | guard/executor/audit tests (ADR-004 §8) |
| 7.3 | `ResponsesAnalyticsAgent` with `run_sql`, attempt counter (≤ 3), `data-table`/`data-sql` parts, "pokaż SQL" from stored SQL; `POST /api/analytics/chat` | retry-limit unit test, stream test |
| 7.4 | Frontend `/analityka`: chat, table parts, **Pokaż SQL**, 3 example questions | component test + manual QA |

## M8 — Phase 3: override statistics (ADR-004 §3.5)

| # | Task | Done when |
|---|---|---|
| 8.1 | `GET /api/stats/overrides?from&to` grouped by type, reason, product | integration test: AI confirm / human same / human different → 1 override |
| 8.2 | Frontend `/statystyki`: period selector, four tables | component test + manual QA |

## M9 — End-to-end and wrap-up

| # | Task | Done when |
|---|---|---|
| 9.1 | Playwright E2E against the real stack: 4.1, 4.3, 4.5, 4.11, 4.12, 4.13 (TAC-08), streaming growth check (TAC-003-04), Polish text scan (TAC-003-05) | `npm run e2e` green |
| 9.2 | Update `app/README.md` with start/test commands; record open questions (OQ-1, OQ-2, thresholds, AC-35 latency) | docs diff reviewed |

---

## Dependencies and parallelism

- M0 → M1 → M2 → M3 → M4 is the backend critical path. M2 needs only M0.
- M5 can start after M4.4 contracts exist (DTOs fixed); frontend and backend own disjoint folders, so they can run in parallel agents.
- M6 needs M4.3. M7 and M8 need M1 and M4; M7.4/M8.2 need M5.1.

## Risks

| Risk | Mitigation |
|---|---|
| OpenRouter Responses or the chosen model rejects image input / json_schema (S-1) | Per-adapter Chat Completions fallback (D-LLM-02); `IMAGE_MODEL` override |
| Jev returns no confidence (S-2) | `*_confidence` score questions; otherwise PRD change request |
| SSE buffered by the Angular dev proxy (S-3) | CORS for 4200 in `dev` profile, absolute API URL for chat |
| Library versions in ADRs not yet on Maven Central/npm | Verify while generating; record the pinned version in the build file |
| AC-35 latency | Measure P95 in the eval report; tune model / reasoning effort |
