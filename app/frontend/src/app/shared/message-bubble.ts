import { Component, computed, input } from '@angular/core';
import { UIMessage } from 'ai';
import { MarkdownComponent } from 'ngx-markdown';
import { CaseMessageMetadata } from '../core/api/models';
import { L } from '../core/i18n/labels';

/** Joined text parts of a message. */
export function messageText(message: UIMessage<unknown>): string {
  return message.parts
    .filter((p) => p.type === 'text')
    .map((p) => (p as { text: string }).text)
    .join('');
}

/**
 * One chat message rendered as Markdown inside a brand-styled bubble. The text is a separate input because
 * `@ai-sdk/angular` streams by mutating the same message object, which an object input would not notice.
 */
@Component({
  selector: 'app-message-bubble',
  imports: [MarkdownComponent],
  host: { class: 'bubble-host' },
  template: `
    <div
      class="bubble"
      [class.bubble--user]="message().role === 'user'"
      [class.bubble--assistant]="message().role !== 'user'"
      [class.bubble--failure]="meta()?.kind === 'failure'"
    >
      <span class="cdk-visually-hidden">{{ message().role === 'user' ? L.detail.you : L.detail.assistant }}:</span>
      @if (meta()?.kind === 'proposal' && meta()?.evaluationSequence) {
        <div class="bubble__caption">{{ L.detail.proposalCaption }}{{ meta()?.evaluationSequence }}</div>
      }
      @if (message().role === 'user') {
        <div class="bubble__text">{{ text() }}</div>
      } @else {
        <markdown [data]="text()" />
      }
    </div>
  `,
  styles: `
    :host { display: flex; flex-direction: column; }
    .bubble__text { white-space: pre-wrap; }
  `,
})
export class MessageBubble {
  readonly message = input.required<UIMessage<unknown>>();

  protected readonly L = L;
  protected readonly meta = computed(
    () => this.message().metadata as Partial<CaseMessageMetadata> | undefined,
  );
  readonly text = input.required<string>();
}
