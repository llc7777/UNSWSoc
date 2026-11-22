import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { MembershipRenewal } from "../src/components/membership/MembershipRenewal";
import { RenewalQueue } from "../src/components/membership/RenewalQueue";
import { RenewalPolicyEditor } from "../src/components/membership/RenewalPolicyEditor";
import type {
  MembershipRenewal as Renewal,
  RenewalEligibility,
} from "../src/lib/renewal-types";

const fetchMock = vi.fn<typeof fetch>();
const base = "/api/societies/chess";
const previousExpiry = "2026-12-31T12:59:59Z";
const newExpiry = "2027-12-15T01:00:00Z";
const initial: Renewal = {
  renewalId: "renewal-1",
  societyId: "chess",
  societyName: "Chess Society",
  memberName: "Alice",
  status: "PENDING_APPROVAL",
  requestedAt: "2026-12-15T01:00:00Z",
  previousExpiry,
  newExpiry,
  reasonCode: null,
  walletUri: null,
  offerExpiresAt: null,
  simulated: true,
};
const eligibility: RenewalEligibility = {
  membershipId: "member-1",
  societyId: "chess",
  societyName: "Chess Society",
  eligible: true,
  reasonCode: null,
  windowOpensAt: "2026-12-01T12:59:59Z",
  currentExpiry: previousExpiry,
  proposedExpiry: newExpiry,
  approvalRequired: true,
  simulated: true,
  renewal: null,
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
const offer = (simulated = true): Renewal => ({
  ...initial,
  status: "OFFERED",
  simulated,
  walletUri: simulated
    ? "unswsoc-simulated-renewal:renewal-1"
    : "https://wallet.example/renewals/offer-1",
  offerExpiresAt: "2026-12-15T02:00:00Z",
});
type Handler = (
  path: string,
  init?: RequestInit,
) => Response | Promise<Response> | undefined;
function backend(handler: Handler = () => undefined, details = eligibility) {
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input);
    const response = await handler(path, init);
    if (response) return response;
    if (path === "/api/auth/csrf") return json({});
    if (path === `${base}/renewal-eligibility`) return json(details);
    if (path === `${base}/renewals`)
      return json(init?.method === "POST" ? initial : [initial]);
    if (path.endsWith("/offer") || path.endsWith("/result"))
      return json(offer(details.simulated));
    if (path.endsWith("/simulate"))
      return json({ ...initial, status: "ISSUED" });
    if (path.endsWith("/renewal-policy"))
      return json({ enabled: true, windowDays: 30, approvalRequired: true });
    throw new Error(`Unexpected request ${path}`);
  });
}
async function show(details?: RenewalEligibility) {
  if (details) backend(() => undefined, details);
  await act(async () => {
    render(<MembershipRenewal societyId="chess" />);
  });
}
async function click(name: string) {
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name }));
  });
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-15T01:00:00Z"));
  vi.stubGlobal("fetch", fetchMock);
  document.cookie = "XSRF-TOKEN=renewal-token; path=/";
});
afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

test("a closed renewal window shows the server reason and no request action", async () => {
  await show({
    ...eligibility,
    eligible: false,
    reasonCode: "OUTSIDE_RENEWAL_WINDOW",
  });
  expect(screen.getByText("The renewal window is not open yet.")).toBeDefined();
  expect(screen.getByText("Renewal window opens 1 Dec 2026.")).toBeDefined();
  expect(screen.queryByRole("button", { name: "Request renewal" })).toBeNull();
  expect(fetchMock.mock.calls.some(([, init]) => init?.method === "POST")).toBe(
    false,
  );
});

test("requesting approval does not issue a credential or change expiry", async () => {
  backend();
  await show();
  await click("Request renewal");
  expect(screen.getByText("Renewal awaiting executive approval")).toBeDefined();
  expect(
    screen.getByText("Current membership expiry: 31 Dec 2026."),
  ).toBeDefined();
  expect(
    screen.queryByRole("button", { name: "Prepare wallet offer" }),
  ).toBeNull();
  const call = fetchMock.mock.calls.find(
    ([path, init]) =>
      String(path) === `${base}/renewals` && init?.method === "POST",
  );
  expect(new Headers(call?.[1]?.headers).get("X-XSRF-TOKEN")).toBe(
    "renewal-token",
  );
});

