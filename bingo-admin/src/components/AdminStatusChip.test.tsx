import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { AdminStatusChip } from "./AdminStatusChip";

describe("AdminStatusChip", () => {
  it.each([
    ["APPROVED", "success"],
    ["PENDING_REVIEW", "warning"],
    ["REJECTED", "error"],
    ["DRAWING", "info"],
    ["UNKNOWN_STATE", "default"],
  ] as const)("uses the %s status color", (status, color) => {
    render(<AdminStatusChip status={status} label={status} />);
    expect(screen.getByText(status).closest(".MuiChip-root")).toHaveClass(
      `MuiChip-color${color[0].toUpperCase()}${color.slice(1)}`,
    );
  });
});
