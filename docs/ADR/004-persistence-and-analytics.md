# ADR-004: Persistence, Sample Data Import, Analytics Guardrails and Override Statistics

**Date:** 2026-12-03
**Status:** Accepted
**Relates to:** [`000-main-architecture.md`](000-main-architecture.md)

---

## 1. Scope

Covers the H2 database: file location, schema and migrations, the one-time import of the sample CSV data, case storage tables, the Phase 2 read-only analytics path (SQL guard, read-only connection, limits, audit log, retries) and the Phase 3 override statistics queries.

Not covered: the analytics agent's prompt and streaming ([ADR-002](002-llm-integration.md), [ADR-001](001-backend-spring-boot.md)); UI ([ADR-003](003-frontend-angular.md)).

---

## 2. Technology Documentation References

| Library | Context7 ID or official docs | Used for |
|---|---|---|
| H2 Database 2.x | `/h2database/h2database`, `/websites/h2database_html`; https://www.h2database.com/html/commands.html, https://www.h2database.com/html/features.html | File mode, `CSVREAD`, users and `GRANT`, `QUERY_TIMEOUT`, `JSON` type |
| Spring Data JDBC / `JdbcClient` | `/spring-projects/spring-boot` (data-jdbc), `/spring-projects/spring-framework` | Repositories and plain SQL |
| Flyway (Boot 4 `spring-boot-starter-flyway`) | https://documentation.red-gate.com/flyway | Migrations and placeholders |
| JSqlParser `com.github.jsqlparser:jsqlparser` (*verify* latest version) | https://github.com/JSQLParser/JSqlParser | Parsing generated SQL in the guard |

---

## 3. Component Design

### 3.1 Database file and connections

- Main `DataSource` (Hikari): `jdbc:h2:file:${APP_DATA_DIR}/copilot`, user `SA`-equivalent admin `copilot` (local default password in `application.yml`). Used by Flyway, repositories and the audit log.
- Analytics `DataSource` (Phase 2, separate Hikari pool, max 2 connections): same file URL with `;ACCESS_MODE_DATA=r`, user `ANALYST` created by a migration with password `${ANALYTICS_DB_PASSWORD}`, granted `SELECT` only on the sample tables and the `v_cases` view. Two independent protections: H2 read-only data access mode and the SELECT-only grant (AC-59). *Verify in spike:* H2 allows a second connection with `ACCESS_MODE_DATA=r` to an embedded file database already opened by the same JVM; if not, keep the SELECT-only user alone and add `SET` session to read-only via connection init SQL.
- `AUTO_SERVER` is off; only the Spring Boot process opens the file. Tests use `jdbc:h2:mem:` with the same migrations except the CSV import, which uses a small fixture folder (§3.3).

### 3.2 Migrations (Flyway, `db/migration`)

| Migration | Content |
|---|---|
| `V1__sample_schema.sql` | Tables `products`, `customers`, `orders`, `order_items`, `complaints` adapted from `course-materials/exercise-data/schema.sql`: same columns and names; ISO text dates become `DATE`; `price`/`unit_price` become `DECIMAL(12,2)`; primary keys kept; foreign keys added. |
| `V2__sample_import.sql` | `INSERT INTO … SELECT … FROM CSVREAD('${sampleDataDir}/csv/<file>.csv', NULL, 'charset=UTF-8')` for each table with explicit casts; runs once. `sampleDataDir` is a Flyway placeholder set from `SAMPLE_DATA_DIR` (absolute path resolved at startup). |
| `V3__case_schema.sql` | Case tables (§4) and indexes. |
| `V4__sample_indexes.sql` | Indexes needed by the app: `orders(customer_id)`, `order_items(order_id)`, `complaints(order_id)`, `complaints(product_id)`, `products(name)`. |
| `V5__analytics_user.sql` (Phase 2) | `v_cases` view (case columns without image path and messages), `CREATE USER ANALYST`, `GRANT SELECT` on sample tables and `v_cases`. |

Expected counts after V2 (current CSVs): products 60, customers 800, orders 5042, order items 6880, complaints 435. An integration test asserts them.

The application never writes to sample tables (AC-51): sample repositories are read-only classes with SELECT statements only, and a test compares row counts and a checksum query before and after the full test suite.

