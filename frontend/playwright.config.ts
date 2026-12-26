import { defineConfig, devices } from '@playwright/test'

// On a failure Playwright saves a text copy of the page, and that includes the value of password inputs.
// e2e/support.ts removes a second copy that this setting does not cover.
process.env.PLAYWRIGHT_NO_COPY_PROMPT = '1'

export default defineConfig({
  testDir: './e2e',
  globalSetup: './e2e/wakeServer.ts',
  // Only plain text in the terminal: report files would keep more than the test names.
  reporter: 'list',
  timeout: 60_000,
  expect: { timeout: 15_000 },
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:5173',
    trace: 'off',
    video: 'off',
    screenshot: 'off',
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    { name: 'firefox', use: { ...devices['Desktop Firefox'] } },
    { name: 'webkit', use: { ...devices['Desktop Safari'] } },
  ],
})
