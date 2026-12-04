import { TestBed } from '@angular/core/testing';
import { provideMarkdown } from 'ngx-markdown';
import { localeProviders } from '../../app.config';
import { AnalyticsMessage } from '../../core/api/models';
import { Analytics } from './analytics';

describe('Analytics', () => {
  async function setup() {
    TestBed.configureTestingModule({
      imports: [Analytics],
      providers: [provideMarkdown(), ...localeProviders],
    });
    const fixture = TestBed.createComponent(Analytics);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows three clickable example questions in the empty state', async () => {
    const { el, fixture } = await setup();
    const examples = Array.from(el.querySelectorAll('.examples button'));
    expect(examples.length).toBe(3);
    const ask = vi.spyOn(fixture.componentInstance, 'ask').mockImplementation(() => undefined);
    (examples[0] as HTMLButtonElement).click();
    expect(ask).toHaveBeenCalledWith('Który dostawca ma najwięcej reklamacji w II kwartale 2026?');
  });

  it('renders data-table parts as a table and data-sql behind "Pokaż SQL"', async () => {
    const { el, fixture } = await setup();
    const messages: AnalyticsMessage[] = [
      { id: 'u1', role: 'user', parts: [{ type: 'text', text: 'Ile zwrotów?' }] },
      {
        id: 'a1',
        role: 'assistant',
        parts: [
          { type: 'text', text: 'W II kwartale było 12 zwrotów.' },
          {
            type: 'data-table',
            data: { columns: ['kategoria', 'liczba'], rows: [['laptop', 7], ['tablet', 5]], truncated: true },
          },
          { type: 'data-sql', data: { text: 'SELECT 1' } },
        ],
      },
    ];
    fixture.componentInstance.chat.messages = messages;
    await fixture.whenStable();
    expect(el.querySelectorAll('.examples').length).toBe(0);
    expect(el.querySelectorAll('tr[mat-row]').length).toBe(2);
    expect(el.textContent).toContain('kategoria');
    expect(el.textContent).toContain('Pokaż SQL');
    expect(el.textContent).toContain('Wynik został obcięty');
  });
});
