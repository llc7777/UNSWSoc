import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { AccountSuspendedDialog } from "../src/components/auth/AccountSuspendedDialog";
import { ACCOUNT_SUSPENDED_EVENT, ApiError, apiFetch } from "../src/lib/api";
import { AuthProvider, useAuth } from "../src/lib/auth";

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();
const suspended = vi.fn();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  window.addEventListener(ACCOUNT_SUSPENDED_EVENT, suspended);
});

afterEach(() => {
  window.removeEventListener(ACCOUNT_SUSPENDED_EVENT, suspended);
  cleanup();
  fetchMock.mockReset();
  replace.mockReset();
  suspended.mockReset();
  vi.unstubAllGlobals();
});

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const apiError = (status: number, code: string) =>
  json({ status, code, message: "x", requestId: "r" }, status);

test("a suspended account on a normal request is announced, and the error keeps its code", async () => {
  fetchMock.mockResolvedValue(apiError(401, "ACCOUNT_SUSPENDED"));

  const error = await apiFetch("/societies").catch((e: unknown) => e);

  expect(error).toBeInstanceOf(ApiError);
  expect((error as ApiError).code).toBe("ACCOUNT_SUSPENDED");
  expect(suspended).toHaveBeenCalledOnce();
});

test.each([
  ["a refused sign-in", "/auth/signin/result", 401, "ACCOUNT_SUSPENDED"],
  ["a plain 401", "/societies", 401, "UNAUTHENTICATED"],
  ["a 403", "/societies", 403, "FORBIDDEN"],
])("%s does not announce a suspension", async (_name, path, status, code) => {
  fetchMock.mockResolvedValue(apiError(status, code));

  await apiFetch(path).catch(() => undefined);

  expect(suspended).not.toHaveBeenCalled();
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
      <AccountSuspendedDialog />
    </AuthProvider>,
  );
}

const announce = () => window.dispatchEvent(new Event(ACCOUNT_SUSPENDED_EVENT));

test("tells a signed-in student their account was suspended", async () => {
  renderDialog({ userId: "u", roles: ["STUDENT"] });
  await screen.findByText("signed in");

  announce();

  expect(await screen.findByText("Account suspended")).toBeDefined();
});

test("forgets the user at once and keeps the message up, until Close goes to the landing page", async () => {
  renderDialog({ userId: "u", roles: ["STUDENT"] });
  await screen.findByText("signed in");
  // From now on the server no longer knows this session
  fetchMock.mockImplementation(async () => apiError(401, "ACCOUNT_SUSPENDED"));

  announce();

  expect(await screen.findByText("signed out")).toBeDefined();
  expect(screen.getByText("Account suspended")).toBeDefined();
  expect(replace).not.toHaveBeenCalled();

  fireEvent.click(screen.getByRole("button", { name: "Close" }));

  await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  expect(screen.queryByText("Account suspended")).toBeNull();
});

test("a signed-out page ignores the announcement", async () => {
  renderDialog(null);
  await screen.findByText("signed out");

  announce();

  expect(screen.queryByText("Account suspended")).toBeNull();
});
