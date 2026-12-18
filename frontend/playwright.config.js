import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  timeout: 45_000,
  use: {
    baseURL: process.env.AOS_E2E_URL || 'http://127.0.0.1:8000',
    headless: true,
  },
  webServer: process.env.AOS_E2E_URL
    ? undefined
    : {
        command: 'bash ./tests/start_e2e_server.sh',
        url: 'http://127.0.0.1:8000/health',
        reuseExistingServer: false,
        timeout: 30_000,
      },
});
