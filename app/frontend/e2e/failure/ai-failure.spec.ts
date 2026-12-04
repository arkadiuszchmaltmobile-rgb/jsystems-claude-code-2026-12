import { expect, test } from '@playwright/test';
import { PHOTO, submitCase } from '../helpers';

/**
 * PRD 4.11 in the dedicated run with a revoked OpenRouter key (playwright.failure.config.ts): the AI steps fail,
 * the case is saved as requiring a human decision with the computed rules, a retry button and a manual decision.
 */
test('4.11 AI step failure keeps the rules, offers retry and a manual decision (source human)', async ({ page }) => {
  await submitCase(page, {
    type: 'Reklamacja',
    orderId: '3223',
    reason: 'Problem z baterią',
    description: 'Bateria spada do 50% po 5 miesiącach, laptop wyłącza się przy 25%.',
    photo: PHOTO.laptop1,
  });
  await expect(page.locator('app-status-badge')).toContainText('Wymaga decyzji człowieka', { timeout: 120_000 });
  await expect(page.getByText('Nieudany krok')).toBeVisible();
  await expect(page.locator('aside tr', { hasText: 'RK-1' }).first()).toContainText('spełniona');
  await expect(page.getByRole('button', { name: 'Spróbuj ponownie' })).toBeVisible();
  await page.screenshot({ path: 'test-results/failure/e2e-4.11-failed.png', fullPage: true });

  await page.getByRole('radio', { name: 'Odrzucona' }).check();
  await page.getByLabel('Komentarz').fill('Ocena ręczna — usługi AI niedostępne w czasie zgłoszenia.');
  await page.getByRole('button', { name: 'Zapisz decyzję' }).click();
  await expect(page.getByText('Decyzja końcowa')).toBeVisible();
  await expect(page.locator('app-status-badge')).toContainText('Zdecydowana');
});
