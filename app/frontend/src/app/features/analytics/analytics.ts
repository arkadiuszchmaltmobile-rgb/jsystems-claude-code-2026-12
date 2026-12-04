import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { Chat } from '@ai-sdk/angular';
import { DefaultChatTransport } from 'ai';
import { MARKED_OPTIONS, MarkdownComponent, provideMarkdown } from 'ngx-markdown';
import { AnalyticsMessage, AnalyticsTableData } from '../../core/api/models';
import { lastMessageOnly } from '../../core/chat/case-chat.factory';
import { L } from '../../core/i18n/labels';
import { ResultTable } from './result-table';

export function createAnalyticsChat(): Chat<AnalyticsMessage> {
  return new Chat<AnalyticsMessage>({
    transport: new DefaultChatTransport<AnalyticsMessage>({
      api: '/api/analytics/chat',
      prepareSendMessagesRequest: lastMessageOnly,
    }),
  });
}

/** Phase 2 manager analytics chat (PRD 4.14, 9.4). */
@Component({
  selector: 'app-analytics',
  providers: [provideMarkdown({ markedOptions: { provide: MARKED_OPTIONS, useValue: { gfm: true, breaks: true } } })],
  imports: [
    FormsModule,
    MarkdownComponent,
    MatButtonModule,
    MatExpansionModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    ResultTable,
  ],
  templateUrl: './analytics.html',
  styles: `
    .analytics { display: flex; flex-direction: column; gap: 16px; }
    .messages { display: flex; flex-direction: column; gap: 12px; }
    .examples { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; }
    .input-row { display: flex; gap: 12px; align-items: flex-start; flex-wrap: wrap; }
    .input-row mat-form-field { flex: 1; min-width: 260px; }
    pre { white-space: pre-wrap; font-size: 13px; margin: 0; }
  `,
})
export class Analytics {
  protected readonly L = L;
  readonly chat = createAnalyticsChat();
  protected readonly draft = signal('');
  protected readonly streaming = computed(
    () => this.chat.status === 'submitted' || this.chat.status === 'streaming',
  );

  constructor() {
    inject(DestroyRef).onDestroy(() => void this.chat.stop());
  }

  ask(question: string): void {
    const text = question.trim();
    if (!text || this.streaming()) return;
    this.draft.set('');
    void this.chat.sendMessage({ text });
  }

  protected onEnter(event: Event): void {
    const e = event as KeyboardEvent;
    if (e.shiftKey || e.isComposing) return;
    e.preventDefault();
    this.ask(this.draft());
  }

  protected tableOf(part: unknown): AnalyticsTableData {
    return (part as { data: AnalyticsTableData }).data;
  }

  protected sqlOf(part: unknown): string {
    return (part as { data: { text: string } }).data.text;
  }

  protected textOf(part: unknown): string {
    return (part as { text: string }).text;
  }
}
