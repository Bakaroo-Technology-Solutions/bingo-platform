import { afterEach, describe, expect, it, vi } from 'vitest';
import i18n from '../i18n';
import { queryClient } from './queryClient';
import { clearSession, readSession, writeSession } from './session';

function buildSession(overrides: { accessToken?: string; preferredLanguage?: string; id?: number } = {}) {
  return {
    accessToken: overrides.accessToken ?? 'token-1',
    tokenType: 'Bearer',
    user: {
      id: overrides.id ?? 1,
      displayName: 'Admin',
      phoneNumber: '251911000001',
      roles: [],
      identityType: 'STAFF' as const,
      staffRoles: ['SYSTEM_ADMIN'],
      effectivePermissions: ['DASHBOARD_VIEW'],
      status: 'ACTIVE',
      createdAt: '2026-01-01T00:00:00.000Z',
      updatedAt: '2026-01-01T00:00:00.000Z',
      ...(overrides.preferredLanguage ? { preferredLanguage: overrides.preferredLanguage } : {}),
    },
  };
}

describe('session helpers', () => {
  afterEach(async () => {
    window.sessionStorage.clear();
    window.localStorage.removeItem('bingo-admin-session-sync');
    queryClient.clear();
    vi.restoreAllMocks();
    await i18n.changeLanguage('en');
  });

  it('reads and writes persisted sessions', () => {
    const session = buildSession();

    writeSession(session);
    expect(readSession()).toEqual(session);

    clearSession();
    expect(readSession()).toBeNull();
  });

  it('does not persist Admin tokens in localStorage', () => {
    writeSession(buildSession());
    expect(window.localStorage.getItem('bingo-admin-session')).toBeNull();
    expect(window.sessionStorage.getItem('bingo-admin-session')).not.toBeNull();
  });

  it('discards malformed or incomplete stored bearer sessions', () => {
    window.sessionStorage.setItem('bingo-admin-session', JSON.stringify({
      accessToken: 'stolen-shape',
      tokenType: 'Bearer',
      user: { id: 1, roles: [] },
    }));

    expect(readSession()).toBeNull();
    expect(window.sessionStorage.getItem('bingo-admin-session')).toBeNull();
  });

  it('migrates a prior persistent session to tab storage and removes its localStorage copy', () => {
    const session = buildSession();
    window.localStorage.setItem('bingo-admin-session', JSON.stringify(session));

    expect(readSession()).toEqual(session);
    expect(window.localStorage.getItem('bingo-admin-session')).toBeNull();
    expect(window.sessionStorage.getItem('bingo-admin-session')).not.toBeNull();
  });

  it('clears potentially personal list searches when the admin session ends', () => {
    window.sessionStorage.setItem('admin-list-search:players', 'player phone');
    window.sessionStorage.setItem('admin-list-state:deposits:page', '2');
    clearSession();
    expect(window.sessionStorage.getItem('admin-list-search:players')).toBeNull();
    expect(window.sessionStorage.getItem('admin-list-state:deposits:page')).toBeNull();
  });

  it('clears sensitive query data when the session is invalidated', () => {
    queryClient.setQueryData(['sensitive-report'], { rows: ['private'] });

    clearSession({ expired: true });

    expect(queryClient.getQueryData(['sensitive-report'])).toBeUndefined();
  });

  it('clears sensitive query data when refreshed permissions change', () => {
    const session = buildSession();
    writeSession(session);
    queryClient.setQueryData(['sensitive-report'], { rows: ['private'] });

    writeSession({
      ...session,
      user: { ...session.user, effectivePermissions: [] },
    });

    expect(queryClient.getQueryData(['sensitive-report'])).toBeUndefined();
    expect(readSession()?.user.effectivePermissions).toEqual([]);
  });

  it('clears a session when another browser tab broadcasts invalidation', () => {
    writeSession(buildSession());
    window.dispatchEvent(new StorageEvent('storage', {
      key: 'bingo-admin-session-sync',
      newValue: 'clear:1:123:1',
    }));

    expect(readSession()).toBeNull();
  });

  it('applies the saved account language on sign-in and returns to English on sign-out', () => {
    writeSession(buildSession({ preferredLanguage: 'am' }));
    expect(i18n.language).toBe('am');
    expect(document.documentElement.lang).toBe('am');

    clearSession();
    expect(i18n.language).toBe('en');
    expect(document.documentElement.lang).toBe('en');
  });

  it('keeps English after session expiry without touching the account preference server-side', () => {
    writeSession(buildSession({ preferredLanguage: 'am' }));
    clearSession({ expired: true });
    expect(i18n.language).toBe('en');
    expect(readSession()).toBeNull();
  });

  it('gives each signed-in account its own language on a shared browser', () => {
    writeSession(buildSession({ id: 1, accessToken: 'user-a', preferredLanguage: 'am' }));
    expect(i18n.language).toBe('am');

    clearSession();
    expect(i18n.language).toBe('en');

    // A second account with no saved preference stays in English.
    writeSession(buildSession({ id: 2, accessToken: 'user-b' }));
    expect(i18n.language).toBe('en');
  });

  it('defaults unsupported saved values to English', () => {
    writeSession(buildSession({ preferredLanguage: 'fr' }));
    expect(i18n.language).toBe('en');
  });
});
