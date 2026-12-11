import { renderHook, act } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { useIdempotencyKey } from "./useIdempotencyKey";

describe("useIdempotencyKey", () => {
  it("retains a key until reset is called", () => {
    vi.stubGlobal("crypto", { randomUUID: vi.fn(() => "key-1") });

    const { result } = renderHook(() => useIdempotencyKey());
    expect(result.current.getKey()).toBe("key-1");
    expect(result.current.getKey()).toBe("key-1");

    act(() => result.current.resetKey());
    vi.mocked(globalThis.crypto.randomUUID).mockReturnValueOnce(
      "11111111-1111-4111-8111-111111111111",
    );

    expect(result.current.getKey()).toBe("11111111-1111-4111-8111-111111111111");
  });

  it("loads a separate retained key when the storage scope changes", () => {
    sessionStorage.setItem("review:1", "retry-key");
    sessionStorage.setItem("review:2", "other-key");
    const { result, rerender } = renderHook(({ scope }) => useIdempotencyKey(scope), {
      initialProps: { scope: "review:1" },
    });
    expect(result.current.getKey()).toBe("retry-key");
    rerender({ scope: "review:2" });
    expect(result.current.getKey()).toBe("other-key");
  });

  it("reuses the key for the same intent and rotates it for changed intent", () => {
    vi.stubGlobal("crypto", { randomUUID: vi.fn()
      .mockReturnValueOnce("first-intent-key")
      .mockReturnValueOnce("changed-intent-key") });
    const { result } = renderHook(() => useIdempotencyKey("admin:retry-intent"));

    const firstAttempt = result.current.getKey('{"body":"same"}');
    expect(result.current.getKey('{"body":"same"}')).toBe(firstAttempt);
    expect(result.current.getKey('{"body":"changed"}')).toBe("changed-intent-key");
    expect(JSON.parse(sessionStorage.getItem("admin:retry-intent")!).key).toBe("changed-intent-key");
  });
});
