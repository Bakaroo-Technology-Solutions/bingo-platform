import { describe, expect, it } from "vitest";
import { formatAmount } from "./moneyFormatting";

describe("dashboard BigDecimal formatting", () => {
  it("preserves integer and fractional digits without converting the amount to Number", () => {
    expect(formatAmount("99999999999999999.99", "en-US", "Unavailable")).toBe(
      "ETB 99,999,999,999,999,999.99",
    );
  });

  it("pads whole ETB amounts to two fractional digits", () => {
    expect(formatAmount("125", "en-US", "Unavailable")).toBe("ETB 125.00");
  });
});
