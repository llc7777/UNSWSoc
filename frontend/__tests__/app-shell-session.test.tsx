import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { AppShell } from "../src/components/layout/AppShell";
import { AuthProvider } from "../src/lib/auth";

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();
let signedIn: boolean;
let me: object;
// H18CBANANA-57: lets a test make /auth/me fail in a specific way
let meOverride: (() => Response | Promise<Response>) | null;

beforeEach(() => {
  signedIn = true;
  meOverride = null;
  me = {
    userId: "u-1",
    roles: ["STUDENT"],
    displayName: "Alex N.",
    sessionTimeoutSeconds: 1800,
  };
  vi.stubGlobal("fetch", fetchMock);
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    if (url.endsWith("/api/auth/me")) {
      if (meOverride) return meOverride();
      return signedIn
        ? new Response(JSON.stringify(me), {
            headers: { "Content-Type": "application/json" },
          })
        : new Response(
            JSON.stringify({ status: 401, code: "UNAUTHENTICATED" }),
            { status: 401 },
          );
    }
    if (url.endsWith("/api/auth/csrf"))
      return new Response(null, { status: 204 });
    if (url.endsWith("/api/auth/logout") && init?.method === "POST") {
      signedIn = false;
      return new Response(null, { status: 204 });
    }
    return new Response(null, { status: 404 });
  });
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  replace.mockReset();
  vi.unstubAllGlobals();
});

function renderShell(allow?: ("STUDENT" | "EXECUTIVE" | "ADMIN")[]) {
  render(
    <AuthProvider>
      <AppShell allow={allow}>
        <p>page content</p>
      </AppShell>
    </AuthProvider>,
  );
}

const openMenu = async () =>
  fireEvent.click(await screen.findByRole("button", { name: "Account menu" }));

test("the header shows who is signed in, with the profile menu behind the avatar", async () => {
  renderShell();

  expect(await screen.findByText("Alex N.")).toBeDefined();
  expect(screen.getByText("· Student")).toBeDefined();
  await openMenu();
  expect(screen.getByText("Verified student")).toBeDefined();
  expect(
    screen.getByText("Session ends after 30 min inactivity"),
  ).toBeDefined();
  expect(screen.getByText("page content")).toBeDefined();
});

test("signing out ends the session on the server and lands on the signed-out page", async () => {
  renderShell();
  await openMenu();

  fireEvent.click(screen.getByRole("menuitem", { name: "Sign out" }));

  await waitFor(() => expect(replace).toHaveBeenCalledWith("/signed-out"));
  const logout = fetchMock.mock.calls.find(([url]) =>
    String(url).endsWith("/api/auth/logout"),
  );
  expect(logout?.[1]?.method).toBe("POST");
  // The shell must not also send a user who just signed out to /sign-in
  await new Promise((resolve) => setTimeout(resolve, 50));
  expect(replace).not.toHaveBeenCalledWith("/sign-in");
});

test("a signed-out visitor is sent to the landing page", async () => {
  signedIn = false;
  renderShell();

  await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
});

test("a student on an admin page sees the access denied screen, not the page", async () => {
  renderShell(["ADMIN"]);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
  expect(
    screen.getByText(
      "Your role cannot perform this action. Nothing was changed.",
    ),
  ).toBeDefined();
  expect(screen.queryByText("page content")).toBeNull();
});

test("still works against a backend that does not send the name or session length yet", async () => {
  me = { userId: "u-1", roles: ["STUDENT"] };
  renderShell();

  await openMenu();
  expect(screen.queryByText(/·/)).toBeNull();
  expect(screen.queryByText(/Session ends after/)).toBeNull();
  expect(screen.getByRole("menuitem", { name: "Sign out" })).toBeDefined();
});

// H18CBANANA-57: only a 401 signs the user out
test("an unreachable backend offers a retry instead of signing out", async () => {
  meOverride = () => new Response(null, { status: 503 });
  renderShell();

  expect(
    await screen.findByText("Can't reach UNSWSoc right now"),
  ).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});

test("Try again loads the page once the backend is back", async () => {
  meOverride = () => new Response(null, { status: 503 });
  renderShell();
  const retry = await screen.findByRole("button", { name: "Try again" });

  meOverride = null; // the backend is back before the retry's request
  fireEvent.click(retry);

  expect(await screen.findByText("page content")).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});

test("a user without roles is treated as unavailable, not signed out", async () => {
  // Valid JSON in the wrong shape: the shell would otherwise fail reading me.roles
  meOverride = () =>
    new Response(JSON.stringify({ userId: "u-1" }), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  renderShell();

  expect(
    await screen.findByText("Can't reach UNSWSoc right now"),
  ).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});

test("a malformed response is treated as unavailable, not signed out", async () => {
  meOverride = () => new Response("<html>oops</html>", { status: 200 });
  renderShell();

  expect(
    await screen.findByText("Can't reach UNSWSoc right now"),
  ).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});
