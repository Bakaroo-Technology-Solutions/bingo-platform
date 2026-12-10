import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ProxyOptions } from 'vite';

vi.mock('vite', () => ({ defineConfig: (config: unknown) => config }));

afterEach(() => { vi.unstubAllEnvs(); vi.resetModules(); });

describe('isolated local preview proxy', () => {
  it.each([
    'https://api.test.bingo.bakaroo.com',
    'https://api.bingo.bakaroo.com',
  ])('forwards REST and WebSockets only to %s without a local Origin', async (target) => {
    vi.stubEnv('ADMIN_PREVIEW_API_TARGET', target);
    const { default: config } = await import('../../preview-local.config');
    expect(config.preview?.host).toBe('127.0.0.1');
    expect(config.preview?.strictPort).toBe(true);
    const proxies = config.preview!.proxy!;
    for (const [path, proxy] of Object.entries(proxies)) {
      const options = proxy as ProxyOptions;
      expect(options.target).toBe(target);
      expect(options.changeOrigin).toBe(true);
      expect(options.secure).not.toBe(false);
      expect(options.ws).toBe(path.includes('ws'));
      const listeners: Record<string, (request: { removeHeader: (name: string) => void }) => void> = {};
      const server = { on: vi.fn((event, callback) => { listeners[event] = callback; }) };
      options.configure!(server as never, options);
      for (const event of ['proxyReq', 'proxyReqWs']) {
        const request = { removeHeader: vi.fn() };
        listeners[event](request);
        expect(request.removeHeader).toHaveBeenCalledWith('origin');
      }
    }
  });

  it.each(['', 'http://api.bingo.bakaroo.com', 'https://unapproved.example'])('rejects target %s', async (target) => {
    vi.stubEnv('ADMIN_PREVIEW_API_TARGET', target);
    await expect(import('../../preview-local.config')).rejects.toThrow('approved Bingo API origin');
  });
});
