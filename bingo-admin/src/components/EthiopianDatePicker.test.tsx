import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { EthiopianDatePicker } from "./EthiopianDatePicker";

describe("EthiopianDatePicker", () => {
  afterEach(cleanup);

  it("opens the selected Ethiopian month, changes months, and selects a date", () => {
    const onChange = vi.fn();
    render(
      <EthiopianDatePicker
        label="Start date"
        value="2019-01-01"
        onChange={onChange}
        required
        error
        helperText="Choose a date"
      />,
    );

    expect(screen.getByText("Choose a date")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Open Start date calendar" }));
    const calendar = screen.getByRole("presentation");
    expect(within(calendar).getByRole("heading", { name: "Meskerem 2019" })).toBeInTheDocument();

    fireEvent.click(within(calendar).getByRole("button", { name: "Next Ethiopian month" }));
    expect(within(calendar).getByRole("heading", { name: "Tikimt 2019" })).toBeInTheDocument();
    fireEvent.click(within(calendar).getByRole("button", { name: "Previous Ethiopian month" }));
    fireEvent.click(within(calendar).getByRole("button", { pressed: true }));

    expect(onChange).toHaveBeenCalledWith("2019-01-01");
  });

  it("clears a selected date and keeps the calendar unavailable when disabled", () => {
    const onChange = vi.fn();
    const { rerender } = render(
      <EthiopianDatePicker
        label="End date"
        value="2019-01-01"
        onChange={onChange}
        clearable
      />,
    );

    fireEvent.click(screen.getByRole("button", { name: "Clear End date" }));
    expect(onChange).toHaveBeenCalledWith("");

    rerender(
      <EthiopianDatePicker
        label="End date"
        value=""
        onChange={onChange}
        disabled
      />,
    );
    expect(screen.getByRole("button", { name: "Open End date calendar" })).toBeDisabled();
  });

  it("opens to the current Ethiopian month when no date is selected", () => {
    render(
      <EthiopianDatePicker label="From" value="" onChange={vi.fn()} />,
    );

    fireEvent.click(screen.getByRole("button", { name: "Open From calendar" }));
    expect(screen.getByRole("heading", { level: 2 })).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /^Select / }).length).toBeGreaterThan(0);
  });
});
