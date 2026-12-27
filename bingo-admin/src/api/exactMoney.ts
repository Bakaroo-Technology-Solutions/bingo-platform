const EXACT_SUFFIX = "Exact";

export function preferExactMoneyFields(value: unknown): unknown {
  if (Array.isArray(value)) {
    value.forEach((item, index) => {
      value[index] = preferExactMoneyFields(item);
    });
    return value;
  }
  if (value == null || typeof value !== "object") return value;

  const object = value as Record<string, unknown>;
  for (const [key, exact] of Object.entries(object)) {
    if (key.endsWith(EXACT_SUFFIX)) {
      object[key.slice(0, key.length - EXACT_SUFFIX.length)] = exact;
    }
  }
  for (const [key, child] of Object.entries(object)) {
    if (!key.endsWith(EXACT_SUFFIX)) object[key] = preferExactMoneyFields(child);
  }
  return object;
}
