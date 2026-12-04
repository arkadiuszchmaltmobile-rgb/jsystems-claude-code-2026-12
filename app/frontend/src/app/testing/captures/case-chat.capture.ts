/**
 * Verbatim response of the real backend chat endpoint (TAC-001-04, AGENTS.md mock rule).
 * Captured: 2026-12-04, POST http://localhost:8080/api/cases/{id}/chat, Spring Boot 4.2.0 backend,
 * model openai/gpt-6-luna via OpenRouter. Request body: {"id":"<case uuid>","messages":[{"role":"user",
 * "parts":[{"type":"text","text":"Czy klient miał wcześniej reklamacje?"}]}]}. Synthetic sample-data case; no secrets.
 * Response headers: x-vercel-ai-ui-message-stream: v1, Content-Type: text/event-stream, Cache-Control: no-cache.
 */
export const CASE_CHAT_STATUS = 200;
export const CASE_CHAT_HEADERS: Record<string, string> = {
  'content-type': 'text/event-stream',
  'x-vercel-ai-ui-message-stream': 'v1',
  'cache-control': 'no-cache',
};
export const CASE_CHAT_SSE = "data: {\"type\":\"start\",\"messageId\":\"msg_73aa8cd704f140a8975ad93e496afac3\"}\n\ndata: {\"type\":\"text-start\",\"id\":\"text-1\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"Nie\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\".\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" W\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" fakt\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"ach\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" spraw\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"y\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" wsk\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"az\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"ano\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" \"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"0\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" wcześ\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"niejszych\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" reklam\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\"acji\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\" klienta\"}\n\ndata: {\"type\":\"text-delta\",\"id\":\"text-1\",\"delta\":\".\"}\n\ndata: {\"type\":\"text-end\",\"id\":\"text-1\"}\n\ndata: {\"type\":\"finish\"}\n\ndata: [DONE]\n\n";
