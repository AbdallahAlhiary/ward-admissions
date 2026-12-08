import { QueryClientProvider } from "@tanstack/react-query";
import { act, renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { ApiError } from "./http";
import { createQueryClient } from "./queries";
import { useAction } from "./useAction";

function setup<T>(outcomes: ("fail" | "ok")[]) {
  const keys: string[] = [];
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={createQueryClient()}>{children}</QueryClientProvider>
  );
  const hook = renderHook(
    () =>
      useAction<T, void>({
        run: async (_input, key) => {
          keys.push(key);
          if (outcomes.shift() === "fail") throw new ApiError({ kind: "timeout", status: 0, code: "CLIENT_TIMEOUT", detail: "" });
        },
      }),
    { wrapper },
  );
  return { hook, keys };
}

describe("useAction idempotency keys", () => {
  it("retrying the same request reuses its key; a different request gets a new one", async () => {
    const { hook, keys } = setup<{ note: string }>(["fail", "ok", "ok"]);
    for (const note of ["a", "a", "b"]) {
      await act(async () => {
        await hook.result.current.submitAsync({ note }).catch(() => undefined);
      });
    }
    expect(keys[0]).toBe(keys[1]);
    expect(keys[2]).not.toBe(keys[1]);
  });

  it("works for actions that take no input", async () => {
    const { hook, keys } = setup<void>(["fail", "ok"]);
    await act(async () => {
      await hook.result.current.submitAsync(undefined).catch(() => undefined);
    });
    await act(async () => {
      await hook.result.current.submitAsync(undefined);
    });
    await waitFor(() => expect(hook.result.current.error).toBeNull());
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it("starts a new key after a success, so the next action is not mistaken for a replay", async () => {
    const { hook, keys } = setup<{ note: string }>(["ok", "ok"]);
    for (let i = 0; i < 2; i++) {
      await act(async () => {
        await hook.result.current.submitAsync({ note: "same" });
      });
    }
    expect(keys[0]).not.toBe(keys[1]);
  });
});
