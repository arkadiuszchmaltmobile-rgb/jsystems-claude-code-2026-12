import { expect, Page } from '@playwright/test';
import path from 'node:path';

/** Real device photos from the repository (assets/example-images/README.md: used as they are). */
export const PHOTO = {
  laptop1: path.resolve(__dirname, '../../../assets/example-images/laptop-1.png'),
  laptop2: path.resolve(__dirname, '../../../assets/example-images/laptop-2.webp'),
};

export interface NewCase {
  type: 'Reklamacja' | 'Zwrot';
  orderId: string;
  /** Polish label of the reason category as shown in the form. */
  reason: string;
  description?: string;
  photo: string;
}

/** Fills the case form like a support agent (order lookup fills product data), submits and waits for the case page. */
export async function submitCase(page: Page, c: NewCase): Promise<string> {
  await page.goto('/sprawy/nowa');
  await page.getByRole('radio', { name: c.type }).or(page.getByRole('button', { name: c.type, exact: true })).first().click();
  const order = page.getByLabel('Numer zamówienia');
  await order.fill(c.orderId);
  await order.blur();
  await expect(page.getByLabel('Nazwa modelu')).not.toHaveValue('', { timeout: 15_000 });
  await page.getByRole('combobox', { name: 'Kategoria powodu' }).click();
  await page.getByRole('option', { name: c.reason, exact: true }).click();
  if (c.description) {
    await page.getByLabel('Opis').fill(c.description);
  }
  await page.getByLabel('Zdjęcie urządzenia').setInputFiles(c.photo);
  await page.getByRole('button', { name: 'Oceń sprawę' }).click();
  await expect(page.getByText('Trwa ocena sprawy…')).toBeVisible();
  await page.waitForURL(/\/sprawy\/(?!nowa)[^/]+$/, { timeout: 200_000 });
  return page.url().split('/').pop()!;
}

/** Waits until the pipeline is finished and the first assistant message is complete. */
export async function waitForEvaluation(page: Page): Promise<void> {
  await expect(page.locator('app-status-badge')).not.toContainText('W trakcie oceny', { timeout: 200_000 });
  await expect(page.locator('.bubble--assistant').first()).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText('Asystent pisze…')).toBeHidden({ timeout: 120_000 });
}

/** English UI words that must not appear in the Polish UI (ADR-003 TAC-003-05). */
const ENGLISH_UI_WORDS = [
  'Submit', 'Cancel', 'Loading', 'Save', 'Send', 'Delete', 'Remove', 'Retry', 'Error', 'Search', 'Close',
  'Next', 'Previous', 'Items per page', 'Choose file', 'No data', 'Confirm', 'Back', 'Required', 'Upload',
];

/** Visible UI chrome text, without user-entered and model-generated content (chat bubbles, analytics answers). */
export async function englishUiWords(page: Page): Promise<string[]> {
  const text = await page.evaluate(() => {
    const clone = document.body.cloneNode(true) as HTMLElement;
    clone.querySelectorAll('.bubble, textarea, input, code, .mat-mdc-table td').forEach((e) => e.remove());
    return clone.innerText;
  });
  return ENGLISH_UI_WORDS.filter((w) => new RegExp(`\\b${w}\\b`).test(text));
}
