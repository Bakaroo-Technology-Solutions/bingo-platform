import { describe, expect, it } from "vitest";
import { preferExactMoneyFields } from "./exactMoney";

describe("exact decimal API companions", () => {
  it("uses decimal strings while preserving legacy and nested response shapes", () => {
    const response = preferExactMoneyFields({
      amount: 9007199254740992,
      amountExact: "9007199254740993.01",
      entries: [
        { balanceAfter: 0.1, balanceAfterExact: "0.10" },
        { winningPrizeAmounts: { BINGO: 1 }, winningPrizeAmountsExact: { BINGO: "1.00" } },
      ],
    }) as {
      amount: string;
      entries: Array<Record<string, unknown>>;
    };

    expect(response.amount).toBe("9007199254740993.01");
    expect(response.entries[0].balanceAfter).toBe("0.10");
    expect(response.entries[1].winningPrizeAmounts).toEqual({ BINGO: "1.00" });
    expect(response.entries[1].winningPrizeAmountsExact).toEqual({ BINGO: "1.00" });
  });

  it("leaves legacy responses untouched when no exact companion is present", () => {
    const response = preferExactMoneyFields({ amount: 0.01 });
    expect(response).toEqual({ amount: 0.01 });
  });
});
