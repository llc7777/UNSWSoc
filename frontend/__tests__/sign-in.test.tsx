import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { SignIn } from "../src/components/auth/SignIn";
import { AuthProvider, headerRoleFor } from "../src/lib/auth";

const replace = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/sign-in",
}));

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  replace.mockReset();
  vi.unstubAllGlobals();
});

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function startResponse(expiresInMs = 120_000) {
  return json({
    requestId: "req-1",
    walletUri: "openid4vp://authorize?request=req-1",
    expiresAt: new Date(Date.now() + expiresInMs).toISOString(),
    requestedClaims: ["student_id", "enrolment_status"],
    simulated: true,
  });
}

type Routes = Record<string, () => Response>;

function backend(routes: Routes) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    const key = Object.keys(routes).find((path) => url.endsWith(path));
    return key ? routes[key]() : new Response(null, { status: 404 });
  });
}

function renderSignIn() {
  render(
    <AuthProvider>
      <SignIn />
    </AuthProvider>,
  );
}

const signedOut = () => json({ status: 401, code: "UNAUTHORIZED" }, 401);

test("shows the QR code, requested claims and the simulated wallet link", async () => {
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(),
    "/api/auth/signin/result": () => json({ status: "PENDING" }, 202),
  });
  renderSignIn();

  expect(await screen.findByTitle("Sign-in QR code")).toBeDefined();
  expect(screen.getByText("Student id")).toBeDefined();
  expect(screen.getByText("Enrolment status")).toBeDefined();
  const wallet = screen.getByRole("link", { name: "Open simulated wallet" });
  expect(wallet.getAttribute("href")).toBe("/simulated-wallet/req-1");
});

test("a valid credential signs in and lands on the dashboard", async () => {
  let signedIn = false;
  backend({
    "/api/auth/me": () =>
      signedIn ? json({ userId: "u-1", roles: ["STUDENT"] }) : signedOut(),
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(),
    "/api/auth/signin/result": () => {
      signedIn = true;
      return json({ userId: "u-1", roles: ["STUDENT"] });
    },
  });
  renderSignIn();

  await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"), {
    timeout: 4000,
  });
});

test("a refused credential shows the reason and creates no session", async () => {
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(),
    "/api/auth/signin/result": () =>
      json(
        {
          status: 401,
          code: "CREDENTIAL_REVOKED",
          message: "Credential has been revoked",
          requestId: "r",
        },
        401,
      ),
  });
  renderSignIn();

  expect(
    await screen.findByText("Credential revoked", {}, { timeout: 4000 }),
  ).toBeDefined();
  expect(screen.getByText(/has been revoked/)).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});

test("an expired request asks to start again", async () => {
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(-1000),
    "/api/auth/signin/result": () => json({ status: "PENDING" }, 202),
  });
  renderSignIn();

  expect(
    await screen.findByText("Request expired", {}, { timeout: 4000 }),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Start again" })).toBeDefined();
});

test("the highest role picks the nav tabs", () => {
  expect(headerRoleFor(["STUDENT"])).toBe("student");
  expect(headerRoleFor(["STUDENT", "EXECUTIVE"])).toBe("executive");
  expect(headerRoleFor(["STUDENT", "EXECUTIVE", "ADMIN"])).toBe("admin");
});
