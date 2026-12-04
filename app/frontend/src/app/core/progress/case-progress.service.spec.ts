import { TestBed } from '@angular/core/testing';
import { ProgressEvent } from '../api/models';
import { lastMessageOnly } from '../chat/case-chat.factory';
import { FakeEventSource } from '../../testing/fixtures';
import { CaseProgressService, EVENT_SOURCE_FACTORY, applyProgress, initialSteps } from './case-progress.service';

describe('CaseProgressService', () => {
  afterEach(() => (FakeEventSource.instances = []));

  it('emits step events, completes and closes on done', () => {
    TestBed.configureTestingModule({
      providers: [{ provide: EVENT_SOURCE_FACTORY, useValue: FakeEventSource.factory }],
    });
    const events: ProgressEvent[] = [];
    let completed = false;
    TestBed.inject(CaseProgressService)
      .watch('3')
      .subscribe({ next: (e) => events.push(e), complete: () => (completed = true) });
    const es = FakeEventSource.latest();
    expect(es.url).toBe('/api/cases/3/events');
    es.emit('step', { step: 'IMAGE', state: 'RUNNING' });
    es.emit('done', { status: 'READY_FOR_CONFIRMATION' });
    expect(events).toEqual([
      { type: 'step', step: 'IMAGE', state: 'RUNNING' },
      { type: 'done', status: 'READY_FOR_CONFIRMATION' },
    ]);
    expect(completed).toBe(true);
    expect(es.closed).toBe(true);
  });

  it('applyProgress marks the failed step', () => {
    const s = applyProgress(initialSteps(), { type: 'failed', step: 'JEV', message: 'x' });
    expect(s.JEV).toBe('FAILED');
  });
});

describe('lastMessageOnly', () => {
  it('sends only the chat id and the newest message', () => {
    const messages = [
      { id: 'a', role: 'assistant' as const, parts: [] },
      { id: 'b', role: 'user' as const, parts: [{ type: 'text' as const, text: 'Pytanie' }] },
    ];
    expect(lastMessageOnly({ id: '5', messages })).toEqual({ body: { id: '5', messages: [messages[1]] } });
  });
});
