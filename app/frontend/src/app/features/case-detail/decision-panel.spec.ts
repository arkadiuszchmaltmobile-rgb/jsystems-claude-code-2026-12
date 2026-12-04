import { TestBed } from '@angular/core/testing';
import { localeProviders } from '../../app.config';
import { CaseDetail } from '../../core/api/models';
import { testCase, testEvaluation } from '../../testing/fixtures';
import { DecisionPanel } from './decision-panel';

describe('DecisionPanel', () => {
  async function render(detail: CaseDetail) {
    TestBed.configureTestingModule({ imports: [DecisionPanel], providers: [...localeProviders] });
    const fixture = TestBed.createComponent(DecisionPanel);
    fixture.componentRef.setInput('detail', detail);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('marks a below-threshold judgment with icon and text, probability as %', async () => {
    const el = await render(testCase());
    const rows = Array.from(el.querySelectorAll('tr.below-threshold'));
    const jevRow = rows.find((r) => r.textContent?.includes('Uszkodzenie z winy użytkownika'));
    expect(jevRow).toBeTruthy();
    expect(jevRow!.textContent).toContain('poniżej progu');
    expect(jevRow!.querySelector('[data-testid=below-threshold] mat-icon')).not.toBeNull();
    expect(jevRow!.textContent).toMatch(/55\s?%/);
    expect(el.textContent).toMatch(/93\s?%/);
  });

  it('shows rule outcomes in Polish with values', async () => {
    const el = await render(testCase());
    const text = el.textContent ?? '';
    expect(text).toContain('OG-1');
    expect(text).toContain('spełniona');
    expect(text).toContain('brak danych');
    expect(text).toContain('do 2027-11-03');
  });

  it('shows placeholders when Jev failed and no judgments exist', async () => {
    const el = await render(
      testCase({
        status: 'REQUIRES_HUMAN',
        latestEvaluation: testEvaluation({
          jev: [],
          routing: null,
          failedStep: 'JEV',
          failedStepLabel: 'Jev',
          steps: [
            { name: 'IMAGE', state: 'DONE' },
            { name: 'RULES', state: 'DONE' },
            { name: 'JEV', state: 'FAILED' },
            { name: 'PROPOSAL', state: 'SKIPPED' },
          ],
        }),
      }),
    );
    const text = el.textContent ?? '';
    expect(text).toContain('Nieudany krok: Jev');
    expect(text).toContain('Brak danych');
  });

  it('lists form-versus-order warnings', async () => {
    const el = await render(
      testCase({ warnings: [{ field: 'purchaseDate', entered: '2025-12-01', order: '2025-11-03' }] }),
    );
    expect(el.textContent).toContain('Data zakupu: wpisano 2025-12-01, w zamówieniu 2025-11-03');
  });
});
