import { defineConfig, devices } from '@playwright/test';

/**
 * Runs against a stack that is already up (docker compose up). The tests share its database, so they run one at a
 * time, and each one leaves every order it creates in a final state.
 */
export default defineConfig({
  testDir: './tests',
  workers: 1,
  forbidOnly: !!process.env.CI,
  reporter: process.env.CI ? [['github'], ['html', { open: 'never' }]] : [['list']],
  // live updates and the exchange's answer take a moment to arrive
  expect: { timeout: 10_000 },
  use: {
    baseURL: process.env.BASE_URL ?? 'http://localhost:4200',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure'
  },
  projects: [
    {
      name: 'chromium',
      // the installed Chrome locally; in CI the Chromium that `playwright install` downloads
      use: { ...devices['Desktop Chrome'], channel: process.env.CI ? undefined : 'chrome' }
    }
  ]
});
