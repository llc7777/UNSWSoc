import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { SignInFlow } from "../src/components/auth/SignInFlow";
import { AuthProvider, headerRoleFor } from "../src/lib/auth";

const replace = vi.fn();
// One object, like Next's router, so effects that depend on it are not restarted every render
const router = { replace };

vi.mock("next/navigation", () => ({
  useRouter: () => router,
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
    requestedClaims: ["student_id", "enrolled"],
    simulated: true,
  });
}

type Routes = Record<
  string,
  (init?: RequestInit) => Response | Promise<Response>
>;

function backend(routes: Routes) {
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    const key = Object.keys(routes).find((path) => url.endsWith(path));
    return key ? routes[key](init) : new Response(null, { status: 404 });
  });
}

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

function renderSignIn() {
  render(
    <AuthProvider>
      <SignInFlow />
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
  expect(screen.getByText("Student identifier")).toBeDefined();
  expect(screen.getByText("Current enrolment status")).toBeDefined();
  // Before the QR code in reading order, not only side by side on wide screens
  const claims = screen.getByRole("region", { name: "Information requested" });
  const qr = screen.getByTitle("Sign-in QR code");
  expect(
    claims.compareDocumentPosition(qr) & Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy();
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
      return json({
        userId: "u-1",
        roles: ["STUDENT"],
        firstSignIn: false,
        studentId: "z5123456",
        verifiedAt: "2026-10-02T03:00:00Z",
      });
    },
  });
  renderSignIn();

  await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"), {
    timeout: 4000,
  });
  expect(screen.queryByText("Welcome. Your account is ready")).toBeNull();
});

test.each(["2026-10-02T03:00:00Z", "2026-10-01T14:30:00Z"])(
  "a first sign-in displays %s on its Sydney date before the dashboard",
  async (verifiedAt) => {
    const studentId = "opaque_" + "Ab9".repeat(12) + "X";
    let signedIn = false;
    backend({
      "/api/auth/me": () =>
        signedIn ? json({ userId: "u-1", roles: ["STUDENT"] }) : signedOut(),
      "/api/auth/csrf": () => new Response(null, { status: 204 }),
      "/api/auth/signin/start": () => startResponse(),
      "/api/auth/signin/result": () => {
        signedIn = true;
        return json({
          userId: "u-1",
          roles: ["STUDENT"],
          firstSignIn: true,
          studentId,
          verifiedAt,
        });
      },
    });
    renderSignIn();

    expect(
      await screen.findByRole(
        "heading",
        { name: "Welcome. Your account is ready" },
        { timeout: 4000 },
      ),
    ).toBeDefined();
    expect(screen.getByText(studentId)).toBeDefined();
    expect(screen.getByText("Student identifier")).toBeDefined();
    // The date the backend saved, not the browser's clock
    expect(screen.getByText("Current · verified 2 Oct 2026")).toBeDefined();
    // Stays here until the student chooses to go on
    expect(replace).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: "Go to my dashboard" }));
    await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"));
  },
);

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
          message: "Credential status check failed",
          requestId: "r",
        },
        401,
      ),
  });
  renderSignIn();

  expect(
    await screen.findByText(
      "Credential status check failed",
      {},
      { timeout: 4000 },
    ),
  ).toBeDefined();
  expect(screen.getByText(/status couldn't be confirmed/)).toBeDefined();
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
    await screen.findByText(
      "This sign-in request has expired",
      {},
      { timeout: 4000 },
    ),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Start again" })).toBeDefined();
});

// H18CBANANA-56: a wallet answer near expiry (or seen late from a background tab) still signs in
test("a valid result found at the deadline still signs in", async () => {
  let signedIn = false;
  let resultCalls = 0;
  backend({
    "/api/auth/me": () =>
      signedIn ? json({ userId: "u-1", roles: ["STUDENT"] }) : signedOut(),
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(-1000),
    "/api/auth/signin/result": () => {
      resultCalls += 1;
      signedIn = true;
      return json({
        userId: "u-1",
        roles: ["STUDENT"],
        firstSignIn: false,
        studentId: "z5123456",
        verifiedAt: "2026-10-02T03:00:00Z",
      });
    },
  });
  renderSignIn();

  await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"), {
    timeout: 4000,
  });
  expect(screen.queryByText("This sign-in request has expired")).toBeNull();
  expect(resultCalls).toBe(1);
});

// H18CBANANA-56: the countdown follows the backend's clock, not the browser's
test("a browser clock ahead of the backend does not end the request early", async () => {
  let signedIn = false;
  let resultCalls = 0;
  backend({
    "/api/auth/me": () =>
      signedIn ? json({ userId: "u-1", roles: ["STUDENT"] }) : signedOut(),
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => {
      // By the browser's clock the request has already expired; the backend's clock
      // is 10 seconds behind, so about 9 seconds remain.
      const response = startResponse(-1000);
      response.headers.set("Date", new Date(Date.now() - 10_000).toUTCString());
      return response;
    },
    "/api/auth/signin/result": () => {
      resultCalls += 1;
      if (resultCalls < 3) {
        return json({ status: "PENDING" }, 202);
      }
      signedIn = true;
      return json({
        userId: "u-1",
        roles: ["STUDENT"],
        firstSignIn: false,
        studentId: "z5123456",
        verifiedAt: "2026-10-02T03:00:00Z",
      });
    },
  });
  renderSignIn();

  await vi.waitFor(
    () =>
      expect(document.body.textContent).toMatch(/Request expires in 00:0[89]/),
    { timeout: 4000 },
  );
  await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"), {
    timeout: 6000,
  });
  expect(screen.queryByText("This sign-in request has expired")).toBeNull();
});