test("approval-free renewal offers an explicitly simulated QR and updates expiry only when issued", async () => {
  const changed = vi.fn();
  window.addEventListener("memberships-changed", changed);
  backend(
    (path, init) => {
      if (path === `${base}/renewals` && init?.method === "POST")
        return json({ ...initial, status: "APPROVED" });
      if (path.endsWith("/simulate")) {
        expect(JSON.parse(String(init?.body))).toEqual({ successful: true });
        return json({ ...initial, status: "ISSUED" });
      }
    },
    { ...eligibility, approvalRequired: false },
  );
  try {
    await show();
    await click("Request renewal");
    await click("Prepare wallet offer");
    expect(
      screen.getByText("TEST MODE: simulated membership renewal"),
    ).toBeDefined();
    expect(screen.getByTitle("Simulated renewal QR code")).toBeDefined();
    const contents = screen.getByRole("region", {
      name: "What this credential contains",
    });
    expect(contents.textContent).toContain("Current membership status");
    expect(contents.textContent).toContain("Nothing is issued in test mode");
    expect(
      contents.compareDocumentPosition(
        screen.getByTitle("Simulated renewal QR code"),
      ) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(
      screen.getByText(/Offer expires 15 Dec 2026, 1:00:00 pm \(Sydney\)/),
    ).toBeDefined();
    expect(
      screen.queryByRole("link", { name: "Open wallet renewal offer" }),
    ).toBeNull();
    expect(
      screen.getByText("Current membership expiry: 31 Dec 2026."),
    ).toBeDefined();
    expect(changed).not.toHaveBeenCalled();
    await click("Simulate successful issuance");
    expect(screen.getByText("Replacement credential issued")).toBeDefined();
    expect(
      screen.getByText("Current membership expiry: 15 Dec 2027."),
    ).toBeDefined();
    expect(changed).toHaveBeenCalledTimes(1);
    expect(
      screen.queryByRole("button", { name: "Request renewal" }),
    ).toBeNull();
  } finally {
    window.removeEventListener("memberships-changed", changed);
  }
});

test("a historical issued renewal does not block the next server-approved annual window", async () => {
  await show({ ...eligibility, renewal: { ...initial, status: "ISSUED" } });
  expect(screen.getByRole("button", { name: "Request renewal" })).toBeDefined();
});

test("a rejected member request displays the executive's saved reason", async () => {
  await show({
    ...eligibility,
    renewal: {
      ...initial,
      status: "REJECTED",
      reasonCode: "REJECTED",
      rejectionReason: "Please confirm your details",
    },
  });
  expect(screen.getByText("Reason: Please confirm your details")).toBeDefined();
});

test("a redacted offered result is valid for executive approval", async () => {
  backend((path) =>
    path.endsWith("/approve")
      ? json({ ...offer(), walletUri: null, offerExpiresAt: null })
      : undefined,
  );
  await act(async () => {
    render(<RenewalQueue societyId="chess" />);
  });
  await click("Approve renewal for Alice");
  expect(screen.getByText(/Alice's renewal approved/)).toBeDefined();
  expect(screen.queryByTitle("Simulated renewal QR code")).toBeNull();
});

test("an expired executive decision reports its actual outcome rather than an approval", async () => {
  backend((path) =>
    path.endsWith("/approve")
      ? json({
          ...initial,
          status: "EXPIRED",
          reasonCode: "MEMBERSHIP_EXPIRED",
        })
      : undefined,
  );
  await act(async () => {
    render(<RenewalQueue societyId="chess" />);
  });
  await click("Approve renewal for Alice");
  expect(
    screen.getByText(
      /renewal could not be approved because its eligibility changed or the request expired/,
    ),
  ).toBeDefined();
  expect(
    screen.queryByText(/They can now collect their replacement credential/),
  ).toBeNull();
});

test("a revisited wallet offer obtains a missing CSRF cookie before its first status POST", async () => {
  document.cookie = "XSRF-TOKEN=; Max-Age=0; path=/";
  backend(
    (path, init) => {
      if (path === "/api/auth/csrf") {
        document.cookie = "XSRF-TOKEN=fresh-token; path=/";
        return json({});
      }
      if (path.endsWith("/result")) {
        expect(new Headers(init?.headers).get("X-XSRF-TOKEN")).toBe(
          "fresh-token",
        );
        return json(offer());
      }
    },
    { ...eligibility, renewal: offer() },
  );
  await show();
  expect(screen.getByTitle("Simulated renewal QR code")).toBeDefined();
  const paths = fetchMock.mock.calls.map(([path]) => String(path));
  expect(paths.indexOf("/api/auth/csrf")).toBeLessThan(
    paths.findIndex((path) => path.endsWith("/result")),
  );
});

test("pending issuance polls remain serial and stop after a bounded retry period", async () => {
  let polls = 0;
  let finish!: (response: Response) => void;
  backend(
    (path) => {
      if (path.endsWith("/result")) {
        polls++;
        return polls === 1
          ? new Promise<Response>((resolve) => {
              finish = resolve;
            })
          : json(offer());
      }
    },
    { ...eligibility, renewal: offer() },
  );
  await show();
  await act(() => vi.advanceTimersByTimeAsync(4_000));
  expect(polls).toBe(1);
  await act(async () => {
    finish(json(offer()));
  });
  await act(() => vi.advanceTimersByTimeAsync(180_000));
  expect(screen.getByText("Automatic status checks have paused")).toBeDefined();
  const finishedAt = polls;
  await act(() => vi.advanceTimersByTimeAsync(10_000));
  expect(polls).toBe(finishedAt);
  expect(screen.queryByText("Replacement credential issued")).toBeNull();
});

test("simulated issuance failure keeps the original expiry and removes the consumed offer", async () => {
  backend(
    (path, init) =>
      path.endsWith("/simulate")
        ? (expect(JSON.parse(String(init?.body))).toEqual({
            successful: false,
          }),
          json({ ...initial, status: "FAILED", reasonCode: "ISSUANCE_FAILED" }))
        : undefined,
    { ...eligibility, renewal: offer() },
  );
  await show();
  await click("Simulate issuance failure");
  expect(
    screen.getByText("Replacement credential was not issued"),
  ).toBeDefined();
  expect(
    screen.getByText("Current membership expiry: 31 Dec 2026."),
  ).toBeDefined();
  expect(screen.queryByTitle("Simulated renewal QR code")).toBeNull();
});

test("a real offer uses the wallet link and recovers a transient provider outage without false issuance", async () => {
  let checks = 0;
  backend(
    (path) =>
      path.endsWith("/result")
        ? json(
            ++checks === 1
              ? {
                  ...offer(false),
                  status: "UNAVAILABLE",
                  reasonCode: "PROVIDER_UNAVAILABLE",
                }
              : offer(false),
          )
        : undefined,
    { ...eligibility, simulated: false, renewal: offer(false) },
  );
  await show();
  expect(
    screen.getByText("Renewal not confirmed: credential service unavailable"),
  ).toBeDefined();
  expect(screen.queryByText("Replacement credential issued")).toBeNull();
  await click("Check renewal status");
  expect(
    screen
      .getByRole("link", { name: "Open wallet renewal offer" })
      .getAttribute("href"),
  ).toBe(offer(false).walletUri);
  expect(
    screen.queryByText("TEST MODE: simulated membership renewal"),
  ).toBeNull();
  expect(
    screen.queryByRole("button", { name: "Simulate successful issuance" }),
  ).toBeNull();
  expect(
    screen.getByText("Current membership expiry: 31 Dec 2026."),
  ).toBeDefined();
});

test.each([401, 403])(
  "a refused eligibility load (%s) exposes no renewal action",
  async (status) => {
    backend((path) =>
      path.endsWith("/renewal-eligibility") ? json({}, status) : undefined,
    );
    await show();
    expect(
      screen.getByText(
        status === 401
          ? "Sign in again to manage membership renewals."
          : "You do not have permission to manage this renewal.",
      ),
    ).toBeDefined();
    expect(
      screen.queryByRole("button", { name: "Request renewal" }),
    ).toBeNull();
  },
);

test("losing permission while polling hides wallet capabilities and stops retries", async () => {
  backend((path) => (path.endsWith("/result") ? json({}, 403) : undefined), {
    ...eligibility,
    simulated: false,
    renewal: offer(false),
  });
  await show();
  expect(
    screen.queryByRole("link", { name: "Open wallet renewal offer" }),
  ).toBeNull();
  expect(
    screen.queryByRole("button", { name: "Check renewal status" }),
  ).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(10_000));
  expect(
    fetchMock.mock.calls.filter(([path]) => String(path).endsWith("/result")),
  ).toHaveLength(1);
});

test("changing societies aborts an old poll and ignores its delayed issuance", async () => {
  let resolveOld!: (value: Response) => void;
  let signal: AbortSignal | null | undefined;
  backend(
    (path, init) => {
      if (path.endsWith("/result")) {
        signal = init?.signal;
        return new Promise<Response>((resolve) => {
          resolveOld = resolve;
        });
      }
      if (path === "/api/societies/film/renewal-eligibility")
        return json({
          ...eligibility,
          societyId: "film",
          societyName: "Film Society",
          renewal: null,
        });
    },
    { ...eligibility, renewal: offer() },
  );
  let view!: ReturnType<typeof render>;
  await act(async () => {
    view = render(<MembershipRenewal societyId="chess" />);
  });
  await act(async () => {
    view.rerender(<MembershipRenewal societyId="film" />);
  });
  expect(signal?.aborted).toBe(true);
  await act(async () => {
    resolveOld(json({ ...initial, status: "ISSUED" }));
  });
  expect(screen.getByText("Film Society")).toBeDefined();
  expect(screen.queryByText("Replacement credential issued")).toBeNull();
});

test("an executive approval clears the queue without extending membership", async () => {
  backend((path) =>
    path.endsWith("/approve")
      ? json({ ...initial, status: "APPROVED" })
      : undefined,
  );
  await act(async () => {
    render(<RenewalQueue societyId="chess" />);
  });
  await click("Approve renewal for Alice");
  expect(
    screen.getByText(
      /Alice's renewal approved.*Their expiry has not changed yet/,
    ),
  ).toBeDefined();
  expect(screen.getByText("No renewals awaiting approval.")).toBeDefined();
  expect(
    fetchMock.mock.calls.some(([path]) => String(path).endsWith("/offer")),
  ).toBe(false);
});

test("executive rejection requires a reason and sends it to the renewal endpoint", async () => {
  backend((path, init) => {
    if (path.endsWith("/reject")) {
      expect(JSON.parse(String(init?.body))).toEqual({
        reason: "Please update your details",
      });
      return json({
        ...initial,
        status: "REJECTED",
        reasonCode: "Please update your details",
      });
    }
  });
  await act(async () => {
    render(<RenewalQueue societyId="chess" />);
  });
  await click("Reject renewal for Alice");
  const dialog = screen.getByRole("dialog");
  expect(
    within(dialog).getByRole<HTMLButtonElement>("button", {
      name: "Reject renewal",
    }).disabled,
  ).toBe(true);
  fireEvent.change(screen.getByLabelText("Reason for rejection"), {
    target: { value: " Please update your details " },
  });
  await click("Reject renewal");
  expect(
    screen.getByText(
      /Alice's renewal rejected.*membership expiry has not changed/,
    ),
  ).toBeDefined();
});

test("renewal policy saves the enabled and approval toggles separately with CSRF", async () => {
  backend((path, init) => {
    if (path.endsWith("/renewal-policy") && init?.method === "PUT") {
      expect(JSON.parse(String(init.body))).toEqual({
        enabled: false,
        windowDays: 20,
        approvalRequired: false,
      });
      expect(new Headers(init.headers).get("X-XSRF-TOKEN")).toBe(
        "renewal-token",
      );
      return json(JSON.parse(String(init.body)));
    }
  });
  await act(async () => {
    render(<RenewalPolicyEditor societyId="chess" />);
  });
  fireEvent.click(screen.getByLabelText("Enable membership renewal"));
  fireEvent.click(screen.getByLabelText("Require executive approval"));
  fireEvent.change(
    screen.getByLabelText("Renewal window (days before expiry)"),
    { target: { value: "20" } },
  );
  await click("Save renewal policy");
  expect(screen.getByText("Renewal policy saved")).toBeDefined();
});

test("a failed policy save retains the draft and never reports success", async () => {
  backend((path, init) =>
    path.endsWith("/renewal-policy") && init?.method === "PUT"
      ? json({}, 503)
      : undefined,
  );
  await act(async () => {
    render(<RenewalPolicyEditor societyId="chess" />);
  });
  fireEvent.change(
    screen.getByLabelText("Renewal window (days before expiry)"),
    { target: { value: "25" } },
  );
  await click("Save renewal policy");
  expect(
    screen.getByLabelText<HTMLInputElement>(
      "Renewal window (days before expiry)",
    ).value,
  ).toBe("25");
  expect(screen.queryByText("Renewal policy saved")).toBeNull();
});
