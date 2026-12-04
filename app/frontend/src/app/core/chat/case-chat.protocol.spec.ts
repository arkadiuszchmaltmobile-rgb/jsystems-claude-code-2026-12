import { DefaultChatTransport, readUIMessageStream, UIMessage } from 'ai';
import { describe, expect, it } from 'vitest';
import { lastMessageOnly } from './case-chat.factory';
import { CASE_CHAT_HEADERS, CASE_CHAT_SSE, CASE_CHAT_STATUS } from '../../testing/captures/case-chat.capture';

/** TAC-001-04: a captured backend chat response parses with the `ai` package's stream parser. */
describe('case chat protocol', () => {
  it('parses the captured backend stream into one assistant text message', async () => {
    let sentBody: unknown;
    const transport = new DefaultChatTransport<UIMessage>({
      api: '/api/cases/c1/chat',
      prepareSendMessagesRequest: lastMessageOnly,
      fetch: async (_url, init) => {
        sentBody = JSON.parse(String(init?.body));
        return new Response(CASE_CHAT_SSE, { status: CASE_CHAT_STATUS, headers: CASE_CHAT_HEADERS });
      },
    });
    const messages: UIMessage[] = [
      { id: 'a', role: 'assistant', parts: [{ type: 'text', text: 'Propozycja' }] },
      { id: 'u', role: 'user', parts: [{ type: 'text', text: 'Czy klient miał wcześniej reklamacje?' }] },
    ];

    const stream = await transport.sendMessages({
      trigger: 'submit-message',
      chatId: 'c1',
      messageId: undefined,
      messages,
      abortSignal: undefined,
    });
    let last: UIMessage | undefined;
    for await (const message of readUIMessageStream({ stream, terminateOnError: true })) {
      last = message;
    }

    expect(sentBody).toEqual({ id: 'c1', messages: [messages[1]] });
    expect(last?.role).toBe('assistant');
    expect(last?.id).toMatch(/^msg_/);
    const text = last?.parts.filter((p) => p.type === 'text').map((p) => (p as { text: string }).text).join('');
    expect(text?.length).toBeGreaterThan(10);
    expect(CASE_CHAT_SSE).toContain('data: [DONE]');
  });
});