// H18CBANANA-56 review: time the backend spends starting the request is not clock skew
test("a slow start with matching clocks keeps the full countdown", async () => {
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": async () => {
      await wait(5000);
      // The backend stamps Date as it sends the response, with a minute left
      const response = startResponse(60_000);
      response.headers.set("Date", new Date().toUTCString());
      return response;
    },
    "/api/auth/signin/result": () => json({ status: "PENDING" }, 202),
  });
  renderSignIn();

  // Measuring from when the request was sent would show about 00:57 here
  await vi.waitFor(
    () =>
      expect(document.body.textContent).toMatch(/Request expires in 01:0[01]/),
    { timeout: 8000 },
  );
}, 15_000);

// H18CBANANA-56 review: a stalled result check must not hold the page at 00:00
test.each(["headers", "body"])(
  "a result check stalled at %s past the deadline ends on the expired screen",
  async (stage) => {
    let resultCalls = 0;
    backend({
      "/api/auth/me": signedOut,
      "/api/auth/csrf": () => new Response(null, { status: 204 }),
      "/api/auth/signin/start": () => startResponse(-1000),
      "/api/auth/signin/result": (init) => {
        resultCalls += 1;
        // Either the response headers or its body stalls until the page's timeout.
        const stalled = <T,>() =>
          new Promise<T>((_, reject) => {
            init?.signal?.addEventListener("abort", () =>
              reject(
                new DOMException("The operation timed out.", "TimeoutError"),
              ),
            );
          });
        if (stage === "headers") return stalled<Response>();
        const response = json({});
        vi.spyOn(response, "json").mockImplementation(() => stalled<unknown>());
        return response;
      },
    });
    renderSignIn();

    expect(
      await screen.findByText(
        "This sign-in request has expired",
        {},
        { timeout: 9000 },
      ),
    ).toBeDefined();
    expect(screen.getByRole("button", { name: "Start again" })).toBeDefined();
    // Still one request in flight at a time
    expect(resultCalls).toBe(1);
  },
  15_000,
);

const returningUser = () =>
  json({
    userId: "u-1",
    roles: ["STUDENT"],
    firstSignIn: false,
    studentId: "z5123456",
    verifiedAt: "2026-10-02T03:00:00Z",
  });

// H18CBANANA-56 review: a sign-in that succeeded must never be shown as expired
test("if /auth/me fails after a late sign-in, it still goes to the dashboard", async () => {
  // Signed out when the page loads; after sign-in the backend has a hiccup, so refresh() ends up unavailable
  let meCalls = 0;
  backend({
    "/api/auth/me": () =>
      ++meCalls === 1 ? signedOut() : new Response(null, { status: 503 }),
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    // Well past the deadline and its grace, so a failure here would have meant "expired"
    "/api/auth/signin/start": () => startResponse(-5000),
    "/api/auth/signin/result": returningUser,
  });
  renderSignIn();

  await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"), {
    timeout: 4000,
  });
  expect(screen.queryByText("This sign-in request has expired")).toBeNull();
  // The refresh after sign-in really did hit the failing /auth/me
  expect(meCalls).toBeGreaterThan(1);
});

// H18CBANANA-56 review: a used-up request is not checked again when the tab comes back
test("returning to the tab after a sign-in does not check the request again", async () => {
  let resultCalls = 0;
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(),
    "/api/auth/signin/result": () => {
      resultCalls += 1;
      // The request is consumed by the first answer; a second check would be refused
      return resultCalls === 1
        ? returningUser()
        : json({ status: 401, code: "CREDENTIAL_INVALID" }, 401);
    },
  });
  renderSignIn();

  await vi.waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"), {
    timeout: 4000,
  });
  // The mocked router does not navigate away, so the page is still mounted
  document.dispatchEvent(new Event("visibilitychange"));
  await wait(1500);

  expect(resultCalls).toBe(1);
  expect(
    screen.queryByText("Your credential could not be verified."),
  ).toBeNull();
});

test("the highest role picks the nav tabs", () => {
  expect(headerRoleFor(["STUDENT"])).toBe("student");
  expect(headerRoleFor(["STUDENT", "EXECUTIVE"])).toBe("executive");
  expect(headerRoleFor(["STUDENT", "EXECUTIVE", "ADMIN"])).toBe("admin");
});

test("a start response missing its fields shows the error screen instead of a broken QR code", async () => {
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => json({ requestId: "req-1" }),
  });
  renderSignIn();

  expect(
    await screen.findByText("Can't start sign-in right now"),
  ).toBeDefined();
});

test("a sign-in result the page can't read ends on the error screen, not the dashboard", async () => {
  let resultCalls = 0;
  backend({
    "/api/auth/me": signedOut,
    "/api/auth/csrf": () => new Response(null, { status: 204 }),
    "/api/auth/signin/start": () => startResponse(),
    "/api/auth/signin/result": () => {
      resultCalls += 1;
      return json({ userId: "u-1", roles: ["STUDENT"] });
    },
  });
  renderSignIn();

  expect(
    await screen.findByText("Can't start sign-in right now", undefined, {
      timeout: 4000,
    }),
  ).toBeDefined();
  expect(replace).not.toHaveBeenCalledWith("/dashboard");
  // The request is used up by that answer, so it isn't checked again
  expect(resultCalls).toBe(1);
});
