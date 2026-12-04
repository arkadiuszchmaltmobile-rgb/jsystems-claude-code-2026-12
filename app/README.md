# Hardware Service Decision Copilot

Local proof of concept from `../docs/PRD.md` and `../docs/ADR/`. A support agent registers a complaint or return with a device photo. The system checks rules, asks Jev for typed judgments, routes the case and drafts a Polish proposal that a human confirms or overrides. Phase 2 is an analytics chat; Phase 3 is override statistics.

| Part | Folder | Stack |
|---|---|---|
| Backend | `backend/` | Java 25, Spring Boot 4.2, H2 file database with Flyway, OpenRouter (Responses API and Jev Decisions API) |
| Frontend | `frontend/` | Angular 22 with Angular Material, `@ai-sdk/angular` |
| Evaluation set | `../eval/` | 33 cases, reports in `../eval/reports/` |

## Prerequisites

- JDK 25 and Node.js with npm. The Maven wrapper is included.
- `../.env` with `OPENROUTER_API_KEY`. See `../.env.example` for the optional settings, such as `BUSINESS_DATE` (default `2026-07-01`) and the Jev thresholds. The key stays on the server.
- Sample data in `../course-materials/exercise-data`. It is imported once on the first start into `backend/data/`.

## Start

Run these in PowerShell, in two terminals:

```powershell
cd app/backend; .\mvnw.cmd spring-boot:run
```

```powershell
cd app/frontend; npm install; npm start
```

Open http://localhost:4200. The dev server sends `/api` to http://localhost:8080. Backend health: http://localhost:8080/actuator/health.

## Tests

| Command (folder) | What runs |
|---|---|
| `.\mvnw.cmd test` (`backend`) | Unit tests |
| `.\mvnw.cmd verify` (`backend`) | Unit and integration tests on H2. Only the external LLM API is replaced, using captured responses. |
| `.\mvnw.cmd -Peval verify` (`backend`) | Evaluation set against the real models. Writes `../eval/reports/<yyyyMMdd-HHmm>.md` and `.json`. Costs API credits. |
| `npm test` (`frontend`) | Component and service tests (Vitest) |
| `npm run e2e` (`frontend`) | Playwright E2E on the real stack (see below). Costs API credits. |

`npm run e2e` runs in two parts:

1. `e2e:main` covers PRD flows 4.1, 4.3, 4.5, 4.12 and 4.13, plus streaming growth (TAC-003-04) and the Polish text scan (TAC-003-05). It uses the backend on 8080 and the dev server on 4201; if they are not running, it starts them.
2. `e2e:failure` covers flow 4.11. It starts a second backend on 8081 with a revoked key and its own database in `backend/target/e2e-failure-data`, and a dev server on 4202.

Install the browser once with `npx playwright install chromium`. Reports go to `frontend/playwright-report/` and screenshots to `frontend/test-results/`.

## Notes

- Jev thresholds are tuned on the evaluation set (`../eval/reports/20261204-1308.md`). The tuned values are known-issue match 0.70, user-caused damage 0.95, recommended decision 0.95 and next step 0.65. Tests pin the PRD starting value, 0.80. Run the evaluation again after changing models or prompts.
- The analytics chat runs SQL as the database user `ANALYST`, which may only SELECT. An SQL guard runs in code before that. H2 cannot open the shared database read-only from the same JVM, so the grant is what protects the database (ADR-004 §3.1 fallback). Every attempt is logged in `analytics_query_log`.
- The override statistics count decisions by `decided_at`, which is real time. The business date can be earlier than that, so the default period ends on the later of the business date and today.

## Open questions

- **OQ-1, Jev version:** the app still uses `typesafe/jev-1.13`, as the PRD says. It has not been compared with `jev-1.14` or `jev-latest`. To compare, run the evaluation with `JEV_MODEL` set to the other version.
- **OQ-2, image model:** `openai/gpt-6-luna` accepted image input and `json_schema` in manual QA and in the evaluation cases with photos. If it stops doing so, set `IMAGE_MODEL` to a vision model.
- **Thresholds:** they were chosen on only 33 cases. With the tuned values, 28 cases are correct, 5 go to a human and there are 0 wrong automatic accepts. Review them again as more real cases come in.
- **AC-35, latency:** the first evaluation run had a P95 of 23.6 s, against a target of 60 s. Most evaluation cases send a description of the image instead of a photo, so they skip the image model; cases with a photo take longer. Confirm on the reference environment.
