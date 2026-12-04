# OpenRouter captures (TAC-04)

All files were captured on **2026-12-04** with synthetic case data and the real OpenRouter API (spikes S-1/S-2, see `docs/spikes/S-1-S-2-openrouter.md`). No `Authorization` header, cookie or API key is stored.

| File | Endpoint | Model | Request summary | Edits |
|---|---|---|---|---|
| `jev/accept-complaint.json` | `POST /api/alpha/decisions` | `typesafe/jev-1.13` (served `-20260917`) | `jev/accept-complaint.request.json`: Nexon X15 battery complaint, four choice questions | none |
| `image/complaint-phone.json` | `POST /api/v1/responses` | `openai/gpt-6-luna` | complaint image prompt, `assets/example-images/phone-2.jpeg`, json_schema `ImageDescription` (5 fields), `require_parameters` | `encrypted_content` of the reasoning item replaced by a placeholder (opaque blob) |
| `chat/tool-call.sse` | `POST /api/v1/responses` stream | `openai/gpt-6-luna` | question "Jaki jest status zamowienia 4?", tool `get_order` | none |
| `chat/text-after-tool.sse` | `POST /api/v1/responses` stream | `openai/gpt-6-luna` | same + `function_call` and `function_call_output` items | none |

Variants used by tests (errors, other decisions) are derived from these bodies in test code; each derivation is named in the test.
