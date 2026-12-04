# ADR-003: Frontend — Angular, Angular Material and Streaming Chat

**Date:** 2026-12-03
**Status:** Accepted
**Relates to:** [`000-main-architecture.md`](000-main-architecture.md)

---

## 1. Scope

Covers `app/frontend`: project initialisation, Angular Material theme with the brand from `docs/design-guidelines.md`, routes and feature components (form, case chat with decision panel, case list, Phase 2 analytics chat, Phase 3 statistics), the chat client and streaming, the progress stream, the dev proxy to Spring Boot, Polish locale, and frontend tests.

Not covered: backend stream format ([ADR-001 §3.10](001-backend-spring-boot.md#310-streaming-streaming)); model behaviour ([ADR-002](002-llm-integration.md)).

The frontend never talks to OpenRouter or the OpenAI Java SDK directly. It talks only to `/api` on Spring Boot, which owns the SDK and the API key.

---

## 2. Technology Documentation References

| Library | Context7 ID or official docs | Used for |
|---|---|---|
| Angular 22.3 / CLI 22.3 | `/angular/angular-cli`, `/websites/angular_dev`; https://angular.dev/tools/cli/serve | Project, routing, signals, `HttpClient`, dev proxy |
| Angular Material 22.3 | `/angular/material2-docs-content`; https://material.angular.dev/guide/getting-started, https://material.angular.dev/guide/theming | Components, M3 theme, datepicker |
| `@angular/material-date-fns-adapter` + `date-fns` | https://material.angular.dev/components/datepicker/overview | Polish date parsing `dd.MM.yyyy` |
| `@ai-sdk/angular` 3.0.x, `ai` | `/websites/ai-sdk_dev`; https://ai-sdk.dev/docs/getting-started/angular, https://ai-sdk.dev/docs/ai-sdk-ui/transport, https://ai-sdk.dev/docs/ai-sdk-ui/stream-protocol | `Chat` state, `DefaultChatTransport`, UI message stream |
| `ngx-markdown` 22.1.x + `marked` | `/jfcere/ngx-markdown` | Markdown rendering of agent messages |
| Playwright 1.65.x | https://playwright.dev/docs/intro | E2E |
| Do **not** use | `/websites/material_angular_dev` | Covers Material v13–15 only |

---

## 3. Component Design

### 3.1 Project initialisation (exact procedure)

Run from `app/` in PowerShell (Node 24 is installed; npm is the package manager):

```powershell
npx @angular/cli@22.3.0 new frontend --style=scss --routing --ssr=false --zoneless --package-manager=npm --ai-config=claude-code --skip-git
```

```powershell
cd frontend; npx ng add @angular/material
```

```powershell
npm install @ai-sdk/angular ai ngx-markdown marked @angular/material-date-fns-adapter date-fns
```

```powershell
npm init playwright@latest -- --quiet --browser=chromium --lang=ts
```

Notes on the CLI 22 defaults (verified from `ng new --help`): standalone components by default; Vitest is the default unit-test runner (Karma is deprecated); new file naming (`app.ts`, not `app.component.ts`); zoneless change detection. `--ai-config=claude-code` generates Claude Code guidance for Angular; keep it next to the project (nested `app/frontend/CLAUDE.md`), not in the root instruction files.

`ng add @angular/material` installs Material and CDK, sets up a theme file, adds Roboto and Material Symbols links in `index.html` and global body styles. Replace the Roboto link with Poppins (brand font, §3.3). No `provideAnimations` is required for current Material; add it only if a component's docs ask for it.

After setup:

- `src/proxy.conf.json`: `/api/**` → `http://localhost:8080`, `secure: false`; referenced in `angular.json` `serve.options.proxyConfig`.
- Scripts: `npm start` (`ng serve`, port 4200), `npm test` (Vitest), `npm run build`, `npm run e2e` (Playwright).
- Playwright `webServer`: start backend (`.\mvnw.cmd spring-boot:run` in `../backend`, URL `http://localhost:8080/actuator/health`) and frontend (`npm start`, URL `http://localhost:4200`), both with `reuseExistingServer: true`.

### 3.2 Application structure

```
src/app/
  app.ts, app.routes.ts, app.config.ts    providers: router, HttpClient (fetch), locale pl, date adapter, markdown
  core/
    api/        config.service, orders.service, cases.service (HttpClient)
    progress/   case-progress.service (EventSource → signal)
    chat/       case-chat.factory (creates @ai-sdk/angular Chat per case)
    i18n/       labels.ts (Polish labels for enums and reason categories)
  layout/       top-bar (nav: Nowa sprawa, Sprawy, [Analityka], [Statystyki decyzji]; "Data systemu: …")
  features/
    case-form/       new case form + order summary + progress overlay
    case-detail/     chat column, decision panel, action bar, failure state
    case-list/       table + "Oczekuje na decyzję" filter
    analytics/       Phase 2 chat with table and SQL parts
    stats/           Phase 3 tables
  shared/       message-bubble, status-badge, probability-cell, rule-result-icon
```

Routes: `/` → redirect `/sprawy/nowa`; `/sprawy/nowa`; `/sprawy`; `/sprawy/:id`; `/analityka` (P2); `/statystyki` (P3). Feature routes are lazy-loaded.

State: Angular signals inside each feature; no global store library. Server data is fetched per screen; `CaseDetail` is re-fetched after `done`, decision and re-evaluation.

### 3.3 Theme and brand (Material 3)

- Generate palettes from `brand.primary` `#800000` with `ng generate @angular/material:theme-color` (primary `#800000`, tertiary `#EDC82B`) and apply them with `mat.theme` (light, density 0, typography Poppins).
- Override system tokens to match `docs/design-guidelines.md`: surface `#FFFFFF`, surface-container `#F5F5F5`, outline-variant `#E6E6E6`, error `#C23B3B`.
- Buttons: filled primary buttons use maroon with white 16 px/700 text, pill radius 50 px, padding `16px 30px` (component token overrides, no `::ng-deep`).
- Cards: radius 16 px; badges radius 8 px; status colours: ready = success `#2E7D32`/`#E8F5E9`, human = warning `#F57F17`/`#FFF8E1`, needs info = info `#006EE9` tint, decided = neutral grey.
- Top bar: full-width maroon strip, white bold text, logo `assets/logo.svg` copied to `public/`.
- Below-threshold judgments and failed rules are marked with colour **and** an icon + text (not colour only).

### 3.4 Case form (`features/case-form`)

- Reactive typed `FormGroup` with Material `mat-button-toggle-group` (Reklamacja/Zwrot), `mat-form-field` + `matInput` (order number, model), `mat-select` (product picker, category, reason category), `mat-datepicker` (purchase date, `max` = business date), `textarea` with `matInput` and `mat-hint` counter `n / 2000`, `maxlength` 2000 (AC-07).
- Image upload: a CDK-free drop zone component (native drag-and-drop + hidden file input), client-side checks for type and 10 MB with the PRD messages, thumbnail preview via object URL, **Usuń** button.
- Order lookup on blur: `GET /api/orders/{id}`; shows order summary card; single-item order fills empty fields; multi-item order shows the required product picker; warnings computed client-side and shown under each field as `mat-hint`/warning style (AC-10).
- Reason categories come from `/api/config`; switching type clears an invalid reason (AC-02).
- Submit (**Oceń sprawę**): `FormData` with `case` JSON blob and `image`; on 202 open `EventSource('/api/cases/{id}/events')`; show a `mat-stepper`-like vertical step list (Analiza zdjęcia → Reguły → Jev → Propozycja decyzji) with the current step marked; form disabled and submit disabled (AC-12). On `done` or `failed` navigate to `/sprawy/{id}`.
- Server 400 field errors are mapped back onto controls.

### 3.5 Case detail (`features/case-detail`)

- Layout: CSS grid, chat left (≈ 2/3), panel right (≈ 1/3); below 1024 px the panel moves above the chat inside a `mat-expansion-panel` (PRD 9.2).
- Header: number, type, product, status badge.
- **Chat:** one `Chat` instance from `@ai-sdk/angular` per case, created by `CaseChatFactory` with:
  - `id` = case id; initial `messages` = `CaseDetail.messages` (already in UIMessage shape).
  - `transport` = `DefaultChatTransport` with `api: /api/cases/{id}/chat` and `prepareSendMessagesRequest` returning a body with only `id` and the **last** message (ADR-001 D-BE-03).
  - Messages rendered with `ngx-markdown` (`<markdown [data]>`) inside Material-styled bubbles; assistant proposal messages show a small "Propozycja #n" caption from metadata; failure messages use the warning style.
  - Typing indicator while `status` is `submitted` or `streaming`; **Zatrzymaj** button calls `stop()`; `error` shows a Polish snackbar and keeps the input text.
  - Input: `textarea` (Enter sends, Shift+Enter newline), send button; **Oceń ponownie** next to it (disabled when `actions.canReevaluate` is false or chat is streaming).
- **Decision panel:** `mat-table`s for Reguły (ID, reguła, wynik, wartość) and Jev (ocena, wartość, prawdopodobieństwo %, próg); Trasowanie (outcome + reason, highlighted triggers); Ostrzeżenia; Opis zdjęcia collapsed with thumbnail (`/api/cases/{id}/image`). Placeholders while a step is running.
- **Action bar:** per `actions`: ready → **Zatwierdź decyzję** (primary) + **Zmień decyzję** (opens inline decision form); human/needs-info → decision `mat-radio-group` + comment (min 10) + **Zapisz decyzję**; decided → read-only summary (decision, source AI/człowiek, comment, date). Failure → **Spróbuj ponownie** + manual decision.
- Re-evaluate and retry: POST, then reuse `CaseProgressService` to show progress in the panel, then re-fetch the case and replace `Chat.messages` with the server list.

### 3.6 Case list (`features/case-list`)

`mat-table` with columns from PRD 9.3, `mat-slide-toggle` "Oczekuje na decyzję" bound to the `status=awaiting` query parameter, row click navigates, empty state "Brak zapisanych spraw" with link. Dates formatted with the `pl` locale.

### 3.7 Analytics chat (Phase 2) and statistics (Phase 3)

- Analytics uses the same `Chat` class with `api: /api/analytics/chat`, a client-generated session id, and renders `data-table` parts as `mat-table` and `data-sql` parts behind a **Pokaż SQL** expansion. Empty state shows 3 clickable example questions.
- Statistics: period selector (`mat-date-range-input`) and four `mat-table`s from `GET /api/stats/overrides`.

### 3.8 Locale

`LOCALE_ID` = `pl`, `registerLocaleData(localePl)`, `provideDateFnsAdapter()` with `MAT_DATE_LOCALE` = the `pl` locale object from `date-fns/locale` and display/parse format `dd.MM.yyyy`. All UI text is Polish and lives in `core/i18n/labels.ts` (no i18n framework; Polish only per PRD).

---

## 4. Data Structures

TypeScript interfaces mirror ADR-001 §4 DTOs: `AppConfig`, `OrderSummary`, `CaseFormValue`, `CaseDetail`, `Evaluation`, `RuleResult`, `Judgment`, `Routing`, `CaseListItem`, `DecisionRequest`, `ProgressEvent` (`step` | `done` | `failed`). Chat messages use the `UIMessage` type from `ai` with a typed `metadata` (`kind`, `evaluationSequence`, `createdAt`) and, for analytics, typed data parts `table` (`columns[]`, `rows[][]`, `truncated`) and `sql` (`text`).

---

## 5. Interface Contracts

Consumed endpoints: all in ADR-001 §5 and ADR-000 §6. Contract tests: one frontend test feeds a **captured backend chat response** (saved from a real local run) through the `ai` package's parser to prove protocol compatibility (TAC-001-04).

---

## 6. Technical Decisions

### D-FE-01 `@ai-sdk/angular` for chat state, Angular Material for rendering
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Angular Material has no chat component. The team asked for a ready-to-use chat UI and streaming client compatible with Material.
**Decision:** Use `@ai-sdk/angular` (`Chat`, `DefaultChatTransport`, Apache-2.0, active, peer Angular ≥ 16) for messages, sending, streaming, status, stop and errors; build the visual chat from Material primitives (`mat-card`, `mat-form-field`, buttons, progress) and `ngx-markdown`.
**Rejected alternatives:**
- Kendo UI Conversational UI: maintained and supports Angular 22, but commercial licence and a different design system.
- Nebular `nb-chat`: peer dependency Angular `^21` only; last release 2026-01.
- PrimeNG: no dedicated chat component found; licence needs checking.
- `ngx-chat`: abandoned since 2022.
- Own SSE parser over `fetch` or `@microsoft/fetch-event-source`: workable but re-implements status/stop/error handling; `fetch-event-source` has seen no real development in years.
**Consequences:**
- (+) Mature streaming state with minimal code; the same client serves Phase 2 analytics with typed data parts.
- (-) The protocol is defined by the AI SDK; the backend must follow its v1 stream format.
**Review trigger:** `@ai-sdk/angular` drops Angular 22 support or the protocol moves to v2.

### D-FE-02 `EventSource` for pipeline progress
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Progress is a server-to-client stream after a POST that already returned 202.
**Decision:** Native `EventSource` on `GET /api/cases/{id}/events` wrapped in a service that exposes a signal and closes on `done`/`failed`.
**Rejected alternatives:** Polling `GET /cases/{id}` every second: more requests, slower feedback.
**Consequences:** (+) Built-in reconnection. (-) GET only (sufficient here).
**Review trigger:** None.

### D-FE-03 Dev proxy, same-origin `/api`
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Avoid CORS and keep the API key server-side.
**Decision:** `ng serve` proxy for `/api/**`; the browser only sees `localhost:4200`.
**Consequences:** (+) No CORS configuration. (-) SSE buffering through the proxy must be verified (spike S-3); fallback is CORS for 4200 in the backend `dev` profile and an absolute API URL.
**Review trigger:** S-3 fails.

### D-FE-04 date-fns adapter for the datepicker
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Polish users type dates as `dd.MM.yyyy`; the native adapter parses typed input poorly.
**Decision:** `@angular/material-date-fns-adapter` with the `pl` locale.
**Consequences:** (+) Reliable parsing and Polish names. (-) One extra dependency.
**Review trigger:** None.

---

## 7. Diagrams

### Component diagram

```mermaid
flowchart TD
    APP[App shell + top bar] --> R{Router}
    R --> FORM[CaseFormPage]
    R --> DETAIL[CaseDetailPage]
    R --> LIST[CaseListPage]
    R --> AN[AnalyticsPage P2]
    R --> ST[StatsPage P3]
    FORM --> CFG[ConfigService]
    FORM --> ORD[OrdersService]
    FORM --> CS[CasesService]
    FORM --> PROG[CaseProgressService<br/>EventSource]
    DETAIL --> CS
    DETAIL --> PROG
    DETAIL --> CHF[CaseChatFactory]
    CHF --> CHAT["@ai-sdk/angular Chat<br/>DefaultChatTransport"]
    DETAIL --> PANEL[DecisionPanel]
    DETAIL --> BAR[ActionBar]
    DETAIL --> MSG[MessageBubble + ngx-markdown]
    AN --> CHAT
    LIST --> CS
    CS & ORD & CFG -->|HttpClient /api| PROXY[ng serve proxy → :8080]
    CHAT -->|fetch POST SSE /api| PROXY
    PROG -->|EventSource /api| PROXY
```

### Sequence — streamed chat message in the browser

```mermaid
sequenceDiagram
    actor U as User
    participant V as CaseDetailPage
    participant C as Chat (@ai-sdk/angular)
    participant P as ng serve proxy
    participant B as Spring Boot
    U->>V: types question, Enter
    V->>C: sendMessage({text})
    C->>P: POST /api/cases/{id}/chat {id, messages:[last]}
    P->>B: forward
    B-->>C: SSE start, text-start
    C-->>V: status=streaming, messages signal updated
    loop each text-delta
        B-->>C: data: {"type":"text-delta","delta":"…"}
        C-->>V: last message text grows → markdown re-render
    end
    B-->>C: finish, [DONE]
    C-->>V: status=ready
    U->>V: (optional) Zatrzymaj during streaming
    V->>C: stop() → fetch aborted → backend closes upstream
```

---

## 8. Testing Strategy

### Test scenarios for this area

| Scenario | Type | Input | Expected output | Edge cases |
|---|---|---|---|---|
| Reason categories per type | Unit (Vitest) | switch Reklamacja → Zwrot with "battery issue" selected | reason cleared, Zwrot list of 3 | — |
| Description required | Unit | complaint, "   " | "Opis jest wymagany dla reklamacji", no request | return with empty description submits |
| Image checks | Unit | GIF; 10.1 MB PNG | PRD messages, no request | drop two files → only first kept |
| Purchase date max | Unit | date after business date | "Data zakupu nie może być późniejsza niż data bieżąca systemu" | typed `31.02.2026` → invalid |
| Order prefill and warnings | Unit (`HttpTestingController`) | single-item order; multi-item order; mismatching model | fields filled; picker required; warning text with order value | model differs only by case → no warning |
| Progress | Unit | fake EventSource emits step×4, done | step list advances, navigation to detail | `failed` → navigation with failure state |
| Panel rendering | Unit | evaluation with one judgment below threshold | row marked with icon + text, probability as `%` | missing Jev (failed step) → placeholders |
| Action bar by status | Unit | each status and `actions` flags | correct buttons, comment validation 10 chars | decided → no buttons |
| Chat protocol | Unit | captured backend SSE body fed to `Chat` with a mock fetch | assistant message text equals concatenated deltas | `error` part → error state, input kept |
| Flow 4.1 / 4.3 / 4.5 / 4.12 / 4.13 | E2E (Playwright, real stack) | synthetic orders from sample data, eval images | as PRD | streaming visible incrementally (check text length grows over time) |
| Brand | Manual QA | screenshots of form, detail, list | match `assets/homepage.png` colours, Poppins, pill buttons, maroon top bar | narrow window layout |

### Technical acceptance criteria

- TAC-003-01: `npm run build` produces no errors and no new warnings; initial bundle budget from the CLI defaults is not exceeded.
- TAC-003-02: `npm test` (Vitest) passes; every component in `features/` has at least one test.
- TAC-003-03: No file in `src/` references OpenRouter, an API key or `openai`; the browser network log shows only `localhost:4200` requests.
- TAC-003-04: With the real stack, a chat reply of ≥ 200 characters shows at least three intermediate text lengths before `finish` (Playwright polling every 100 ms).
- TAC-003-05: All visible UI strings are Polish (Playwright text scan for a list of English UI words such as "Submit", "Cancel", "Loading").
- TAC-003-06: Keyboard-only use: the form can be filled and submitted, and the decision can be confirmed, without a mouse.
