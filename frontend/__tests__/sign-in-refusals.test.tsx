import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { SignInFlow } from "../src/components/auth/SignInFlow";
import { AuthProvider } from "../src/lib/auth";

// H18CBANANA-5: Storyboard 2, how each refusal is shown. The rest of the sign-in page is covered by
// sign-in.test.tsx.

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

function backendRefusing(code: string, simulated = true) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url.endsWith("/api/auth/me")) return json({ status: 401 }, 401);
    if (url.endsWith("/api/auth/csrf"))
      return new Response(null, { status: 204 });
    if (url.endsWith("/api/auth/signin/start")) {
      return json({
        requestId: "req-1",
        walletUri: "openid4vp://authorize?request=req-1",
        expiresAt: new Date(Date.now() + 120_000).toISOString(),
        requestedClaims: ["student_id"],
        simulated,
      });
    }
    if (url.endsWith("/api/auth/signin/result")) {
      return json(
        { status: 401, code, message: "refused", requestId: "r" },
        401,
      );
    }
    return new Response(null, { status: 404 });
  });
}

function renderSignIn() {
  render(
    <AuthProvider>
      <SignInFlow />
    </AuthProvider>,
  );
}

test.each([
  [
    "CREDENTIAL_EXPIRED",
    "Validity/freshness check failed",
    ["No session created"],
  ],
  [
    "CREDENTIAL_REVOKED",
    "Credential status check failed",
    ["No session created"],
  ],
  [
    "ISSUER_UNTRUSTED",
    "We could not verify this credential",
    ["No session created", "No account created"],
  ],
  [
    "CREDENTIAL_INVALID",
    "We could not verify this credential",
    ["No session created", "No account created"],
  ],
  [
    "CREDENTIAL_UNVERIFIABLE",
    "We cannot verify credentials right now",
    ["No session created"],
  ],
  ["REQUEST_TIMED_OUT", "Sign-in request expired", ["No session created"]],
])("refusal %s", async (code, title, notes) => {
  backendRefusing(code);
  renderSignIn();

  const heading = await screen.findByRole(
    "heading",
    { name: title },
    { timeout: 4000 },
  );
  for (const note of notes) {
    expect(screen.getByText(note)).toBeDefined();
  }
  // Said once, as the pills, not repeated in the message as well
  expect(heading.parentElement?.textContent).not.toContain(
    "No account or session was created",
  );
  expect(screen.getByText("Simulated · test mode")).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});

test.each([
  ["CREDENTIAL_EXPIRED", "Validity/freshness check failed", /expired/i],
  ["CREDENTIAL_REVOKED", "Credential status check failed", /revoked/i],
])(
  "refusal %s never claims a cause the code does not prove",
  async (code, title, claim) => {
    backendRefusing(code);
    renderSignIn();

    const heading = await screen.findByRole(
      "heading",
      { name: title },
      { timeout: 4000 },
    );
    expect(heading.parentElement?.textContent).not.toMatch(claim);
  },
);

test("an unknown refusal code is never shown as a success", async () => {
  backendRefusing("SOMETHING_NEW");
  renderSignIn();

  expect(
    await screen.findByText(
      "We cannot verify credentials right now",
      {},
      { timeout: 4000 },
    ),
  ).toBeDefined();
  expect(replace).not.toHaveBeenCalled();
});

test("outside test mode a refusal has no simulated label", async () => {
  backendRefusing("CREDENTIAL_EXPIRED", false);
  renderSignIn();

  await screen.findByRole(
    "heading",
    { name: "Validity/freshness check failed" },
    { timeout: 4000 },
  );
  expect(screen.queryByText("Simulated · test mode")).toBeNull();
});

test("a refusal can be retried with a new request", async () => {
  backendRefusing("CREDENTIAL_EXPIRED");
  renderSignIn();
  fireEvent.click(
    await screen.findByRole(
      "button",
      { name: "Start again" },
      { timeout: 4000 },
    ),
  );

  expect(await screen.findByTitle("Sign-in QR code")).toBeDefined();
  const starts = fetchMock.mock.calls.filter(([url]) =>
    String(url).endsWith("/api/auth/signin/start"),
  );
  expect(starts).toHaveLength(2);
});
