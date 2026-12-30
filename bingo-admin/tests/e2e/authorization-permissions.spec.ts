import { expect, test } from '@playwright/test';

const broadcastManager = {
  id: 41,
  displayName: 'Broadcast Manager',
  email: 'broadcast-manager@example.invalid',
  phoneNumber: null,
  roles: [],
  identityType: 'STAFF',
  effectivePermissions: ['NOTIFICATION_BROADCAST_MANAGE'],
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00.000Z',
  updatedAt: '2026-01-01T00:00:00.000Z',
};

async function seedSession(page: import('@playwright/test').Page, permissions: string[]) {
  await page.route('**/api/v1/auth/me', route => route.fulfill({
    json: { user: { ...broadcastManager, effectivePermissions: permissions } },
  }));
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem('bingo-admin-session', JSON.stringify({
      accessToken: 'synthetic-authorization-test-token',
      tokenType: 'Bearer',
      user,
    }));
  }, { user: { ...broadcastManager, effectivePermissions: permissions } });
}

test('broadcast-only staff can use broadcast navigation and direct routes without player-app data', async ({ page }) => {
  let messageRequests = 0;
  let bannerRequests = 0;
  await seedSession(page, ['NOTIFICATION_BROADCAST_MANAGE']);
  await page.route('**/api/v1/admin/player-app/messages', route => {
    messageRequests += 1;
    return route.fulfill({ json: [] });
  });
  await page.route('**/api/v1/admin/player-app/banners', route => {
    bannerRequests += 1;
    return route.fulfill({ json: [] });
  });

  await page.goto('/notifications/broadcasts');

  await expect(page.getByRole('heading', { name: 'Broadcasts' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Create broadcast' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Broadcasts' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Player app' })).toHaveCount(0);
  await expect.poll(() => messageRequests).toBe(1);
  expect(bannerRequests).toBe(0);
});

test('staff without broadcast permission are denied direct routes without requesting message data', async ({ page }) => {
  let messageRequests = 0;
  await seedSession(page, ['SUPPORT_TICKET_VIEW']);
  await page.route('**/api/v1/admin/player-app/messages', route => {
    messageRequests += 1;
    return route.fulfill({ json: [] });
  });

  await page.goto('/notifications/broadcasts');

  await expect(page.getByText('Access denied')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
  expect(messageRequests).toBe(0);
});
