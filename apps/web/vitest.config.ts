import { defineConfig } from 'vitest/config';

export default defineConfig({
  // The mock imports the engine's diagrams from ../../docs/workflows; Vitest 3 only loads files the server may serve.
  server: { fs: { allow: ['../..'] } },
  test: { poolOptions: { forks: { minForks: 1, maxForks: 2 }, threads: { minThreads: 1, maxThreads: 2 } }, include: ['src/**/*.test.ts'], environment: 'node' }
});
