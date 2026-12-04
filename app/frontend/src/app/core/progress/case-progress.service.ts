import { Injectable, InjectionToken, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { PipelineStep, ProgressEvent, StepState } from '../api/models';

export type EventSourceFactory = (url: string) => EventSource;

/** Indirection so tests can supply a fake EventSource. */
export const EVENT_SOURCE_FACTORY = new InjectionToken<EventSourceFactory>('EVENT_SOURCE_FACTORY', {
  providedIn: 'root',
  factory: () => (url: string) => new EventSource(url),
});

export const PIPELINE_STEPS: readonly PipelineStep[] = ['IMAGE', 'RULES', 'JEV', 'PROPOSAL'];

export type StepStates = Record<PipelineStep, StepState>;

export function initialSteps(): StepStates {
  return { IMAGE: 'PENDING', RULES: 'PENDING', JEV: 'PENDING', PROPOSAL: 'PENDING' };
}

/** Pure reducer used by the form and the detail page to track the step list. */
export function applyProgress(steps: StepStates, event: ProgressEvent): StepStates {
  if (event.type === 'step') {
    return { ...steps, [event.step]: event.state };
  }
  if (event.type === 'failed' && event.step in steps) {
    return { ...steps, [event.step as PipelineStep]: 'FAILED' };
  }
  return steps;
}

/** Wraps `GET /api/cases/{id}/events` (SSE). Completes and closes after `done` or `failed`. */
@Injectable({ providedIn: 'root' })
export class CaseProgressService {
  private readonly createSource = inject(EVENT_SOURCE_FACTORY);

  watch(caseId: string): Observable<ProgressEvent> {
    return new Observable<ProgressEvent>((subscriber) => {
      const source = this.createSource(`/api/cases/${caseId}/events`);
      const parse = (e: Event): Record<string, unknown> => {
        try {
          return JSON.parse((e as MessageEvent<string>).data) as Record<string, unknown>;
        } catch {
          return {};
        }
      };
      const finish = (event: ProgressEvent) => {
        source.close();
        subscriber.next(event);
        subscriber.complete();
      };
      source.addEventListener('step', (e) => {
        const d = parse(e);
        subscriber.next({ type: 'step', step: d['step'] as PipelineStep, state: d['state'] as StepState });
      });
      source.addEventListener('done', (e) => finish({ type: 'done', status: String(parse(e)['status'] ?? '') }));
      source.addEventListener('failed', (e) => {
        const d = parse(e);
        finish({ type: 'failed', step: String(d['step'] ?? ''), message: String(d['message'] ?? '') });
      });
      return () => source.close();
    });
  }
}
