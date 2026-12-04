import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideMarkdown } from 'ngx-markdown';
import { localeProviders } from '../../app.config';
import { EVENT_SOURCE_FACTORY } from '../../core/progress/case-progress.service';
import { FakeEventSource, testCase } from '../../testing/fixtures';
import { CaseDetailPage } from './case-detail';

describe('CaseDetailPage', () => {
  let http: HttpTestingController;

  async function setup(detail = testCase()) {
    TestBed.configureTestingModule({
      imports: [CaseDetailPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideMarkdown(),
        ...localeProviders,
        { provide: EVENT_SOURCE_FACTORY, useValue: FakeEventSource.factory },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CaseDetailPage);
    fixture.componentRef.setInput('id', String(detail.id));
    fixture.detectChanges();
    http.expectOne(`/api/cases/${detail.id}`).flush(detail);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const button = (label: string) =>
      Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes(label))!;
    return { fixture, el, button };
  }

  afterEach(() => {
    http.verify();
    FakeEventSource.instances = [];
  });

  it('renders header, status badge, first proposal message and panel', async () => {
    const { el } = await setup();
    const text = el.textContent ?? '';
    expect(text).toContain('SPR-0005');
    expect(text).toContain('Reklamacja · Nexon X15');
    expect(text).toContain('Gotowa do zatwierdzenia');
    expect(text).toContain('Propozycja #1');
    expect(text).toContain('Reklamacja uznana');
    expect(text).toContain('Reguły');
  });

  it('confirm posts CONFIRM and shows the decided summary', async () => {
    const { button, fixture, el } = await setup();
    button('Zatwierdź decyzję').click();
    const req = http.expectOne('/api/cases/5/decision');
    expect(req.request.body).toEqual({ action: 'CONFIRM' });
    req.flush(
      testCase({
        status: 'DECIDED',
        decision: { final: 'ACCEPTED', source: 'AI', comment: null, decidedAt: '2026-07-01T11:00:00Z' },
        actions: { canConfirm: false, canDecide: false, canReevaluate: false, canRetry: false },
      }),
    );
    await fixture.whenStable();
    expect(el.textContent).toContain('Zdecydowana');
    expect(el.textContent).toContain('Decyzja końcowa');
  });

  it('Oceń ponownie follows progress, then re-fetches and replaces chat messages', async () => {
    const { button, fixture, el } = await setup();
    button('Oceń ponownie').click();
    http.expectOne('/api/cases/5/reevaluate').flush({ caseId: '5' }, { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();
    expect(el.textContent).toContain('Postęp oceny');
    expect(button('Oceń ponownie').disabled).toBe(true);

    const es = FakeEventSource.latest();
    es.emit('step', { step: 'IMAGE', state: 'RUNNING' });
    es.emit('done', { status: 'REQUIRES_HUMAN' });
    const updated = testCase({
      status: 'REQUIRES_HUMAN',
      messages: [
        ...testCase().messages,
        {
          id: 'm2',
          role: 'assistant',
          parts: [{ type: 'text', text: 'Nowa propozycja po ponownej ocenie' }],
          metadata: { kind: 'proposal', evaluationSequence: 2, createdAt: '2026-07-01T10:05:00Z' },
        },
      ],
    });
    http.expectOne('/api/cases/5').flush(updated);
    await fixture.whenStable();
    expect(el.textContent).toContain('Propozycja #2');
    expect(el.textContent).toContain('Nowa propozycja po ponownej ocenie');
    expect(el.textContent).not.toContain('Postęp oceny');
  });

  it('a case still processing subscribes to events on load', async () => {
    const { fixture, el } = await setup(testCase({ status: 'PROCESSING', latestEvaluation: null, messages: [] }));
    expect(FakeEventSource.latest().url).toBe('/api/cases/5/events');
    expect(el.textContent).toContain('W trakcie oceny');
    FakeEventSource.latest().emit('failed', { step: 'JEV', message: 'timeout' });
    http.expectOne('/api/cases/5').flush(testCase({ status: 'REQUIRES_HUMAN' }));
    await fixture.whenStable();
    expect(el.textContent).toContain('Wymaga decyzji człowieka');
  });

  it('send button is disabled for an empty draft', async () => {
    const { button } = await setup();
    expect(button('Wyślij').disabled).toBe(true);
  });
});
