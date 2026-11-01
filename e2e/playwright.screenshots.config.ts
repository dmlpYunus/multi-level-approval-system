import { defineConfig } from '@playwright/test';
import tests from './playwright.config';

/** The README's screenshots (npm run screenshots), taken from the running stack the way the tests drive it. */
export default defineConfig({
  ...tests,
  testDir: './screenshots',
  reporter: [['list']]
});
