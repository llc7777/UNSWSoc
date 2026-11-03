import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import { MembershipProof } from "../src/components/membership/MembershipProof";

const fetchMock = vi.fn<typeof fetch>();
const requestId = "a85bd568-215d-45be-8501-c21bb6bf3941";
const membershipId = "d6cc85cf-f009-4aba-b801-ec05f34ef612";
const now = new Date("2026-11-02T01:00:00Z");
const base = "/api/societies/chess/membership-proofs";

function json(body: unknown) {
  return new Response(JSON.stringify(body), {
    headers: { "Content-Type": "application/json" },
  });
}

function request(simulated: boolean) {
  return {
    requestId,
    simulated,
    walletUri: simulated
      ? `urn:unswsoc:simulated-proof:${requestId}`
      : "openid4vp://authorize?request_uri=https%3A%2F%2Fwallet.example%2Frequest",
    requestedClaims: ["membership_id", "society_id", "member"],
    expiresAt: new Date(now.getTime() + 3000).toISOString(),
  };
}

function result(
  status: string,
  simulated: boolean,
  reasonCode: string | null = null,
) {
  return {
    requestId,
    status,
    reasonCode,
    simulated,
    verifiedAt: status === "VERIFIED" ? now.toISOString() : null,
  };
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(now);
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

test("shows minimal claims and retries an outage through a final server check after the deadline", async () => {
  let polls = 0;
  fetchMock.mockImplementation(async (input) => {
    const path = String(input);
    if (path === "/api/auth/csrf") return json({});
    if (path === base) return json(request(false));
    polls++;
    if (polls === 1) throw new TypeError("Network lost");
    return json(result(polls < 3 ? "PENDING" : "EXPIRED", false));
  });
  render(<MembershipProof societyId="chess" />);
  expect(screen.getByText("Membership reference")).toBeDefined();
  expect(screen.getByText("Society reference")).toBeDefined();
  await act(async () =>
    fireEvent.click(
      screen.getByRole("button", { name: "Start membership check" }),
    ),
  );
  expect(
    screen
      .getByRole("link", { name: "Open credential wallet" })
      .getAttribute("href"),
  ).toBe(request(false).walletUri);
  expect(
    screen.getByText("The membership check could not be confirmed. Try again."),
  ).toBeDefined();
  await act(() => vi.advanceTimersByTimeAsync(2000));
  expect(screen.getByText("Waiting for the wallet")).toBeDefined();
  await act(() => vi.advanceTimersByTimeAsync(2000));
  expect(polls).toBe(3);
  expect(screen.getByText("This proof request has expired")).toBeDefined();
  expect(screen.queryByText("Current membership confirmed")).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(4000));
  expect(polls).toBe(3);
});

test("submits a simulated answer once, then rechecks server authority without reusing a success", async () => {
  let answered = false;
  let normalPolls = 0;
  fetchMock.mockImplementation(async (input) => {
    const path = String(input);
    if (path === "/api/auth/csrf") return json({});
    if (path === base) return json(request(true));
    if (path.endsWith("/members"))
      return json([{ membershipId, displayName: "Test member" }]);
    if (path.endsWith("/simulate")) {
      answered = true;
      return json(result("PENDING", true));
    }
    if (!answered) return json(result("PENDING", true));
    normalPolls++;
    return json(
      normalPolls === 1
        ? result("VERIFIED", true)
        : result("REFUSED", true, "STATUS_CHECK_FAILED"),
    );
  });
  render(<MembershipProof societyId="chess" />);
  await act(async () =>
    fireEvent.click(
      screen.getByRole("button", { name: "Start membership check" }),
    ),
  );
  expect(
    screen.getByText("TEST MODE: simulated membership proof"),
  ).toBeDefined();
  expect(
    screen.queryByRole("link", { name: "Open credential wallet" }),
  ).toBeNull();
  fireEvent.change(screen.getByLabelText("Test member"), {
    target: { value: membershipId },
  });
  await act(async () =>
    fireEvent.click(
      screen.getByRole("button", { name: "Submit simulated proof" }),
    ),
  );
  await act(() => vi.advanceTimersByTimeAsync(2000));
  expect(screen.getByText("Current membership confirmed")).toBeDefined();
  expect(
    fetchMock.mock.calls.filter(([path]) => String(path).endsWith("/simulate")),
  ).toHaveLength(1);
  await act(async () =>
    fireEvent.click(screen.getByRole("button", { name: "Check status again" })),
  );
  expect(screen.getByText("Credential status check failed")).toBeDefined();
  expect(screen.queryByText("Current membership confirmed")).toBeNull();
});
