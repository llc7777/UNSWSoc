import { afterEach, expect, test, vi } from "vitest";
import { ApiError, apiFetch } from "../src/lib/api";
import { createProviderBackoff } from "../src/lib/provider-backoff";

afterEach(() => vi.unstubAllGlobals());

test("backs off retained-result reads with a bounded delay and resets after progress", () => {
  const next = createProviderBackoff();
  expect([
    next(true),
    next(true),
    next(true),
    next(true),
    next(true),
    next(true),
  ]).toEqual([2_000, 4_000, 8_000, 16_000, 30_000, 30_000]);
  expect(next(false)).toBe(2_000);
  expect(next(true)).toBe(2_000);
});

test("honours Retry-After without sharing failure counts across ceremonies", () => {
  const first = createProviderBackoff();
  expect(first(true, new ApiError(429, "TOO_MANY_REQUESTS", 17))).toBe(17_000);
  expect(first(true, new ApiError(503, "SERVICE_UNAVAILABLE", 1))).toBe(4_000);
  expect(createProviderBackoff()(true)).toBe(2_000);
});

test.each(["4", "0", "nonsense", "-1", "Infinity"])(
  "preserves only a finite nonnegative Retry-After from an HTTP failure: %s",
  async (value) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(
        async () =>
          new Response(JSON.stringify({ code: "TOO_MANY_REQUESTS" }), {
            status: 429,
            headers: {
              "Retry-After": value,
              "Content-Type": "application/json",
            },
          }),
      ),
    );
    await expect(
      apiFetch("/societies/test/membership-proofs"),
    ).rejects.toMatchObject({
      status: 429,
      code: "TOO_MANY_REQUESTS",
      retryAfterSeconds: ["4", "0"].includes(value) ? Number(value) : undefined,
    });
  },
);
