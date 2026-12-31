import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import { loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'VITE_')
  const environment = env.VITE_DEPLOY_ENVIRONMENT || 'dev'
  if (!['dev', 'qa', 'prod'].includes(environment)) {
    throw new Error('VITE_DEPLOY_ENVIRONMENT must be dev, qa, or prod')
  }
  if (environment !== 'dev' && !env.VITE_API_BASE_URL) {
    throw new Error('VITE_API_BASE_URL must be explicit outside dev')
  }
  const apiTarget = env.VITE_API_BASE_URL || 'http://localhost:8080'
  const productionApi = 'api.bingo.bakaroo.com'
  const qaApi = 'api.test.bingo.bakaroo.com'
  let apiHost: string
  try {
    apiHost = new URL(apiTarget).hostname.toLowerCase().replace(/\.$/, '')
  } catch {
    throw new Error('VITE_API_BASE_URL must be an absolute URL')
  }
  if (apiHost === productionApi && environment !== 'prod') {
    throw new Error('The production API requires VITE_DEPLOY_ENVIRONMENT=prod')
  }
  if (environment === 'prod' && apiHost !== productionApi) {
    throw new Error('Production Admin builds must use the production API')
  }
  if (apiHost === qaApi && environment !== 'qa') {
    throw new Error('The QA API requires VITE_DEPLOY_ENVIRONMENT=qa')
  }

  return {
    plugins: [react()],
    server: {
      host: '127.0.0.1',
      port: environment === 'qa' ? 5174 : 5173,
      strictPort: true,
      proxy: {
        '/api': {
          target: apiTarget,
          changeOrigin: true,
        },
        '/ws': {
          target: apiTarget,
          ws: true,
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
