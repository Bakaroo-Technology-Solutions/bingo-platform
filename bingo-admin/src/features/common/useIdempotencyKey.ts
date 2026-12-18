import { useCallback, useEffect, useRef } from 'react';

interface RetainedKey {
  value: string | null;
  intent?: string;
}

function loadKey(storageKey?: string): RetainedKey {
  if (!storageKey) return { value: null };
  const stored = sessionStorage.getItem(storageKey);
  if (!stored) return { value: null };
  try {
    const parsed = JSON.parse(stored) as { key?: unknown; intent?: unknown };
    if (typeof parsed.key === 'string') {
      return { value: parsed.key, intent: typeof parsed.intent === 'string' ? parsed.intent : undefined };
    }
  } catch {
    // Existing callers stored the UUID directly; continue to honor it.
  }
  return { value: stored };
}

function saveKey(storageKey: string | undefined, retained: RetainedKey): void {
  if (!storageKey || !retained.value) return;
  sessionStorage.setItem(storageKey, retained.intent === undefined
    ? retained.value
    : JSON.stringify({ key: retained.value, intent: retained.intent }));
}

export function useIdempotencyKey(storageKey?: string) {
  const keyRef = useRef<{ storageKey?: string } & RetainedKey>({
    storageKey,
    ...loadKey(storageKey),
  });

  useEffect(() => {
    keyRef.current = { storageKey, ...loadKey(storageKey) };
  }, [storageKey]);

  const getKey = useCallback((intent?: string) => {
    if (!keyRef.current.value || (intent !== undefined && keyRef.current.intent !== intent)) {
      keyRef.current.value = crypto.randomUUID();
      keyRef.current.intent = intent;
      saveKey(storageKey, keyRef.current);
    }
    return keyRef.current.value;
  }, [storageKey]);

  const resetKey = useCallback(() => {
    keyRef.current.value = null;
    if (storageKey) sessionStorage.removeItem(storageKey);
  }, [storageKey]);

  return { getKey, resetKey };
}
