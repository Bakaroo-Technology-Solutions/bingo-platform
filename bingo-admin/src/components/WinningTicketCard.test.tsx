import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { WinningTicketCard } from "./WinningTicketCard";

afterEach(cleanup);

const ticket = {
  id: 42, sessionId: 15, ownerId: 17, publicTicketCode: "TK-15-EXAMPLE", operationId: "ticket-op",
  purchasedAt: "2026-10-20T00:00:00Z",
  grid: [[5, 17, 44, 52, 63], [4, 19, 58, 73, 75], [6, 21, 0, 57, 71], [2, 18, 36, 46, 62], [15, 16, 43, 47, 61]],
};
const claim = {
  id: 12, ticketId: 42, sessionId: 15, claimantId: 17, claimedPattern: "FOUR_CORNERS", status: "PENDING_REVIEW",
  serverValidationPassed: true, playerInitiated: false, winningDrawSequence: 20, serverValidationCode: "VALID", serverValidationMessage: "Validated", drawSequenceSnapshot: 20,
  calledNumbersSnapshot: [5, 63, 15, 61, 17], evidenceJson: null, operationId: "claim-op", reviewNote: null,
  reviewedBy: null, reviewedAt: null, entitlementId: null, prizeCreditEnabled: true,
  createdAt: "2026-10-20T00:00:00Z", updatedAt: "2026-10-20T00:00:00Z",
};

describe("WinningTicketCard", () => {
  it("highlights only the claimed four-corners pattern", () => {
    render(
      <WinningTicketCard t={(key) => key} ticket={ticket} claim={claim} />,
    );

    expect(screen.getByText("Winning pattern: Four corners")).toBeInTheDocument();
    expect(screen.getAllByLabelText(/Winning cells$/)).toHaveLength(4);
    expect(screen.getByLabelText("17, Called")).toBeInTheDocument();
    expect(screen.queryByLabelText("0, Winning cells")).not.toBeInTheDocument();
  });

  it("highlights full house, lines and configured shapes and labels other cells", () => {
    const patterns = ["FULL_HOUSE", "LINE", "TWO_LINES", "X_SHAPE", "T_SHAPE", "L_SHAPE", "POSTAGE_STAMP", "OUTER_FRAME", "UNKNOWN"];
    for (const claimedPattern of patterns) {
      const selectedClaim = { ...claim, claimedPattern, calledNumbersSnapshot: claimedPattern === "UNKNOWN" ? [] : Array.from({ length: 75 }, (_, i) => i + 1) };
      const { unmount } = render(<WinningTicketCard t={(key) => key} ticket={ticket} claim={selectedClaim} />);
      expect(screen.getByRole("grid")).toBeInTheDocument();
      expect(screen.getByLabelText("Free space")).toBeInTheDocument();
      if (claimedPattern === "UNKNOWN") expect(screen.getByLabelText("5, Not called")).toBeInTheDocument();
      else expect(screen.getAllByLabelText(/Winning cells$/).length).toBeGreaterThan(0);
      unmount();
    }
    render(<WinningTicketCard t={(key) => key} ticket={{ ...ticket, grid: [[1, 2], [3]] }} claim={{ ...claim, calledNumbersSnapshot: [] }} />);
    expect(screen.getByLabelText("1, Not called")).toBeInTheDocument();
    cleanup();
  });
});
