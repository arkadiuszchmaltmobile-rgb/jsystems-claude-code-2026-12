import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { UIMessage } from 'ai';
import { provideMarkdown } from 'ngx-markdown';
import { describe, expect, it } from 'vitest';
import { MessageBubble, messageText } from './message-bubble';

/**
 * Regression: `@ai-sdk/angular` streams by mutating the same message object (its `snapshot` is the identity), so the
 * bubble must receive the text as a value, not derive it from the unchanged object reference.
 */
@Component({
  imports: [MessageBubble],
  template: `@for (m of messages(); track m.id) {
    <app-message-bubble [message]="m" [text]="text(m)" />
  }`,
})
class Host {
  readonly messages = signal<UIMessage[]>([]);
  protected readonly text = messageText;
}

describe('MessageBubble', () => {
  it('shows streamed text when the same message object is mutated in place', async () => {
    TestBed.configureTestingModule({ providers: [provideMarkdown()] });
    const fixture = TestBed.createComponent(Host);
    const message: UIMessage = { id: 'm1', role: 'assistant', parts: [{ type: 'text', text: '' }] };
    fixture.componentInstance.messages.set([message]);
    await fixture.whenStable();

    (message.parts[0] as { text: string }).text = 'Dzień dobry';
    fixture.componentInstance.messages.set([message]);
    await fixture.whenStable();

    expect(fixture.nativeElement.textContent).toContain('Dzień dobry');
  });
});
