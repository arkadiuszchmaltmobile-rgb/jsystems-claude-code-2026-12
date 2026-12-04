import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { localeProviders } from '../../app.config';
import { CaseListItem } from '../../core/api/models';
import { CaseList } from './case-list';

const rows: CaseListItem[] = [
  {
    id: '2',
    number: 'SPR-0002',
    createdAt: '2026-07-01T12:00:00Z',
    type: 'RETURN',
    productName: 'Pixelon P9 Pro',
    proposedDecision: 'REJECTED',
    finalDecision: null,
    status: 'AWAITING',
    decisionSource: null,
  },
  {
    id: '1',
    number: 'SPR-0001',
    createdAt: '2026-07-01T10:00:00Z',
    type: 'COMPLAINT',
    productName: 'Nexon X15',
    proposedDecision: 'ACCEPTED',
    finalDecision: 'ACCEPTED',
    status: 'DECIDED',
    decisionSource: 'AI',
  },
];

describe('CaseList', () => {
  let http: HttpTestingController;

  async function setup(status?: string) {
    TestBed.configureTestingModule({
      imports: [CaseList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ...localeProviders],
    });
    http = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(CaseList);
    if (status) (fixture.componentRef as ComponentRef<CaseList>).setInput('status', status);
    fixture.detectChanges();
    return { fixture, router, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('renders rows with Polish labels', async () => {
    const { fixture, el } = await setup();
    http.expectOne('/api/cases').flush(rows);
    await fixture.whenStable();
    const text = el.textContent ?? '';
    expect(el.querySelectorAll('tr[mat-row]').length).toBe(2);
    expect(text).toContain('Zwrot');
    expect(text).toContain('Oczekuje na decyzję');
    expect(text).toContain('Zdecydowana');
    expect(text).toContain('AI');
  });

  it('shows the empty state with a link to the form', async () => {
    const { fixture, el } = await setup();
    http.expectOne('/api/cases').flush([]);
    await fixture.whenStable();
    expect(el.textContent).toContain('Brak zapisanych spraw');
    expect(el.querySelector('a[href="/sprawy/nowa"]')).not.toBeNull();
  });

  it('requests only awaiting cases when the filter is on', async () => {
    const { fixture } = await setup('awaiting');
    http.expectOne('/api/cases?status=awaiting').flush([rows[0]]);
    await fixture.whenStable();
  });

  it('opens a case on row click', async () => {
    const { fixture, el, router } = await setup();
    http.expectOne('/api/cases').flush(rows);
    await fixture.whenStable();
    el.querySelector<HTMLElement>('tr[mat-row]')!.click();
    expect(router.navigate).toHaveBeenCalledWith(['/sprawy', '2']);
  });
});
