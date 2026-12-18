import { defineConfig, type ProxyOptions } from 'vite';

// This config is used only by frontend-local.sh, never by deployed builds.
const target = process.env.ADMIN_PREVIEW_API_TARGET;
const approvedTargets = new Set([
  'https://api.test.bingo.bakaroo.com',
  'https://api.bingo.bakaroo.com',
]);
if (!target || !approvedTargets.has(target)) {
  throw new Error('ADMIN_PREVIEW_API_TARGET must be an approved Bingo API origin');
}

function apiProxy(webSocket = false): ProxyOptions {
  return {
    target,
    changeOrigin: true,
    ws: webSocket,
    configure(proxy) {
      // The browser talks same-origin to this loopback proxy. Its local Origin
      // is not an upstream API origin; omit it rather than broadening API CORS.
      proxy.on('proxyReq', (request) => request.removeHeader('origin'));
      proxy.on('proxyReqWs', (request) => request.removeHeader('origin'));
    },
  };
}

export default defineConfig({
  preview: {
    host: '127.0.0.1',
    strictPort: true,
    proxy: {
      '^/api(?:/|$)': apiProxy(),
      '^/ws(?:/|$)': apiProxy(true),
    },
  },
});
