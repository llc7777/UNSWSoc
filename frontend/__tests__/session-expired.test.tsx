import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { SessionExpiredDialog } from "../src/components/auth/SessionExpiredDialog";
import { ApiError, SESSION_EXPIRED_EVENT, apiFetch } from "../src/lib/api";
import { AuthProvider, useAuth } from "../src/lib/auth";

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();
const expired = vi.fn();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  window.addEventListener(SESSION_EXPIRED_EVENT, expired);
});

afterEach(() => {
  window.removeEventListener(SESSION_EXPIRED_EVENT, expired);
  cleanup();
  fetchMock.mockReset();
  replace.mockReset();
  expired.mockReset();
  vi.unstubAllGlobals();
});

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const apiError = (status: number, code: string) =>
  json({ status, code, message: "x", requestId: "r" }, status);

test("an expired session on a normal request is announced, and the error keeps its code", async () => {
  fetchMock.mockResolvedValue(apiError(401, "SESSION_EXPIRED"));

  const error = await apiFetch("/societies").catch((e: unknown) => e);

  expect(error).toBeInstanceOf(ApiError);
  expect((error as ApiError).status).toBe(401);
  expect((error as ApiError).code).toBe("SESSION_EXPIRED");
  expect(expired).toHaveBeenCalledOnce();
});

test.each([
  ["a never-signed-in 401", "/societies", 401, "UNAUTHENTICATED"],
  ["a 403", "/societies", 403, "FORBIDDEN"],
  [
    "an expired session on /auth/me, which every signed-out page makes",
    "/auth/me",
    401,
    "SESSION_EXPIRED",
  ],
])(
  "%s does not announce an expired session",
  async (_name, path, status, code) => {
    fetchMock.mockResolvedValue(apiError(status, code));

    await apiFetch(path).catch(() => undefined);

    expect(expired).not.toHaveBeenCalled();
  },
);

test("an error response without a JSON body still throws ApiError", async () => {
  fetchMock.mockResolvedValue(new Response("boom", { status: 500 }));

  const error = await apiFetch("/societies").catch((e: unknown) => e);

  expect(error).toBeInstanceOf(ApiError);
  expect((error as ApiError).code).toBeUndefined();
});

function Probe() {
  const { me } = useAuth();
  return <p>{me === null ? "signed out" : "signed in"}</p>;
}

function renderDialog(me: object | null) {
  fetchMock.mockImplementation(async () =>
    me === null ? apiError(401, "UNAUTHENTICATED") : json(me),
  );
  render(
    <AuthProvider>
      <Probe />
      <SessionExpiredDialog />
    </AuthProvider>,
  );
}

const announceExpiry = () =>
  window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));

test("tells a signed-in student their session expired, and how long it lasts", async () => {
  renderDialog({
    userId: "u",
    roles: ["STUDENT"],
    sessionTimeoutSeconds: 1800,
  });
  await screen.findByText("signed in");

  announceExpiry();

  expect(await screen.findByText("Session expired")).toBeDefined();
  expect(
    screen.getByText(
      "You were signed out after 30 minutes of inactivity. Sign in again to continue.",
    ),
  ).toBeDefined();
});

test("does not guess a number when the backend does not say how long a session lasts", async () => {
  renderDialog({ userId: "u", roles: ["STUDENT"] });
  await screen.findByText("signed in");

  announceExpiry();

  expect(
    await screen.findByText(
      "You were signed out after a period of inactivity. Sign in again to continue.",
    ),
  ).toBeDefined();
});

test("Sign in again forgets the user and goes to the landing page", async () => {
  renderDialog({
    userId: "u",
    roles: ["STUDENT"],
    sessionTimeoutSeconds: 1800,
  });
  await screen.findByText("signed in");
  announceExpiry();
  await screen.findByText("Session expired");
  // From now on the server no longer knows this session
  fetchMock.mockImplementation(async () => apiError(401, "SESSION_EXPIRED"));

  fireEvent.click(screen.getByRole("button", { name: "Sign in again" }));

  await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  expect(await screen.findByText("signed out")).toBeDefined();
  expect(screen.queryByText("Session expired")).toBeNull();
});

test("Close also leaves, since there is no session to go back to", async () => {
  renderDialog({
    userId: "u",
    roles: ["STUDENT"],
    sessionTimeoutSeconds: 1800,
  });
  await screen.findByText("signed in");
  announceExpiry();
  await screen.findByText("Session expired");
  fetchMock.mockImplementation(async () => apiError(401, "SESSION_EXPIRED"));

  fireEvent.click(screen.getByRole("button", { name: "Close" }));

  await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
});

test("a signed-out page ignores the announcement", async () => {
  renderDialog(null);
  await screen.findByText("signed out");

  announceExpiry();

  expect(screen.queryByText("Session expired")).toBeNull();
});

test("Sign in again forgets the user even if /auth/me then fails (the expiry is already confirmed)", async () => {
  renderDialog({
    userId: "u",
    roles: ["STUDENT"],
    sessionTimeoutSeconds: 1800,
  });
  await screen.findByText("signed in");
  announceExpiry();
  await screen.findByText("Session expired");
  // The backend goes down right after saying the session expired
  fetchMock.mockImplementation(async () => new Response(null, { status: 503 }));

  fireEvent.click(screen.getByRole("button", { name: "Sign in again" }));

  await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  expect(await screen.findByText("signed out")).toBeDefined();
});

function RefreshProbe() {
  const { me, status, refresh } = useAuth();
  return (
    <>
      <p>{me === null ? "signed out" : "signed in"}</p>
      <p>{status}</p>
      <button onClick={() => void refresh()}>refresh</button>
    </>
  );
}

test("an outage without a confirmed expiry keeps the cached user", async () => {
  fetchMock.mockImplementation(async () => json({ userId: "u", roles: ["STUDENT"] }));
  render(
    <AuthProvider>
      <RefreshProbe />
    </AuthProvider>,
  );
  await screen.findByText("signed in");
  fetchMock.mockImplementation(async () => new Response(null, { status: 503 }));

  fireEvent.click(screen.getByRole("button", { name: "refresh" }));

  expect(await screen.findByText("unavailable")).toBeDefined();
  expect(screen.getByText("signed in")).toBeDefined();
});
