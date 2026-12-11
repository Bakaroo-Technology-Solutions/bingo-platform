export function formatAmount(
  amount: string | number | null | undefined,
  locale: string,
  unavailable: string,
) {
  const match = amount == null ? null : /^(-?)(\d+)(?:\.(\d+))?$/.exec(String(amount).trim());
  if (!match || (match[3]?.length ?? 0) > 2) return unavailable;
  const integer = BigInt(`${match[1]}${match[2]}`);
  const fraction = (match[3] ?? "").padEnd(2, "0");
  const numberFormat = new Intl.NumberFormat(locale);
  const integerText = numberFormat.format(integer);
  const decimal = numberFormat.formatToParts(1.1).find((part) => part.type === "decimal")?.value ?? ".";
  const fractionText = new Intl.NumberFormat(locale, {
    useGrouping: false,
    minimumIntegerDigits: 2,
    maximumFractionDigits: 0,
  }).format(Number(fraction));
  return `ETB ${integerText}${decimal}${fractionText}`;
}
