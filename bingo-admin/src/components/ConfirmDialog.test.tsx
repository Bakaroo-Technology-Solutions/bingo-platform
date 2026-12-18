import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ConfirmDialog } from "./ConfirmDialog";

afterEach(cleanup);

const props = {
  open: true,
  title: "Confirm action",
  description: "Review this action before continuing.",
  confirmLabel: "Confirm",
  cancelLabel: "Cancel",
  onCancel: vi.fn(),
  onConfirm: vi.fn(),
};

describe("ConfirmDialog", () => {
  it("uses the destructive color only for a destructive confirmation", () => {
    render(<ConfirmDialog {...props} destructive />);

    expect(screen.getByRole("button", { name: "Confirm" })).toHaveClass("MuiButton-containedError");
    expect(screen.getByRole("button", { name: "Cancel" })).not.toHaveClass("MuiButton-containedError");
  });

  it("uses the shared primary color for other confirmations", () => {
    render(<ConfirmDialog {...props} />);

    expect(screen.getByRole("button", { name: "Confirm" })).toHaveClass("MuiButton-containedPrimary");
  });
});
