import { defineConfig, devices } from '@playwright/test';
import path from 'node:path';

const baseURL = process.env.BINGO_E2E_ADMIN_URL ?? 'http://127.0.0.1:5174';
const runId = process.env.BINGO_E2E_RUN_ID ?? `QA_ADMIN_${new Date().toISOString().replace(/[:.]/g, '-')}`;
if (!/^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/.test(runId)) {
  throw new Error('BINGO_E2E_RUN_ID contains unsupported characters');
}
process.env.BINGO_E2E_RUN_ID = runId;
const qaRunRoot = path.resolve(process.cwd(), '..', 'test-results', 'qa-runs');
const configuredRunDirectory = process.env.BINGO_QA_RUN_DIR;
const parentRunId = process.env.BINGO_E2E_PARENT_RUN_ID;
if (parentRunId && !/^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/.test(parentRunId)) {
  throw new Error('BINGO_E2E_PARENT_RUN_ID contains unsupported characters');
}
const runDirectory = path.resolve(
  configuredRunDirectory && configuredRunDirectory.trim()
    ? configuredRunDirectory
    : parentRunId
      ? path.join(qaRunRoot, parentRunId, 'web', 'admin', runId)
      : path.join(qaRunRoot, runId, 'web', 'admin'),
);
const runDirectoryRelative = path.relative(qaRunRoot, runDirectory);
if (runDirectoryRelative === '..' ||
    runDirectoryRelative.startsWith(`..${path.sep}`) ||
    path.isAbsolute(runDirectoryRelative)) {
  throw new Error('BINGO_QA_RUN_DIR must remain beneath test-results/qa-runs');
}
const localAdminServer = process.env.BINGO_E2E_ADMIN_URL ? undefined : {
  command: 'npm run dev -- --host 127.0.0.1 --port 5174 --strictPort',
  url: baseURL,
  reuseExistingServer: false,
  timeout: 60_000,
  env: { VITE_API_BASE_URL: 'http://127.0.0.1:1' },
};

export default defineConfig({
  testDir: './tests/e2e',
  webServer: localAdminServer,
  timeout: 120_000,
  expect: {
    timeout: 10_000,
  },
  fullyParallel: false,
  retries: 0,
  reporter: [['list']],
  outputDir: path.join(runDirectory, 'playwright'),
  use: {
    baseURL,
    trace: 'off',
    screenshot: 'off',
    video: 'off',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
});
