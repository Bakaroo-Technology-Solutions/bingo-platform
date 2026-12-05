import { describe, expect, it } from "vitest";
import { canCancelSession, sessionCancellationResult } from "./sessionCancellation";

describe("session cancellation eligibility", () => {
  it("allows undrawn sessions with or without sold tickets", () => {
    expect(canCancelSession({ state: "OPEN", drawCount: 0, ticketCount: 0 })).toBe(true);
    expect(canCancelSession({ state: "STARTED", drawCount: 0, ticketCount: 2 })).toBe(true);
  });

  it("blocks cancellation after a draw or after the eligible session states", () => {
    expect(canCancelSession({ state: "STARTED", drawCount: 1, ticketCount: 0 })).toBe(false);
    expect(canCancelSession({ state: "CLOSED", drawCount: 0, ticketCount: 0 })).toBe(false);
  });

  it("reports the actual eligibility reason for screen messaging", () => {
    expect(sessionCancellationResult({ state: "STARTED", drawCount: 1, ticketCount: 0 }))
      .toEqual({ eligible: false, reason: "SESSION_ALREADY_DRAWN" });
    expect(sessionCancellationResult({ state: "CLOSED", drawCount: 0, ticketCount: 0 }))
      .toEqual({ eligible: false, reason: "SESSION_STATE_NOT_CANCELLABLE" });
  });
});
