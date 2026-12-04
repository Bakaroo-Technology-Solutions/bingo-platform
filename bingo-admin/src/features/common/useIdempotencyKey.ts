import { useCallback, useEffect, useRef } from 'react';

export function useIdempotencyKey(storageKey?: string) {
  const keyRef = useRef<{ storageKey?: string; value: string | null }>({
    storageKey,
    value: storageKey ? sessionStorage.getItem(storageKey) : null,
  });

  useEffect(() => {
    keyRef.current = { storageKey, value: storageKey ? sessionStorage.getItem(storageKey) : null };
  }, [storageKey]);

  const getKey = useCallback(() => {
    if (!keyRef.current.value) {
      keyRef.current.value = crypto.randomUUID();
      if (storageKey) sessionStorage.setItem(storageKey, keyRef.current.value);
    }
    return keyRef.current.value;
  }, [storageKey]);

  const resetKey = useCallback(() => {
    keyRef.current.value = null;
    if (storageKey) sessionStorage.removeItem(storageKey);
  }, [storageKey]);

  return { getKey, resetKey };
}
