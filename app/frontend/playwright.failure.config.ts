import { defineConfig, devices } from '@playwright/test';

/**
 * Dedicated run for PRD 4.11 (ADR-000 TAC-08): a second backend on 8081 with a revoked OpenRouter key and its own
 * data directory, plus a dev server on 4202 proxying to it. The process environment variable overrides the key
 * from ../../.env, so every AI step fails for real.
 */
export default defineConfig({
  testDir: './e2e/failure',
  workers: 1,
  retries: 0,
  timeout: 180_000,
  expect: { timeout: 15_000 },
  reporter: [['list']],
  outputDir: 'test-results/failure',
  use: {
    ...devices['Desktop Chrome'],
    baseURL: 'http://localhost:4202',
    locale: 'pl-PL',
    screenshot: 'on',
    trace: 'retain-on-failure',
  },
  webServer: [
    {
      command: '.\\mvnw.cmd -q spring-boot:run',
      cwd: '../backend',
      url: 'http://localhost:8081/actuator/health',
      reuseExistingServer: false,
      timeout: 240_000,
      env: {
        SERVER_PORT: '8081',
        APP_DATA_DIR: './target/e2e-failure-data',
        OPENROUTER_API_KEY: 'sk-or-revoked-e2e-0000',
      },
    },
    {
      command: 'npx ng serve --port 4202 --proxy-config e2e/failure/proxy.failure.json',
      url: 'http://localhost:4202',
      reuseExistingServer: false,
      timeout: 180_000,
    },
  ],
});
