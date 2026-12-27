import { expect, test } from '@playwright/test';

const backend = process.env.BINGO_E2E_BACKEND_URL ?? 'http://localhost:8081';
const adminEmail = process.env.BINGO_E2E_ADMIN_EMAIL ?? '';
const adminPassword = process.env.BINGO_E2E_ADMIN_PASSWORD ?? '';
const reviewerEmail = process.env.BINGO_E2E_REVIEWER_EMAIL ?? '';
const reviewerPassword = process.env.BINGO_E2E_REVIEWER_PASSWORD ?? '';

test('staff role onboarding requires independent approval and remains pending until activation', async ({
  page,
  browser,
  request,
}) => {
  test.skip(
    !adminEmail || !adminPassword || !reviewerEmail || !reviewerPassword,
    'Disposable requester and independent reviewer credentials are required.',
  );

  const login = await request.post(`${backend}/api/v1/admin/login`, {
    data: { email: adminEmail, password: adminPassword },
  });
  expect(login.status()).toBe(200);
  const adminSession = await login.json() as { accessToken: string };
  const suffix = `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  const email = `staff-onboarding-${suffix}@example.invalid`;
  const created = await request.post(`${backend}/api/v1/admin/users`, {
    data: { displayName: 'E2E Onboarding Staff', email, phoneNumber: null, status: 'PENDING' },
    headers: { Authorization: `Bearer ${adminSession.accessToken}` },
  });
  expect(created.status()).toBe(200);
  const target = await created.json() as { id: number };

  await page.goto('/login');
  await page.getByLabel('Email address').fill(adminEmail);
  await page.locator('input[name="password"]').fill(adminPassword);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
  await page.goto(`/admin-users/${target.id}`);
  await expect(page.getByText('Pending role assignment')).toBeVisible();

  await page.getByRole('button', { name: 'Manage roles' }).click();
  await page.getByRole('checkbox', { name: /Customer Support/ }).check();
  await page.getByRole('textbox', { name: 'Reason for role assignment' }).fill('Initial E2E onboarding role');
  await page.getByRole('button', { name: 'Save staff roles' }).click();
  await expect(page.getByText('Awaiting independent approval')).toBeVisible();

  const pendingTargetResponse = await request.get(`${backend}/api/v1/admin/users/${target.id}`, {
    headers: { Authorization: `Bearer ${adminSession.accessToken}` },
  });
  expect(pendingTargetResponse.status()).toBe(200);
  const pendingTarget = await pendingTargetResponse.json() as {
    status: string;
    onboardingState: string;
    staffRoles: string[];
  };
  expect(pendingTarget.status).toBe('PENDING');
  expect(pendingTarget.onboardingState).toBe('AWAITING_INDEPENDENT_APPROVAL');
  expect(pendingTarget.staffRoles).toEqual([]);

  const reviewerPage = await browser.newPage();
  await reviewerPage.goto('/login');
  await reviewerPage.getByLabel('Email address').fill(reviewerEmail);
  await reviewerPage.locator('input[name="password"]').fill(reviewerPassword);
  await reviewerPage.getByRole('button', { name: 'Sign in' }).click();
  await expect(reviewerPage.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
  await reviewerPage.goto('/staff-roles');
  const initialRequestCard = reviewerPage.locator('article')
    .filter({ hasText: email })
    .filter({ hasText: 'Initial E2E onboarding role' });
  await expect(initialRequestCard).toBeVisible();
  await initialRequestCard.getByRole('textbox', { name: 'Decision reason' })
    .fill('Independent initial role review passed');
  await initialRequestCard.getByRole('button', { name: 'Approve' }).click();
  await expect(initialRequestCard.getByText('APPROVED')).toBeVisible();

  await page.reload();
  await expect(page.getByText('Ready for activation')).toBeVisible();
  await page.getByRole('button', { name: 'Manage roles' }).click();
  await page.getByRole('checkbox', { name: /Finance Approver/ }).check();
  await page.getByRole('textbox', { name: 'Reason for role assignment' }).fill('Request finance approval duties');
  await page.getByRole('button', { name: 'Save staff roles' }).click();
  await expect(page.getByText('Awaiting independent approval')).toBeVisible();

  const approvedTargetResponse = await request.get(`${backend}/api/v1/admin/users/${target.id}`, {
    headers: { Authorization: `Bearer ${adminSession.accessToken}` },
  });
  expect(approvedTargetResponse.status()).toBe(200);
  const approvedTarget = await approvedTargetResponse.json() as {
    status: string;
    onboardingState: string;
    staffRoles: string[];
  };
  expect(approvedTarget.status).toBe('PENDING');
  expect(approvedTarget.onboardingState).toBe('AWAITING_INDEPENDENT_APPROVAL');
  expect(approvedTarget.staffRoles).toEqual(['CUSTOMER_SUPPORT']);

  await reviewerPage.reload();
  const financeRequestCard = reviewerPage.locator('article')
    .filter({ hasText: email })
    .filter({ hasText: 'Request finance approval duties' });
  await expect(financeRequestCard).toBeVisible();
  await financeRequestCard.getByRole('textbox', { name: 'Decision reason' })
    .fill('Independent finance role review passed');
  await financeRequestCard.getByRole('button', { name: 'Approve' }).click();
  await expect(financeRequestCard.getByText('APPROVED')).toBeVisible();

  const finalTargetResponse = await request.get(`${backend}/api/v1/admin/users/${target.id}`, {
    headers: { Authorization: `Bearer ${adminSession.accessToken}` },
  });
  expect(finalTargetResponse.status()).toBe(200);
  const finalTarget = await finalTargetResponse.json() as {
    status: string;
    onboardingState: string;
    staffRoles: string[];
  };
  expect(finalTarget.status).toBe('PENDING');
  expect(finalTarget.onboardingState).toBe('READY_FOR_ACTIVATION');
  expect(finalTarget.staffRoles).toEqual(expect.arrayContaining(['CUSTOMER_SUPPORT', 'FINANCE_APPROVER']));
  await reviewerPage.close();
});
