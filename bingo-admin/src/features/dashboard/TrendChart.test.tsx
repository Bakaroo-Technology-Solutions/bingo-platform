import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import "../../i18n";
import { TrendChart } from "./TrendChart";

describe("TrendChart", () => {
  it("shows exact daily values on hover and distinguishes missing from zero", async () => {
    const user = userEvent.setup();
    render(<TrendChart title="Financial activity" money dates={["2026-12-15", "2026-12-16"]}
      series={[{ label: "Ticket sales", color: "#9a3e0e", values: [null, "9007199254741005.34"] },
        { label: "Prizes paid", color: "#176775", values: ["0.00", "10.00"] }]} />);

    const missing = screen.getByRole("img", { name: /Dec 15.*Ticket sales Unavailable.*Prizes paid ETB 0.00/ });
    await user.hover(missing);
    expect(await screen.findByRole("tooltip")).toHaveTextContent("Ticket sales: Unavailable");
    expect(screen.getByRole("tooltip")).toHaveTextContent("Prizes paid: ETB 0.00");
    await user.unhover(missing);
    const exact = screen.getByRole("img", { name: /Dec 16.*Ticket sales ETB 9,007,199,254,741,005.34/ });
    await user.hover(exact);
    await waitFor(() => expect(screen.getByRole("tooltip")).toHaveTextContent("ETB 9,007,199,254,741,005.34"));
  });
});
