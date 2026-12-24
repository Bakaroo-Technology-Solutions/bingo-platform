import { useSyncExternalStore } from 'react';
import { applyLanguage, DEFAULT_LANGUAGE, resolvePreferredLanguage } from '../i18n';
import { queryClient } from './queryClient';

export interface AdminUserProfile {
  id: number;
  displayName: string;
  email?: string | null;
  phoneNumber: string | null;
  roles: "PLAYER"[];
  identityType?: "STAFF" | "PLAYER" | "MIGRATION_HOLD";
  staffRoles?: string[];
  effectivePermissions?: string[];
  status: string;
  createdAt: string;
  updatedAt: string;
  mustChangePassword?: boolean;
  preferredLanguage?: string;
  preferredCalendar?: string;
}

export interface AdminAuthSession {
  accessToken: string;
  tokenType: string;
  user: AdminUserProfile;
}

const SESSION_KEY = 'bingo-admin-session';
const SESSION_EVENT = 'bingo-admin-session-change';
const SESSION_SYNC_KEY = 'bingo-admin-session-sync';
const PERMISSION_REFRESH_EVENT = 'bingo-admin-permission-refresh';
let cachedSessionRaw: string | null = null;
let cachedSessionValue: AdminAuthSession | null = null;
let sessionExpiredPending = false;
let permissionRefreshRequestedToken: string | null = null;
let sessionSyncSequence = 0;

function isAdminAuthSession(value: unknown): value is AdminAuthSession {
  if (typeof value !== 'object' || value === null) return false;
  const candidate = value as Partial<AdminAuthSession>;
  const user = candidate.user;
  return typeof candidate.accessToken === 'string' && candidate.accessToken.length > 0 &&
    candidate.tokenType === 'Bearer' && typeof user === 'object' && user !== null &&
    Number.isSafeInteger(user.id) && (user.id ?? 0) > 0 &&
    user.identityType === 'STAFF' &&
    Array.isArray(user.roles) && user.roles.every((role) => typeof role === 'string');
}

function emitChange() {
  window.dispatchEvent(new Event(SESSION_EVENT));
}

function clearPrivateQueryCache() {
  void queryClient.cancelQueries();
  queryClient.clear();
}

function broadcastSessionClear(expired: boolean) {
  try {
    sessionSyncSequence += 1;
    window.localStorage.setItem(
      SESSION_SYNC_KEY,
      `clear:${expired ? '1' : '0'}:${Date.now()}:${sessionSyncSequence}`,
    );
  } catch (error) {
    console.warn('Could not notify other Admin tabs about session invalidation.', error);
  }
}

window.addEventListener('storage', (event) => {
  if (event.key !== SESSION_SYNC_KEY || !event.newValue?.startsWith('clear:')) return;
  clearSession({ expired: event.newValue.startsWith('clear:1:'), broadcast: false });
});

export function readSession(): AdminAuthSession | null {
  let raw = window.sessionStorage.getItem(SESSION_KEY);
  if (raw === null) {
    // Migrate sessions created by older builds, then remove the persistent token copy.
    raw = window.localStorage.getItem(SESSION_KEY);
    if (raw !== null) {
      window.sessionStorage.setItem(SESSION_KEY, raw);
      window.localStorage.removeItem(SESSION_KEY);
    }
  }
  if (raw === cachedSessionRaw) {
    return cachedSessionValue;
  }

  cachedSessionRaw = raw;

  if (!raw) {
    cachedSessionValue = null;
    return null;
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!isAdminAuthSession(parsed)) {
      window.sessionStorage.removeItem(SESSION_KEY);
      window.localStorage.removeItem(SESSION_KEY);
      cachedSessionRaw = null;
      cachedSessionValue = null;
      return null;
    }
    cachedSessionValue = parsed;
    return cachedSessionValue;
  } catch {
    window.sessionStorage.removeItem(SESSION_KEY);
    window.localStorage.removeItem(SESSION_KEY);
    cachedSessionRaw = null;
    cachedSessionValue = null;
    return null;
  }
}

export function writeSession(session: AdminAuthSession): void {
  const previousSession = readSession();
  const permissionsChanged = previousSession != null &&
    JSON.stringify([...(previousSession.user.effectivePermissions ?? [])].sort()) !==
      JSON.stringify([...(session.user.effectivePermissions ?? [])].sort());
  const sessionReplaced = previousSession == null ||
    previousSession.user.id !== session.user.id ||
    previousSession.accessToken !== session.accessToken;
  if (sessionReplaced || permissionsChanged) clearPrivateQueryCache();
  if (sessionReplaced) permissionRefreshRequestedToken = null;
  window.sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
  window.localStorage.removeItem(SESSION_KEY);
  cachedSessionRaw = JSON.stringify(session);
  cachedSessionValue = session;
  sessionExpiredPending = false;
  // The backend-stored preference is authoritative for the signed-in account.
  applyLanguage(resolvePreferredLanguage(session.user.preferredLanguage));
  emitChange();
}

export function clearSession(options: { expired?: boolean; broadcast?: boolean } = {}): void {
  clearPrivateQueryCache();
  window.sessionStorage.removeItem(SESSION_KEY);
  window.localStorage.removeItem(SESSION_KEY);
  for (let index = window.sessionStorage.length - 1; index >= 0; index -= 1) {
    const key = window.sessionStorage.key(index);
    if (key?.startsWith('admin-list-search:') || key?.startsWith('admin-list-state:')) window.sessionStorage.removeItem(key);
  }
  cachedSessionRaw = null;
  cachedSessionValue = null;
  permissionRefreshRequestedToken = null;
  sessionExpiredPending = options.expired === true;
  // Unauthenticated screens always render in English; the account's saved
  // preference stays untouched in the backend.
  applyLanguage(DEFAULT_LANGUAGE);
  emitChange();
  if (options.broadcast !== false) broadcastSessionClear(options.expired === true);
}

export function consumeSessionExpired(): boolean {
  const expired = sessionExpiredPending;
  sessionExpiredPending = false;
  return expired;
}

export function useSession(): AdminAuthSession | null {
  return useSyncExternalStore(
    (onStoreChange) => {
      window.addEventListener(SESSION_EVENT, onStoreChange);
      return () => {
        window.removeEventListener(SESSION_EVENT, onStoreChange);
      };
    },
    readSession,
    readSession,
  );
}

export function hasPermission(user: AdminUserProfile | null | undefined, permission: string): boolean {
  return user?.effectivePermissions?.includes(permission) === true;
}

export function subscribeToPermissionRefresh(listener: () => void): () => void {
  window.addEventListener(PERMISSION_REFRESH_EVENT, listener);
  return () => window.removeEventListener(PERMISSION_REFRESH_EVENT, listener);
}

export function requestPermissionRefresh(): void {
  const token = readSession()?.accessToken;
  if (!token || permissionRefreshRequestedToken === token) return;
  permissionRefreshRequestedToken = token;
  window.dispatchEvent(new Event(PERMISSION_REFRESH_EVENT));
}
