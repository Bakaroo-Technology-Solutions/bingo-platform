import { defineConfig, devices } from '@playwright/test';

const baseURL = process.env.BINGO_E2E_ADMIN_URL ?? 'http://127.0.0.1:5174';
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
