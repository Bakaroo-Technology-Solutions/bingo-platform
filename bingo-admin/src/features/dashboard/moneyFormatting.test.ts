import { describe, expect, it } from "vitest";
import { formatAmount, formatCurrencyAmount } from "../../utils/moneyFormatting";

describe("dashboard BigDecimal formatting", () => {
  it("preserves integer and fractional digits without converting the amount to Number", () => {
    expect(formatAmount("99999999999999999.99", "en-US", "Unavailable")).toBe(
      "ETB 99,999,999,999,999,999.99",
    );
  });

  it("pads whole ETB amounts to two fractional digits", () => {
    expect(formatAmount("125", "en-US", "Unavailable")).toBe("ETB 125.00");
  });

  it("preserves the minus sign for negative amounts below one ETB", () => {
    expect(formatAmount("-0.50", "en-US", "Unavailable")).toBe("ETB -0.50");
  });

  it("groups currency amounts using the selected locale", () => {
    expect(formatCurrencyAmount("12345.6", "ETB", "en-US")).toBe(
      "12,345.6 ETB",
    );
    expect(formatCurrencyAmount("12345.6", "ETB", "de-DE")).toBe(
      "12.345,6 ETB",
    );
    expect(formatCurrencyAmount("125.00", "ETB", "en-US")).toBe("125.00 ETB");
    expect(formatCurrencyAmount(125, "ETB", "en-US")).toBe("125 ETB");
  });
});
