import { TestBed } from '@angular/core/testing';
import { localeProviders } from '../../app.config';
import { CaseDetail } from '../../core/api/models';
import { testCase } from '../../testing/fixtures';
import { ActionBar, ManualDecision } from './action-bar';

describe('ActionBar', () => {
  async function render(detail: CaseDetail) {
    TestBed.configureTestingModule({ imports: [ActionBar], providers: [...localeProviders] });
    const fixture = TestBed.createComponent(ActionBar);
    fixture.componentRef.setInput('detail', detail);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const buttons = () => Array.from(el.querySelectorAll('button')).map((b) => b.textContent?.trim());
    return { fixture, el, buttons };
  }

  it('ready for confirmation: Zatwierdź decyzję and Zmień decyzję', async () => {
    const { buttons, fixture, el } = await render(testCase());
    expect(buttons()).toEqual(['Zatwierdź decyzję', 'Zmień decyzję']);
    const confirmed = vi.fn();
    fixture.componentInstance.confirm.subscribe(confirmed);
    el.querySelector('button')!.click();
    expect(confirmed).toHaveBeenCalled();
  });

  it('Zmień decyzję opens the decision form', async () => {
    const { buttons, fixture, el } = await render(testCase());
    el.querySelectorAll('button')[1].click();
    await fixture.whenStable();
    expect(buttons()).toContain('Zapisz decyzję');
    expect(buttons()).not.toContain('Zatwierdź decyzję');
  });

  it('requires human: radio + comment, enforces 10-character comment', async () => {
    const { buttons, fixture, el } = await render(
      testCase({
        status: 'REQUIRES_HUMAN',
        actions: { canConfirm: false, canDecide: true, canReevaluate: true, canRetry: false },
      }),
    );
    expect(buttons()).toEqual(['Zapisz decyzję']);
    expect(el.querySelectorAll('mat-radio-button').length).toBe(3);

    const decided: ManualDecision[] = [];
    fixture.componentInstance.decide.subscribe((d) => decided.push(d));
    fixture.componentInstance.form.setValue({ decision: 'REJECTED', comment: 'za krótki' });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
    expect(el.textContent).toContain('Komentarz musi mieć co najmniej 10 znaków');
    expect(decided).toEqual([]);

    fixture.componentInstance.form.setValue({ decision: 'REJECTED', comment: 'Uszkodzenie mechaniczne' });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    expect(decided).toEqual([{ decision: 'REJECTED', comment: 'Uszkodzenie mechaniczne' }]);
  });

  it('failure state: Spróbuj ponownie plus manual decision', async () => {
    const { buttons } = await render(
      testCase({
        status: 'REQUIRES_HUMAN',
        actions: { canConfirm: false, canDecide: true, canReevaluate: false, canRetry: true },
      }),
    );
    expect(buttons()).toEqual(['refreshSpróbuj ponownie', 'Zapisz decyzję']);
  });

  it('decided: read-only summary and no buttons', async () => {
    const { buttons, el } = await render(
      testCase({
        status: 'DECIDED',
        decision: { final: 'ACCEPTED', source: 'HUMAN', comment: 'Zgoda kierownika', decidedAt: '2026-07-01T11:00:00Z' },
        actions: { canConfirm: false, canDecide: false, canReevaluate: false, canRetry: false },
      }),
    );
    expect(buttons()).toEqual([]);
    expect(el.textContent).toContain('człowiek');
    expect(el.textContent).toContain('Zgoda kierownika');
  });
});
