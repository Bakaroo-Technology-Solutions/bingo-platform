import { describe, expect, it } from "vitest";
import { queryClient } from "./queryClient";
import { ApiError } from "./types";

describe("query retry policy", () => {
  const retry = queryClient.getDefaultOptions().queries?.retry;

  it("does not retry authentication or authorization failures", () => {
    expect(typeof retry).toBe("function");
    if (typeof retry !== "function") return;

    expect(retry(0, new ApiError("expired", { status: 401 }))).toBe(false);
    expect(retry(0, new ApiError("forbidden", { status: 403 }))).toBe(false);
  });

  it("retries at most once for non-authorization failures", () => {
    expect(typeof retry).toBe("function");
    if (typeof retry !== "function") return;

    expect(retry(0, new Error("temporary network failure"))).toBe(true);
    expect(retry(1, new Error("temporary network failure"))).toBe(false);
  });
});
