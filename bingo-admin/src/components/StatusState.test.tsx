import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StatusState } from "./StatusState";

describe("StatusState", () => {
  it("renders loading and action content", () => {
    const onAction = vi.fn();
    render(<StatusState title="Loading" message="Working" actionLabel="Retry" onAction={onAction} loading />);

    expect(screen.getByRole("status")).toBeInTheDocument();
    expect(screen.getByText("Loading")).toBeInTheDocument();
    expect(screen.getByText("Working")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(onAction).toHaveBeenCalledOnce();
  });

  it("renders an icon without optional message or action", () => {
    const { container } = render(<StatusState title="No results" icon={<span aria-label="empty">∅</span>} />);
    expect(screen.getByLabelText("empty")).toBeInTheDocument();
    expect(container.querySelector("button")).toBeNull();
    expect(container.querySelector(".MuiAlert-root")).toBeNull();
  });
});
