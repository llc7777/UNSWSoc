import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import Page from "../src/app/page";
import { AuthProvider } from "../src/lib/auth";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
}));

beforeEach(() => {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => new Response(null, { status: 401 })),
  );
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

test("Page", () => {
  render(
    <AuthProvider>
      <Page />
    </AuthProvider>,
  );
  expect(
    screen.getByRole("heading", {
      level: 1,
      name: "Welcome to myUNSW Societies",
    }),
  ).toBeDefined();
});

test("the sign-in button goes to /sign-in", () => {
  render(
    <AuthProvider>
      <Page />
    </AuthProvider>,
  );
  const button = screen.getByRole("link", {
    name: "Sign in with student credential",
  });
  expect(button.getAttribute("href")).toBe("/sign-in");
  // The landing page never starts a sign-in request itself
  expect(
    vi
      .mocked(fetch)
      .mock.calls.some(([url]) => String(url).includes("/signin/start")),
  ).toBe(false);
});
