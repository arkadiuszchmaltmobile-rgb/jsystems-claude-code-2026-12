# Spikes S-1 and S-2 — OpenRouter Responses API and Jev Decisions API

**Date:** 2026-12-04 · **Run by:** coding agent with the project OpenRouter key (key never written to disk)
**Captures:** `app/backend/src/test/resources/openrouter/` (described in `README.meta.md` there)

## S-1 — Responses API (`POST https://openrouter.ai/api/v1/responses`, model `openai/gpt-6-luna`)

| Use case | Request | Result |
|---|---|---|
| Image input + structured output | `input_image` base64 JPEG data URL (`assets/example-images/phone-2.jpeg`), `text.format` json_schema strict, `provider.require_parameters: true` | **Pass.** HTTP 200 in 5.3 s; one `reasoning` item + one `message` with `output_text` holding schema-valid JSON. `store: false` echoed. |
| Function tool, streaming | `stream: true`, one strict function tool `get_order` | **Pass.** Events `response.created` → `output_item.added` (function_call) → `function_call_arguments.delta`×n → `.done` → `output_item.done` (`call_id`, `arguments`) → `response.completed`. |
| Tool result round, streaming text | `function_call` item + `function_call_output` by `call_id` in `input` | **Pass.** `response.output_text.delta`×14, `output_text.done`, `response.completed` in 1.4 s. |

Findings:
- `LLM_MODEL` was not set in the environment; an empty model is blocked by the account guardrail (HTTP 404). The backend must default to `openai/gpt-6-luna` and fail fast on an empty model.
- Responses output ids are temporary (`msg_tmp_…`, `fc_tmp_…`); only `call_id` links a call to its output.
- Decision D-LLM-01 stands; no Chat Completions fallback is needed (D-LLM-02 stays inactive).

## S-2 — Decisions API (`POST https://openrouter.ai/api/alpha/decisions`, model `typesafe/jev-1.13`)

Request: Polish text `state` (case summary with a delimited customer-description block) and the four `choice` questions from ADR-002 §3.4.

Result: **Pass.** HTTP 200 in 0.37 s, served model `typesafe/jev-1.13-20260917`. Every `choice` answer carries `choice`, a `probabilities` map over all options (sums to 1) and `confidence`.

Decision: the judgment probability is `probabilities[choice]`. No extra `score` questions are needed. A `refusal`, a missing key or an unexpected `type` is a step failure (fail closed, PRD 4.11).

## S-3 — SSE through the Angular dev proxy

Checked during frontend manual QA (TAC-05); result is recorded in the task summary.
