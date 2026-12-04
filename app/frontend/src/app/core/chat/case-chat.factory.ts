import { Injectable } from '@angular/core';
import { Chat } from '@ai-sdk/angular';
import { ChatOnErrorCallback, DefaultChatTransport, UIMessage } from 'ai';
import { CaseMessage } from '../api/models';

/** Request body sent by both chats: only the chat id and the newest message (ADR-001 D-BE-03). */
export function lastMessageOnly<M extends UIMessage>({ id, messages }: { id: string; messages: M[] }) {
  return { body: { id, messages: messages.slice(-1) } };
}

/** Creates one `Chat` per case, seeded with the server-side message list. */
@Injectable({ providedIn: 'root' })
export class CaseChatFactory {
  create(caseId: string, messages: CaseMessage[], onError?: ChatOnErrorCallback): Chat<CaseMessage> {
    return new Chat<CaseMessage>({
      id: caseId,
      messages,
      onError,
      transport: new DefaultChatTransport<CaseMessage>({
        api: `/api/cases/${caseId}/chat`,
        prepareSendMessagesRequest: lastMessageOnly,
      }),
    });
  }
}
