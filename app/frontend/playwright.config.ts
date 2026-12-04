import { defineConfig, devices } from '@playwright/test';

/**
 * E2E against the real stack (ADR-000 TAC-08): Spring Boot backend on 8080 with the real OpenRouter key from
 * ../../.env, Angular dev server on 4201. Nothing is mocked. Reuses servers that are already running.
 */
export default defineConfig({
  testDir: './e2e',
  testIgnore: '**/failure/**',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 240_000,
  expect: { timeout: 15_000 },
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }]],
  outputDir: 'test-results',
  use: {
    ...devices['Desktop Chrome'],
    baseURL: 'http://localhost:4201',
    locale: 'pl-PL',
    screenshot: 'on',
    trace: 'retain-on-failure',
  },
  webServer: [
    {
      command: '.\\mvnw.cmd -q spring-boot:run',
      cwd: '../backend',
      url: 'http://localhost:8080/actuator/health',
      reuseExistingServer: true,
      timeout: 240_000,
    },
    {
      command: 'npx ng serve --port 4201',
      url: 'http://localhost:4201',
      reuseExistingServer: true,
      timeout: 180_000,
    },
  ],
});
