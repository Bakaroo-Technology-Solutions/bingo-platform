import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AdminActionButton } from "./AdminActionButton";
import { AdminPageHeader } from "./AdminPageHeader";
import { AdminTablePage } from "./AdminTablePage";
import { AdminTablePagination } from "./AdminTablePagination";
import { ListRefreshButton, ListRefreshError } from "./ListRefreshButton";
import { PlayerNameLink } from "./PlayerNameLink";
import { TestEnvironmentBanner } from "./TestEnvironmentBanner";
import { usePrivateListSearch } from "./usePrivateListSearch";

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("shared admin components", () => {
  it("renders each action style and forwards button props", () => {
    for (const action of ["start", "approve", "cancel", "reject", "edit", "review", "view", "tickets", "open", "close", "settle"] as const) {
      const { unmount } = render(<AdminActionButton action={action} aria-label={action} />);
      const button = screen.getByRole("button", { name: action });
      expect(button).toHaveAttribute("aria-label", action);
      if (["start", "approve"].includes(action)) expect(button).toHaveClass("MuiButton-containedSuccess");
      else if (["cancel", "reject"].includes(action)) expect(button).toHaveClass("MuiButton-textError");
      unmount();
    }
  });

  it("shows header variants and refresh failure retry", () => {
    const refresh = vi.fn();
    const { rerender } = render(<AdminPageHeader title="Players" />);
    expect(screen.getByRole("heading", { name: "Players" })).toBeInTheDocument();
    rerender(<AdminPageHeader title="Players" description="Manage players" actions={<button>Export</button>} refresh={{ isFetching: false, onRefresh: refresh, failed: true, error: new Error("offline") }} />);
    expect(screen.getByText("Manage players")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Export" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(refresh).toHaveBeenCalledOnce();
  });

  it("renders table page in enabled and disabled modes", () => {
    const { rerender, container } = render(<AdminTablePage>Rows</AdminTablePage>);
    expect(container.firstChild).toHaveClass("admin-table-page");
    rerender(<AdminTablePage enabled={false}>Rows</AdminTablePage>);
    expect(container.firstChild).not.toHaveClass("admin-table-page");
  });

  it("clamps unloaded pagination and corrects an out of range loaded page", async () => {
    const onPageChange = vi.fn();
    const { rerender } = render(<AdminTablePagination count={25} page={5} rowsPerPage={10} onPageChange={onPageChange} />);
    expect(screen.getByRole("cell", { name: "Pagination" })).toBeInTheDocument();
    rerender(<AdminTablePagination count={25} page={5} rowsPerPage={10} onPageChange={onPageChange} dataLoaded />);
    await waitFor(() => expect(onPageChange).toHaveBeenCalledWith(null, 2));
    rerender(<AdminTablePagination count={-1} page={0} rowsPerPage={-1} onPageChange={onPageChange} dataLoaded />);
    expect(screen.getByText(/more than/)).toBeInTheDocument();
  });

  it("refreshes on narrow screens and restores focus after loading", async () => {
    Object.defineProperty(window, "matchMedia", { configurable: true, value: vi.fn((query: string) => ({ matches: query.includes("600"), media: query, onchange: null, addListener: vi.fn(), removeListener: vi.fn(), addEventListener: vi.fn(), removeEventListener: vi.fn(), dispatchEvent: vi.fn() })) });
    const refresh = vi.fn();
    const { rerender } = render(<ListRefreshButton refreshing={false} onRefresh={refresh} />);
    const button = screen.getByRole("button", { name: "Refresh" });
    button.focus(); fireEvent.click(button);
    expect(refresh).toHaveBeenCalledOnce();
    rerender(<ListRefreshButton refreshing onRefresh={refresh} />);
    expect(screen.getByRole("button", { name: "Refreshing" })).toBeDisabled();
    rerender(<ListRefreshButton refreshing={false} onRefresh={refresh} />);
    await waitFor(() => expect(screen.getByRole("button", { name: "Refresh" })).toHaveFocus());
    expect(window.matchMedia).toHaveBeenCalled();
  });

  it("renders and retries refresh errors, including unknown errors", async () => {
    const retry = vi.fn().mockResolvedValue(undefined);
    const { rerender } = render(<ListRefreshError error={new Error("service unavailable")} onRetry={retry} />);
    expect(screen.getByRole("alert")).toHaveTextContent("Something went wrong. Please try again.");
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    await waitFor(() => expect(retry).toHaveBeenCalledOnce());
    rerender(<ListRefreshError error={{ strange: true }} onRetry={retry} retrying />);
    expect(screen.getByRole("button", { name: "Refreshing" })).toBeDisabled();
    expect(screen.getByRole("alert")).toBeInTheDocument();
  });

  it("links player names and renders the test environment banner", () => {
    render(<MemoryRouter><PlayerNameLink to="/players/1">Ada</PlayerNameLink></MemoryRouter>);
    expect(screen.getByRole("link", { name: "Ada" })).toHaveAttribute("href", "/players/1");
    expect(TestEnvironmentBanner()).toBeNull();
  });

  it("stores private list search text and tolerates unavailable storage", async () => {
    function Harness() {
      const [value, setValue] = usePrivateListSearch("players");
      return <><output>{value}</output><button onClick={() => setValue("ada")}>Set</button><button onClick={() => setValue("")}>Clear</button></>;
    }
    const view = render(<Harness />);
    fireEvent.click(screen.getByRole("button", { name: "Set" }));
    await waitFor(() => expect(sessionStorage.getItem("admin-list-search:players")).toBe("ada"));
    fireEvent.click(screen.getByRole("button", { name: "Clear" }));
    await waitFor(() => expect(sessionStorage.getItem("admin-list-search:players")).toBeNull());
    const get = vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => { throw new Error("blocked"); });
    view.unmount();
    render(<Harness />);
    expect(screen.getByRole("status")).toHaveTextContent("");
    get.mockRestore();
  });
});
