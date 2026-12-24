import { cleanup, fireEvent, render, screen } from "@testing-library/react";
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

  it("shows errors and disables actions while confirming", () => {
    render(<ConfirmDialog {...props} confirming error="Could not save" />);
    expect(screen.getByRole("alert")).toHaveTextContent("Could not save");
    expect(screen.getByRole("button", { name: "Cancel" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "..." })).toBeDisabled();
  });

  it("allows cancellation and confirmation when enabled", () => {
    const onCancel = vi.fn();
    const onConfirm = vi.fn();
    render(<ConfirmDialog {...props} onCancel={onCancel} onConfirm={onConfirm} disableConfirm />);
    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    expect(onCancel).toHaveBeenCalledOnce();
    expect(screen.getByRole("button", { name: "Confirm" })).toBeDisabled();
    cleanup();
    render(<ConfirmDialog {...props} onConfirm={onConfirm} />);
    fireEvent.click(screen.getByRole("button", { name: "Confirm" }));
    expect(onConfirm).toHaveBeenCalledOnce();
  });
});
