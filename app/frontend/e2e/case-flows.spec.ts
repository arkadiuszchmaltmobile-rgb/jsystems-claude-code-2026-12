import { expect, Page, test } from '@playwright/test';
import { englishUiWords, PHOTO, submitCase, waitForEvaluation } from './helpers';

/**
 * PRD flows 4.1, 4.3, 4.5, 4.12 and 4.13 against the real stack (ADR-000 TAC-08), plus streaming growth
 * (TAC-003-04) and the Polish UI scan (TAC-003-05). Orders come from the sample data at business date 2026-07-01.
 */
test.describe.configure({ mode: 'serial' });

const numbers: Record<string, string> = {};
const ids: Record<string, string> = {};

async function caseNumber(page: Page): Promise<string> {
  return (await page.locator('.detail-header h1').innerText()).trim();
}

function panelRow(page: Page, ruleId: string) {
  return page.locator('aside tr', { hasText: ruleId }).first();
}

test('4.1 complaint with a qualifying known issue passes the warranty rules and cites the known issue', async ({ page }) => {
  ids['4.1'] = await submitCase(page, {
    type: 'Reklamacja',
    orderId: '3223',
    reason: 'Problem z baterią',
    description: 'Bateria spada do 50% po 5 miesiącach, laptop wyłącza się przy 25%.',
    // laptop-2 shows an undamaged laptop; laptop-1 shows impact damage and is routed to a human (RK-2).
    photo: PHOTO.laptop2,
  });
  await waitForEvaluation(page);
  numbers['4.1'] = await caseNumber(page);

  // No repository photo shows a Nexon X15 (photos are real and must not be generated), so Jev may lower its
  // confidence for the model mismatch and route to a human. Rules and citations are deterministic; routing is
  // one of the two valid outcomes and is recorded in the report.
  const status = await page.locator('app-status-badge').innerText();
  expect(status).toMatch(/Gotowa do zatwierdzenia|Wymaga decyzji człowieka/);
  test.info().annotations.push({ type: 'routing', description: status.replace(/^\w+(?=[A-ZŁŚŻ])/, '').trim() });
  await expect(panelRow(page, 'RK-1')).toContainText('spełniona');
  await expect(panelRow(page, 'RK-3')).toContainText('spełniona');
  await expect(page.locator('.bubble--assistant').first()).toContainText('RK-3');
  await page.screenshot({ path: 'test-results/e2e-4.1-proposal.png', fullPage: true });
});

test('4.12 follow-up chat streams a Polish answer that grows in steps (TAC-003-04)', async ({ page }) => {
  await page.goto(`/sprawy/${ids['4.1']}`);
  await expect(page.locator('.bubble--assistant').first()).toBeVisible();
  const before = await page.locator('.bubble--assistant').count();

  await page.getByLabel('Wiadomość do asystenta').fill(
    'Opisz szczegółowo znany problem tego modelu z karty produktu i jakie kroki powinien teraz wykonać klient.',
  );
  await page.getByRole('button', { name: 'Wyślij' }).click();

  const reply = page.locator('.bubble--assistant').nth(before);
  await expect(reply).toBeVisible({ timeout: 60_000 });
  const lengths: number[] = [];
  const deadline = Date.now() + 120_000;
  while (Date.now() < deadline) {
    lengths.push((await reply.innerText()).length);
    if (!(await page.getByText('Asystent pisze…').isVisible())) break;
    await page.waitForTimeout(100);
  }
  const finalLength = (await reply.innerText()).length;
  const intermediate = new Set(lengths.filter((n) => n > 0 && n < finalLength));
  expect(finalLength).toBeGreaterThanOrEqual(200);
  expect(intermediate.size, `intermediate lengths: ${[...intermediate].join(',')}`).toBeGreaterThanOrEqual(3);

  // Saved with the case (PRD 4.12 step 3): visible again after a reload.
  await page.reload();
  await expect(page.locator('.bubble--assistant')).toHaveCount(before + 1);
  await expect(page.locator('.bubble--user', { hasText: 'Opisz szczegółowo znany problem' })).toBeVisible();

  await page.screenshot({ path: 'test-results/e2e-4.12-chat.png', fullPage: true });
});