### 3.3 Test fixtures

`src/test/resources/sample-fixture/csv/*.csv` contains a hand-picked synthetic subset (≈ 20 orders) covering: single- and multi-item orders, cancelled and pending orders, X15 purchases on both sides of 2025-10-01, ANC 700 on both sides of 2024-10-31, a customer with earlier complaints. Fixture rows are derived from the real CSV structure; they contain no real personal data.

### 3.4 Analytics execution path (Phase 2)

1. The analytics agent calls the function tool `run_sql(sql)` (ADR-002).
2. `SqlGuard` checks, in code, before any execution (AC-58):
   - Parse with JSqlParser as a statement list; exactly one statement; it must be a `SELECT` (plain select or set operation, CTE allowed); no `INTO`, no `FOR UPDATE`.
   - Reject text containing `;` outside string literals after parsing, H2 functions that touch files or the system (`CSVREAD`, `CSVWRITE`, `FILE_READ`, `FILE_WRITE`, `LINK_SCHEMA`, `SCRIPT`, `RUNSCRIPT`, `CALL`) and `INFORMATION_SCHEMA` access beyond tables/columns.
   - Referenced tables must be in the allow-list (sample tables + `v_cases`).
   - Rejection → audit `REJECTED` with reason; the tool returns a Polish error to the agent (counts as a failed attempt).
3. `ReadOnlySqlExecutor` on the analytics `DataSource`: `Statement.setQueryTimeout(ANALYTICS_TIMEOUT_SECONDS)` plus H2 `SET QUERY_TIMEOUT` in connection init; `setMaxRows(ANALYTICS_MAX_ROWS + 1)`; if `max+1` rows arrive, return `max` rows with `truncated=true` (AC-60). Timeout → error "Przekroczono limit czasu zapytania (5 s)" (AC-61).
4. Every attempt is written to `analytics_query_log` via the main `DataSource` (AC-62).
5. Attempt counting per user question: first attempt + at most 2 corrections; the third failure ends the turn with "Nie udało się odpowiedzieć na pytanie" (AC-63). Enforced by the tool loop counter, not by the prompt.
6. The last executed SQL and result table are emitted to the browser as `data-sql` and `data-table` UI message parts; "pokaż SQL" (AC-64) is answered from the stored last executed SQL of the session, not regenerated.

Session id: generated by the frontend per analytics chat, sent in the request body; analytics chat messages are kept in memory per session for the PoC (not persisted), only the audit log is persisted.

### 3.5 Override statistics (Phase 3)

