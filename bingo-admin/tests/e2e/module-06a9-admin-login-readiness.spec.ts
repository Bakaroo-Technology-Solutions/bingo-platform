import { expect, test } from '@playwright/test';
import { loginAdmin, qaBaseUrls } from './support/qaHelpers';

test('Admin login readiness', async ({ page }) => {
  await loginAdmin(page);

  const session = await page.evaluate(() => {
    return JSON.parse(sessionStorage.getItem('bingo-admin-session') ?? '{}') as { accessToken?: string };
  });
  expect(session.accessToken).toBeTruthy();
  const response = await page.request.get(
    `${qaBaseUrls().backend}/api/v1/admin/dashboard/metrics`,
    { headers: { Authorization: `Bearer ${session.accessToken}` } },
  );
  expect(response.ok()).toBeTruthy();
  expect(await response.json()).toHaveProperty('activePlayers');
});
