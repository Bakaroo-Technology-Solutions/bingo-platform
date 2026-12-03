import { describe, expect, it } from "vitest";
import { canCancelSession } from "./sessionCancellation";

describe("session cancellation eligibility", () => {
  it("allows no-draw sessions without tickets or tickets with refund support", () => {
    expect(canCancelSession({ state: "OPEN", drawCount: 0, ticketCount: 0 })).toBe(true);
    expect(canCancelSession({ state: "STARTED", drawCount: 0, ticketCount: 2, payoutsEnabled: true })).toBe(true);
  });

  it("blocks cancellation after a draw or when ticket refunds are unavailable", () => {
    expect(canCancelSession({ state: "OPEN", drawCount: 0, ticketCount: 2, payoutsEnabled: false })).toBe(false);
    expect(canCancelSession({ state: "STARTED", drawCount: 1, ticketCount: 0, payoutsEnabled: true })).toBe(false);
    expect(canCancelSession({ state: "CLOSED", drawCount: 0, ticketCount: 0 })).toBe(false);
  });
});
