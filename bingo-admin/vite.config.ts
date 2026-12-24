import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import { loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'VITE_')
  const apiTarget = env.VITE_API_BASE_URL || 'http://localhost:8080'

  return {
    plugins: [react()],
    server: {
      proxy: {
        '/api': {
          target: apiTarget,
          changeOrigin: true,
        },
      },
    },
    build: {
      rollupOptions: {
        output: {
          // Keep the large shared router runtime cacheable separately from the
          // application entry. Individual Admin pages are already lazy routes.
          manualChunks(id) {
            if (/[\\/]node_modules[\\/]react-router[\\/]/.test(id)) return 'router-vendor'
          },
        },
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
      include: ['src/**/*.test.ts', 'src/**/*.test.tsx'],
      exclude: ['tests/e2e/**'],
      testTimeout: 20000,
      maxWorkers: 3,
      coverage: {
        provider: 'v8',
        reporter: ['text', 'lcov'],
        include: ['src/components/**/*.{ts,tsx}'],
        thresholds: {
          perFile: true,
          statements: 90,
          lines: 90,
        },
      },
    },
  }
})
