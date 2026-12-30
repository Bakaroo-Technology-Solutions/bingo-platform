import { useTranslation } from "react-i18next";

export function parseDecimalMinorUnits(value: string | number, scale = 2): bigint | null {
  const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(String(value).trim());
  if (!match || (match[3]?.length ?? 0) > scale) return null;
  const whole = BigInt(match[2]);
  const fraction = BigInt((match[3] ?? "").padEnd(scale, "0") || "0");
  const magnitude = whole * 10n ** BigInt(scale) + fraction;
  return match[1] === "-" ? -magnitude : magnitude;
}

export function compareDecimalAmounts(left: string | number, right: string | number, scale = 2) {
  const leftUnits = parseDecimalMinorUnits(left, scale);
  const rightUnits = parseDecimalMinorUnits(right, scale);
  if (leftUnits === null || rightUnits === null) return null;
  return leftUnits < rightUnits ? -1 : leftUnits > rightUnits ? 1 : 0;
}

export function isDecimalAmountAtLeast(value: string | number, minimum: string | number, scale = 2) {
  const comparison = compareDecimalAmounts(value, minimum, scale);
  return comparison !== null && comparison >= 0;
}

export function isValidMoneyInput(value: string | number, allowNegative = false) {
  const sign = allowNegative ? "-?" : "";
  return new RegExp(`^${sign}\\d{1,17}(?:\\.\\d{1,2})?$`).test(
    String(value).trim(),
  );
}

export function minorUnitsToDecimal(value: number | bigint) {
  const units = BigInt(value);
  const negative = units < 0n;
  const magnitude = negative ? -units : units;
  return `${negative ? "-" : ""}${magnitude / 100n}.${String(magnitude % 100n).padStart(2, "0")}`;
}

function formatNumericAmount(
  amount: string | number | null | undefined,
  locale: string,
  minimumFractionDigits = 0,
) {
  const match =
    amount == null ? null : /^(-?)(\d+)(?:\.(\d+))?$/.exec(String(amount).trim());
  if (!match || (match[3]?.length ?? 0) > 2) return null;

  const integer = BigInt(`${match[1]}${match[2]}`);
  const fraction = (match[3] ?? "").padEnd(minimumFractionDigits, "0");
  const numberFormat = new Intl.NumberFormat(locale);
  const integerText = numberFormat.format(
    integer === 0n && match[1] === "-" ? -0 : integer,
  );
  if (!fraction) return integerText;
  const decimal =
    numberFormat.formatToParts(1.1).find((part) => part.type === "decimal")
      ?.value ?? ".";
  const fractionText = new Intl.NumberFormat(locale, {
    useGrouping: false,
    minimumIntegerDigits: fraction.length,
    maximumFractionDigits: 0,
  }).format(Number(fraction));

  return `${integerText}${decimal}${fractionText}`;
}

export function formatCurrencyAmount(
  amount: string | number | null | undefined,
  currency: string | null | undefined,
  locale: string,
  unavailable = "—",
) {
  const formattedAmount = formatNumericAmount(amount, locale);
  if (formattedAmount == null) return unavailable;
  const code = currency?.trim();
  return code ? `${formattedAmount} ${code}` : formattedAmount;
}

export function formatAmount(
  amount: string | number | null | undefined,
  locale: string,
  unavailable: string,
) {
  const formattedAmount = formatNumericAmount(amount, locale, 2);
  return formattedAmount == null ? unavailable : `ETB ${formattedAmount}`;
}

export function useAdminCurrencyFormatter() {
  const { i18n } = useTranslation();
  const locale = i18n.resolvedLanguage ?? i18n.language;
  return (
    amount: string | number | null | undefined,
    currency: string | null | undefined,
    unavailable?: string,
  ) => formatCurrencyAmount(amount, currency, locale, unavailable);
}
