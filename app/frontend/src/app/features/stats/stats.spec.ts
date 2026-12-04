import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { localeProviders } from '../../app.config';
import { testConfig } from '../../testing/fixtures';
import { Stats } from './stats';

describe('Stats', () => {
  beforeEach(() => vi.useFakeTimers({ toFake: ['Date'] }));
  afterEach(() => vi.useRealTimers());

  it('ends the default period on today when decisions are later than the business date', () => {
    vi.setSystemTime(new Date(2026, 11, 4, 12, 0));
    TestBed.configureTestingModule({
      imports: [Stats],
      providers: [provideHttpClient(), provideHttpClientTesting(), ...localeProviders],
    });
    const http = TestBed.inject(HttpTestingController);
    TestBed.createComponent(Stats).detectChanges();
    http.expectOne('/api/config').flush(testConfig());
    const req = http.expectOne((r) => r.url === '/api/stats/overrides');
    expect(req.request.params.get('from')).toBe('2026-01-01');
    expect(req.request.params.get('to')).toBe('2026-12-04');
  });

  it('loads the period from the business date and shows shares as %', async () => {
    vi.setSystemTime(new Date(2026, 5, 1, 12, 0));
    TestBed.configureTestingModule({
      imports: [Stats],
      providers: [provideHttpClient(), provideHttpClientTesting(), ...localeProviders],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Stats);
    fixture.detectChanges();
    http.expectOne('/api/config').flush(testConfig());
    const req = http.expectOne((r) => r.url === '/api/stats/overrides');
    expect(req.request.params.get('from')).toBe('2026-01-01');
    expect(req.request.params.get('to')).toBe('2026-07-01');
    req.flush({
      from: '2026-01-01',
      to: '2026-07-01',
      total: { key: 'total', decisions: 10, overrides: 2, share: 0.2 },
      byType: [{ key: 'COMPLAINT', decisions: 6, overrides: 1, share: 1 / 6 }],
      byReasonCategory: [{ key: 'battery issue', decisions: 3, overrides: 0, share: 0 }],
      byProduct: [{ key: 'Nexon X15', decisions: 3, overrides: 1, share: 1 / 3 }],
    });
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('table').length).toBe(4);
    expect(el.textContent).toMatch(/20\s?%/);
    expect(el.textContent).toContain('Reklamacja');
    expect(el.textContent).toContain('Problem z baterią');
    http.verify();
  });
});
