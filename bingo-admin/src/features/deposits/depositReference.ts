export function maskPaymentReference(reference: string): string {
  const visibleSuffix = reference.slice(-4);
  return `${"*".repeat(Math.max(0, reference.length - 4))}${visibleSuffix}`;
}
