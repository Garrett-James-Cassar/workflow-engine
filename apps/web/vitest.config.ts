import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: { poolOptions: { forks: { minForks: 1, maxForks: 2 }, threads: { minThreads: 1, maxThreads: 2 } }, include: ['src/**/*.test.ts'], environment: 'node' }
});
