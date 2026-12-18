import { useTranslation } from "react-i18next";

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