test('4.3 return after 14 days is ready for confirmation as rejected by hard rule ZW-1 and confirmed (source AI)', async ({ page }) => {
  ids['4.3'] = await submitCase(page, {
    type: 'Zwrot',
    orderId: '4897',
    reason: 'Zmiana decyzji',
    photo: PHOTO.laptop2,
  });
  await waitForEvaluation(page);
  numbers['4.3'] = await caseNumber(page);

  await expect(panelRow(page, 'ZW-1')).toContainText('niespełniona');
  await expect(panelRow(page, 'ZW-1')).toContainText('15');
  await expect(page.getByText(/Proponowana decyzja:/)).toContainText(/odrzuc/i);
  await expect(page.locator('.bubble--assistant').first()).toContainText('ZW-1');

  await expect(page.locator('app-status-badge')).toContainText('Gotowa do zatwierdzenia');
  await page.getByRole('button', { name: 'Zatwierdź decyzję' }).click();
  await expect(page.getByText('Decyzja końcowa')).toBeVisible();
  await expect(page.locator('app-status-badge')).toContainText('Zdecydowana');
  await expect(page.locator('app-action-bar')).toContainText('AI');
  await expect(page.getByRole('button', { name: 'Zatwierdź decyzję' })).toHaveCount(0);
  await page.screenshot({ path: 'test-results/e2e-4.3-confirmed.png', fullPage: true });
});

test('4.5 case that needs a human decision requires a choice with a comment; 4.13 awaiting filter finds it', async ({ page }) => {
  ids['4.5'] = await submitCase(page, {
    type: 'Zwrot',
    orderId: '4944',
    reason: 'Dostarczono inny produkt',
    description: 'W paczce był inny model laptopa niż zamówiony.',
    photo: PHOTO.laptop1,
  });
  await waitForEvaluation(page);
  numbers['4.5'] = await caseNumber(page);
  await expect(page.locator('app-status-badge')).toContainText('Wymaga decyzji człowieka');
  await expect(page.getByRole('button', { name: 'Zatwierdź decyzję' })).toHaveCount(0);

  // 4.13: the awaiting filter lists it; opening it continues in its chat screen.
  await page.goto('/sprawy');
  await page.getByRole('switch', { name: 'Oczekuje na decyzję' }).click();
  const rows = page.locator('tr.mat-mdc-row');
  await expect(rows.first()).toBeVisible();
  await expect(rows.filter({ hasText: 'Zdecydowana' })).toHaveCount(0);
  await page.getByRole('link', { name: numbers['4.5'], exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/sprawy/${ids['4.5']}$`));
  await expect(page.getByLabel('Wiadomość do asystenta')).toBeVisible();

  await page.getByRole('button', { name: 'Zapisz decyzję' }).click();
  await expect(page.getByText('Wybierz decyzję')).toBeVisible();
  await page.getByRole('radio', { name: 'Uznana / przyjęta' }).check();
  await page.getByLabel('Komentarz').fill('krótki');
  await page.getByRole('button', { name: 'Zapisz decyzję' }).click();
  await expect(page.getByText('Komentarz musi mieć co najmniej 10 znaków')).toBeVisible();
  await page.getByLabel('Komentarz').fill('Potwierdzono pomyłkę magazynu, wymiana na zamówiony model.');
  await page.getByRole('button', { name: 'Zapisz decyzję' }).click();
  await expect(page.getByText('Decyzja końcowa')).toBeVisible();
  await expect(page.locator('app-status-badge')).toContainText('Zdecydowana');
  await page.screenshot({ path: 'test-results/e2e-4.5-human.png', fullPage: true });
});

test('4.13 case list is newest first and a decided case opens read-only with chat and panel', async ({ page }) => {
  await page.goto('/sprawy');
  const rows = page.locator('tr.mat-mdc-row');
  await expect(rows.first()).toContainText(numbers['4.5']);
  await expect(rows.nth(1)).toContainText(numbers['4.3']);
  await expect(rows.nth(2)).toContainText(numbers['4.1']);

  await page.getByRole('link', { name: numbers['4.3'], exact: true }).click();
  await expect(page.getByText('Decyzja końcowa')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Zmień decyzję' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Zapisz decyzję' })).toHaveCount(0);
  await expect(page.locator('.bubble--assistant').first()).toBeVisible();
  await expect(panelRow(page, 'ZW-1')).toBeVisible();
  await page.screenshot({ path: 'test-results/e2e-4.13-list-readonly.png', fullPage: true });
});

test('TAC-003-05 visible UI texts are Polish on every screen', async ({ page }) => {
  for (const url of ['/sprawy/nowa', '/sprawy', `/sprawy/${ids['4.1']}`, '/analityka', '/statystyki']) {
    await page.goto(url);
    await page.waitForLoadState('networkidle');
    expect(await englishUiWords(page), url).toEqual([]);
  }
});
