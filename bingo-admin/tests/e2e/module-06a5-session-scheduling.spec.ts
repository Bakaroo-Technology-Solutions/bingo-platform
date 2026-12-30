import { expect, test, type Page } from '@playwright/test';
import { mkdir, rename, writeFile } from 'node:fs/promises';
import path from 'node:path';

const runtimeEnv = (globalThis as any)['process']?.env ?? {};
const backendBaseUrl = runtimeEnv.BINGO_E2E_BACKEND_URL;
const adminEmail = runtimeEnv.BINGO_E2E_ADMIN_EMAIL;
const adminPassword = runtimeEnv.BINGO_E2E_ADMIN_PASSWORD;
const runId = runtimeEnv.BINGO_E2E_RUN_ID ?? `QA_M06A5_${new Date().toISOString().replace(/[:.]/g, '-')}`;
const parentRunId = runtimeEnv.BINGO_E2E_PARENT_RUN_ID;
const manifestPath = runtimeEnv.BINGO_E2E_MANIFEST_PATH;
const rawEvidenceBasePath = runtimeEnv.BINGO_E2E_RAW_EVIDENCE_BASE_PATH;

function requireSetting(value: unknown, name: string): string {
  if (typeof value !== 'string' || !value.trim()) {
    throw new Error(`${name} must be set in the normal local QA terminal`);
  }
  return value;
}

async function saveManifest(record: Record<string, unknown>, destination: string) {
  const temporary = `${destination}.${process.pid}.tmp`;
  await writeFile(temporary, `${JSON.stringify(record, null, 2)}\n`, 'utf8');
  await rename(temporary, destination);
}

async function login(page: Page, responseEvidence: Array<Record<string, unknown>>) {
  await page.goto('/login');
  await page.getByLabel('Email address').fill(requireSetting(adminEmail, 'BINGO_E2E_ADMIN_EMAIL'));
  await page.locator('input[name="password"]').fill(requireSetting(adminPassword, 'BINGO_E2E_ADMIN_PASSWORD'));
  const loginResponsePromise = page.waitForResponse((response) =>
    response.request().method() === 'POST' && /\/api\/v1\/admin\/login$/.test(response.url()),
  );
  await page.getByRole('button', { name: 'Sign in' }).click();
  const loginResponse = await loginResponsePromise;
  expect(loginResponse.status(), `Admin login returned HTTP ${loginResponse.status()}`).toBe(200);
  const loginEvidence = responseEvidence.find((entry) =>
    entry.method === 'POST' && entry.path === '/api/v1/admin/login',
  );
  expect(loginEvidence?.correlationId, 'Admin login response must include a correlation ID').toBeTruthy();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
}

function localDateTimeAfter(minutes: number) {
  const date = new Date(Date.now() + minutes * 60_000);
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

test('Module 06A-5 schedules and transitions one new isolated QA session', async ({ page }) => {
  const backend = new URL(requireSetting(backendBaseUrl, 'BINGO_E2E_BACKEND_URL'));
  expect(backend.hostname).toBe('127.0.0.1');
  expect(backend.port).toBe('8080');
  const parent = requireSetting(parentRunId, 'BINGO_E2E_PARENT_RUN_ID');
  const runManifest = requireSetting(manifestPath, 'BINGO_E2E_MANIFEST_PATH');
  const rawEvidenceBase = requireSetting(rawEvidenceBasePath, 'BINGO_E2E_RAW_EVIDENCE_BASE_PATH');
  const sessionName = `${runId}_SESSION`;
  const navigationEvidence: Array<Record<string, unknown>> = [];
  const responseEvidence: Array<Record<string, unknown>> = [];

  page.on('framenavigated', (frame) => {
    if (frame === page.mainFrame()) {
      navigationEvidence.push({
        path: new URL(frame.url()).pathname,
        observedAt: new Date().toISOString(),
      });
    }
  });
  page.on('response', (response) => {
    const url = new URL(response.url());
    if (url.origin !== backend.origin) return;
    responseEvidence.push({
      method: response.request().method(),
      path: url.pathname,
      status: response.status(),
      correlationId: response.headers()['x-correlation-id'] ?? null,
    });
  });

  await login(page, responseEvidence);
  await page.goto('/sessions');
  await expect(page.getByRole('heading', { name: 'Sessions' })).toBeVisible();
  await expect(page).toHaveURL(/\/sessions$/);
  const record: Record<string, unknown> = {
    runId,
    parentRunId: parent,
    backendBaseUrl: backend.origin,
    stage: 'authenticated-protected-route-rendered',
    navigationEvidence,
    responseEvidence,
    createdAt: new Date().toISOString(),
  };
  await mkdir(path.dirname(runManifest), { recursive: true });
  await saveManifest(record, runManifest);
  await page.screenshot({ path: `${rawEvidenceBase}-before.png`, fullPage: true });

  const evidenceBase = rawEvidenceBase;

  await page.getByRole('button', { name: 'New session' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Room').click();
  const roomOption = page.getByRole('option').filter({ hasText: /^QA\b/ }).first();
  await expect(roomOption, 'an existing active QA room is required; no room is created or modified by this test').toBeVisible();
  const roomName = (await roomOption.innerText()).trim();
  await roomOption.click();

  await dialog.getByLabel('Session name').fill(sessionName);
  await dialog.getByLabel('Scheduled start').fill(localDateTimeAfter(90));
  const createResponsePromise = page.waitForResponse((response) =>
    response.request().method() === 'POST' && /\/api\/v1\/admin\/rooms\/\d+\/sessions$/.test(response.url()),
  );
  await dialog.getByRole('button', { name: 'Create', exact: true }).click();
  const createResponse = await createResponsePromise;
  expect(createResponse.ok(), `session creation returned HTTP ${createResponse.status()}`).toBeTruthy();
  await expect(page).toHaveURL(/\/sessions\/\d+$/);
  await expect(page.getByText(sessionName)).toBeVisible();
  const sessionId = Number(new URL(page.url()).pathname.split('/').pop());
  expect(Number.isInteger(sessionId)).toBeTruthy();
  Object.assign(record, {
    stage: 'session-created',
    sessionId,
    sessionName,
    roomName,
    scheduledStartOffsetMinutes: 90,
    lastObservedState: 'OPEN',
    navigationEvidence,
    responseEvidence,
  });
  await saveManifest(record, runManifest);

  await page.goto('/sessions');
  const row = page.getByRole('row').filter({ hasText: sessionName });
  await expect(row).toHaveCount(1);
  await row.getByRole('button', { name: 'STARTED', exact: true }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await page.getByRole('button', { name: 'Confirm', exact: true }).click();
  await expect(row.getByText('STARTED')).toBeVisible();
  Object.assign(record, { stage: 'session-started', lastObservedState: 'STARTED' });
  await saveManifest(record, runManifest);

  await row.getByRole('button', { name: 'CANCELLED', exact: true }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await page.getByRole('button', { name: 'Confirm', exact: true }).click();
  await expect(row.getByText('CANCELLED')).toBeVisible();
  Object.assign(record, {
    stage: 'session-cancelled',
    lastObservedState: 'CANCELLED',
    completedAt: new Date().toISOString(),
    navigationEvidence,
    responseEvidence,
  });
  await saveManifest(record, runManifest);
  await page.screenshot({ path: `${evidenceBase}-after.png`, fullPage: true });
});
