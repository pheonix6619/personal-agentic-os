import { expect, test } from '@playwright/test';

test.describe('Personal Agentic OS Web PWA E2E', () => {
  test('owner bootstrap, composer Think/Tools/Clip/Personas controls, and health', async ({ page, request }) => {
    const health = await request.get('/health');
    expect(health.status()).toBe(200);
    const hJson = await health.json();
    expect(hJson.status).toBe('ok');

    await page.goto('/');
    await expect(page.getByRole('heading', { name: /Personal Agentic OS/i })).toBeVisible();

    await page.getByPlaceholder(/username/i).fill('e2e_owner');
    await page.getByPlaceholder(/^password/i).first().fill('StrongPass123!');
    const confirmInput = page.getByPlaceholder(/confirm/i);
    if (await confirmInput.isVisible()) {
      await confirmInput.fill('StrongPass123!');
    }
    await page.getByRole('button', { name: /create owner|sign up|register|initialize/i }).first().click();

    await expect(page.getByRole('textbox', { name: /message input/i })).toBeVisible({ timeout: 15_000 });
    await expect(page.getByRole('button', { name: 'Think' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Tools' })).toBeVisible();

    // Open Clip menu and verify Gallery, Camera, and PDF / Document options
    await page.getByRole('button', { name: /attach photo, camera, or pdf/i }).click();
    await expect(page.getByRole('button', { name: 'Photo Gallery' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Camera' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'PDF / Document' })).toBeVisible();

    // Open Personas modal and confirm persistence selection
    await page.getByTitle(/select persistent active persona/i).click();
    await expect(page.getByRole('dialog', { name: /select active persona/i })).toBeVisible();
    await page.getByRole('button', { name: 'Done' }).click();

    // Confirm no Clear button exists anywhere in the composer
    await expect(page.getByRole('button', { name: /^Clear$/i })).toHaveCount(0);
  });
});