One SQL query over `cases` where `status = 'DECIDED'` and `decided_at` in the selected period, grouped by case type, reason category and product name (from the order snapshot or form). Metrics per group: decisions count, overrides count (= `decision_source = 'HUMAN'` **and** `final_decision` differs from the latest evaluation's `proposed_decision`, matching AC-65), override share. Human decisions that equal the AI proposal are not overrides.

---

## 4. Data Structures

Case tables (`V3__case_schema.sql`). Types are H2 types; JSON columns use H2 `JSON` (*verify*; fallback `CLOB` with JSON text).

**`cases`**

| Column | Type | Notes |
|---|---|---|
| `id` | UUID PK | |
| `number` | VARCHAR(12) unique | `SP-` + 6-digit sequence |
| `type` | VARCHAR(10) | `COMPLAINT`/`RETURN` |
| `order_id` | INTEGER null | no FK to keep "not found" numbers |
| `order_found` | BOOLEAN null | null when not given |
| `product_id` | INTEGER null | selected order item product |
| `category`, `model`, `purchase_date`, `reason_category`, `description` | form values as entered | `description` VARCHAR(2000) |
| `order_snapshot` | JSON null | order, customer, items, history counts at submission |
| `warnings` | JSON | list of {field, entered, order} |
| `image_path` | VARCHAR(255) | relative path |
| `status` | VARCHAR(30) | ADR-000 §5 enum |
| `proposed_decision` | VARCHAR(20) null | latest evaluation |
| `final_decision`, `decision_source`, `decision_comment`, `decided_at` | null until decided | |
| `business_date` | DATE | at submission |
| `created_at`, `updated_at` | TIMESTAMP | |

Indexes: `(created_at DESC)`, `(status)`.

**`case_evaluations`**: `id` UUID PK, `case_id` FK, `sequence` INT (unique with case), `mode` (`INITIAL`/`REEVALUATE`/`RETRY`), `steps` JSON (name, state, startedAt, finishedAt, error), `failed_step` null, `image_description` JSON null, `rule_results` JSON null, `jev_judgments` JSON null, `jev_raw` JSON null, `thresholds` JSON, `routing_outcome`, `routing_reason`, `routing_triggers` JSON, `proposed_decision`, `conflict` JSON null, `business_date` DATE, `created_at`, `finished_at`.

**`case_messages`**: `id` VARCHAR(40) PK, `case_id` FK, `role` (`user`/`assistant`), `kind` (`proposal`/`chat`/`failure`), `text` CLOB, `evaluation_id` null, `created_at`; index `(case_id, created_at)`.

**`analytics_query_log`** (Phase 2): `id` BIGINT identity, `session_id` VARCHAR(40), `created_at` TIMESTAMP, `question` VARCHAR(2000), `sql_text` CLOB, `outcome` (`EXECUTED`/`REJECTED`/`ERROR`), `row_count` INT null, `truncated` BOOLEAN, `error` VARCHAR(1000) null, `duration_ms` INT.

---

## 5. Interface Contracts

| Interface | Input | Output | Errors |
|---|---|---|---|
| `SampleDataRepository.findOrder(id)` | order id | `Optional<OrderSnapshot>` | — |
| `SampleDataRepository.customerHistory(customerId)` | — | list of past complaints/returns | — |
| `CaseRepository.save/find/list(status)` | — | aggregates | optimistic locking on `updated_at` → 409 |
| `SqlGuard.check(sql)` | SQL text | `Accepted(tables)` / `Rejected(reasonPl)` | — |
| `ReadOnlySqlExecutor.run(sql)` | accepted SQL | `QueryResult(columns, rows, truncated, durationMs)` | `QueryTimeout`, `QueryError(messagePl)` |
| `QueryAuditLog.record(entry)` | entry | — | failure to log aborts the query (fail closed) |
| `GET /api/stats/overrides?from=YYYY-MM-DD&to=YYYY-MM-DD` | dates, default last 90 days to business date | `{total, byType[], byReasonCategory[], byProduct[]}` each `{key, decisions, overrides, share}` | 400 invalid range |

---

## 6. Technical Decisions

### D-DB-01 H2 file mode with Flyway-managed CSV import
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Local PoC on Windows VMs without Docker; sample data is CSV + SQLite-style schema.
**Decision:** H2 file database, schema adapted to typed `DATE`/`DECIMAL`, one-time import with `CSVREAD` in a Flyway migration.
**Rejected alternatives:**
- PostgreSQL (Docker): not available on the VMs.
- SQLite: no user/GRANT model and no server-side statement timeout for Phase 2.
- Import with Java code at startup: duplicates what `CSVREAD` does in one statement per table.
**Consequences:** (+) Zero-install, restart-safe (AC-49). (-) H2 dialect; analytics prompt must say "H2".
**Review trigger:** Moving off a single developer machine.

### D-DB-02 Two independent analytics protections in code and database
**Status:** Accepted
**Date:** 2026-12-03
**Context:** AC-58..AC-62 require guardrails enforced by the system, not by the prompt.
**Decision:** JSqlParser single-SELECT allow-list guard **and** a SELECT-only database user on a read-only connection, plus JDBC timeout, max rows and a fail-closed audit log.
**Rejected alternatives:** Regex-only guard: bypassable with comments and literals.
**Consequences:** (+) A guard bug still cannot write data. (-) One more user and pool to manage.
**Review trigger:** A guard bypass found in testing.

### D-DB-03 JSON columns for evaluation details
**Status:** Accepted
**Date:** 2026-12-03
**Context:** Rule results, judgments and image descriptions are nested, read as a unit, and must be stored completely (AC-48).
**Decision:** Store them as JSON columns on `case_evaluations`; only fields used for list/statistics queries are real columns.
**Consequences:** (+) Simple schema, full audit. (-) Analytics over JSON details is harder (not required by the PRD).
**Review trigger:** Phase 2 questions need rule-level analytics.

---

## 7. Diagrams

### Entity relationship diagram

```mermaid
erDiagram
    customers ||--o{ orders : places
    orders ||--|{ order_items : contains
    products ||--o{ order_items : "sold as"
    orders ||--o{ complaints : "past complaints"
    products ||--o{ complaints : about
    cases ||--|{ case_evaluations : "has runs"
    cases ||--o{ case_messages : "has chat"
    case_evaluations |o--o| case_messages : "proposal message"
    cases }o..o| orders : "order_id (soft link)"
    analytics_query_log {
        bigint id
        varchar session_id
        clob sql_text
        varchar outcome
    }
```

### Sequence — analytics query with guard, retry and audit

```mermaid
sequenceDiagram
    participant AG as AnalyticsAgent tool loop
    participant G as SqlGuard
    participant X as ReadOnlySqlExecutor
    participant L as QueryAuditLog
    participant DB as H2 (ANALYST, read-only)
    AG->>G: check(sql #1)
    G-->>AG: Rejected "dozwolone jest tylko jedno zapytanie SELECT"
    AG->>L: REJECTED
    AG->>G: check(sql #2)
    G-->>AG: Accepted
    AG->>X: run(sql #2)
    X->>DB: execute (timeout 5 s, maxRows 201)
    DB-->>X: SQL error (unknown column)
    X-->>AG: QueryError
    AG->>L: ERROR
    AG->>G: check(sql #3)
    G-->>AG: Accepted
    AG->>X: run(sql #3)
    X->>DB: execute
    DB-->>X: 37 rows
    AG->>L: EXECUTED rows=37
    Note over AG: 3 attempts used; a 4th is never made (AC-63)
```

---

## 8. Testing Strategy

### Test scenarios for this area

| Scenario | Type | Input | Expected output | Edge cases |
|---|---|---|---|---|
| Sample import counts | Integration (file H2 in temp dir, real CSVs) | V1–V4 | 60 / 800 / 5042 / 6880 / 435 rows; dates typed | re-start does not re-import |
| Sample data immutability | Integration | full suite | checksums unchanged | — |
| Case persistence | Integration | save case + 2 evaluations + messages, restart context | identical data read back (AC-49) | optimistic lock conflict → 409 |
| Guard accepts | Unit | `SELECT …`, `WITH … SELECT …`, `UNION` | Accepted with tables | string literal containing `;` |
| Guard rejects | Unit | `DELETE`, `SELECT 1; DROP TABLE x`, `SELECT * FROM CSVREAD('x')`, `CALL …`, `SELECT … INTO`, comment-hidden second statement | Rejected with Polish reason | lower/mixed case keywords |
| Read-only user | Integration | `INSERT` executed directly on analytics `DataSource` | fails (AC-59) | `CREATE TABLE` fails |
| Row limit | Integration | query returning 500 rows, max 200 | 200 rows, `truncated=true` | exactly 200 rows → not truncated |
| Timeout | Integration | deliberately slow cross join, timeout 1 s in test | `QueryTimeout`, logged `ERROR` | — |
| Audit completeness | Integration | executed, rejected, error | three log rows with session id, SQL, outcome | audit insert failure → query not executed |
| Retry limit | Unit (tool loop with fake agent) | three failing SQLs | "Nie udało się odpowiedzieć na pytanie", no 4th call | success on 3rd attempt answers normally |
| Override statistics | Integration | decided cases: AI confirm, human same as proposal, human different | overrides = 1, share computed per group | empty period → zeros |

### Technical acceptance criteria

- TAC-004-01: A fresh start with an empty `APP_DATA_DIR` creates the database, imports all sample data and reaches `UP` without manual steps.
- TAC-004-02: No production SQL statement writes to `products`, `customers`, `orders`, `order_items` or `complaints` (source scan test for `INSERT|UPDATE|DELETE|MERGE` against those table names outside `db/migration`).
- TAC-004-03: Every analytics tool call produces exactly one `analytics_query_log` row.
- TAC-004-04: The analytics `DataSource` cannot write even when the guard is bypassed in a test.
