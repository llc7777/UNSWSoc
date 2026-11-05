import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { ApplicationsReview } from "../src/components/applications/ApplicationsReview";

const SOCIETY = "society-1";
const BASE = `/api/societies/${SOCIETY}`;
const ALEX = {
  applicationId: "app-1",
  displayName: "Alex N.",
  appliedAt: "2026-10-02T01:00:00Z",
};
const JAMIE = {
  applicationId: "app-2",
  displayName: "Jamie P.",
  appliedAt: "2026-10-01T01:00:00Z",
};
const CHRIS = {
  membershipId: "m-1",
  displayName: "Chris D.",
  joinedAt: "2026-08-14T01:00:00Z",
  expiresAt: "2026-12-31T12:59:59Z",
  status: "ACTIVE",
  revokedAt: null,
  revocationReason: null,
};
const MINE = [
  // As the backend sends it: status and suspensionReason are always there
  {
    societyId: SOCIETY,
    name: "UNSW Robotics Society",
    pendingApplications: 2,
    status: "APPROVED",
    suspensionReason: null,
  },
];

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

// Answers the loads by URL; `decision` answers any decision, `members` the list after one
function backend({
  applications = [ALEX, JAMIE],
  members = [CHRIS] as unknown[],
  decision,
  membersAfter,
  memberRefreshFailures = 0,
  memberRefreshStatus = 503,
  listStatus = 200,
  mine = MINE as unknown[],
}: {
  applications?: unknown;
  members?: unknown[];
  decision?: Response;
  membersAfter?: unknown[];
  memberRefreshFailures?: number;
  memberRefreshStatus?: number;
  listStatus?: number;
  mine?: unknown[];
}) {
  let decided = false;
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    if (url === "/api/executive/societies") return json(mine);
    if (url === `${BASE}/applications`) return json(applications, listStatus);
    if (url === `${BASE}/renewals`) return json([]);
    if (url === `${BASE}/members`) {
      if (decided && memberRefreshFailures-- > 0)
        return json({}, memberRefreshStatus);
      return json(decided && membersAfter ? membersAfter : members);
    }
    if (init?.method === "POST") {
      decided = true;
      return decision ?? new Response(null, { status: 500 });
    }
    return new Response(null, { status: 404 });
  });
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  document.cookie = "XSRF-TOKEN=token-123";
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

async function confirm(action: "Approve" | "Reject", name: string) {
  fireEvent.click(
    await screen.findByRole("button", { name: `${action} ${name}` }),
  );
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: action }));
}

test("shows the society's pending applications with name and date only, and its member count", async () => {
  backend({});

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(
    await screen.findByRole("heading", { name: "UNSW Robotics Society" }),
  ).toBeDefined();
  expect(screen.getByText("Alex N.")).toBeDefined();
  expect(screen.getByText("2 Oct 2026")).toBeDefined();
  expect(screen.getByRole("columnheader", { name: "Actions" })).toBeDefined();
  expect(screen.getByRole("button", { name: /Members/ }).textContent).toContain(
    "1",
  );
  expect(
    screen
      .getByRole("link", { name: "Edit society page" })
      .getAttribute("href"),
  ).toBe(`/my-society/${SOCIETY}/edit`);
});

test("the Members tab lists members with when they joined and their membership", async () => {
  backend({});
  render(<ApplicationsReview societyId={SOCIETY} />);

  fireEvent.click(await screen.findByRole("button", { name: /Members/ }));

  expect(screen.getByText("Chris D.")).toBeDefined();
  expect(screen.getByText("14 Aug 2026")).toBeDefined();
  expect(screen.getByText("Active until 31 Dec 2026")).toBeDefined();
});

test("approving confirms the expiry, sends the CSRF token and shows the new member", async () => {
  const alexMember = {
    ...CHRIS,
    membershipId: "m-2",
    displayName: "Alex N.",
    joinedAt: "2026-10-02T01:00:00Z",
  };
  backend({
    decision: json({ status: "ACTIVE", expiresAt: "2026-12-31T12:59:59Z" }),
    membersAfter: [alexMember, CHRIS],
  });
  render(<ApplicationsReview societyId={SOCIETY} />);

  fireEvent.click(
    await screen.findByRole("button", { name: "Approve Alex N." }),
  );
  expect(
    await screen.findByText(
      /Their membership becomes Active with an expiry of 31 Dec \d{4}\./,
    ),
  ).toBeDefined();
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", { name: "Approve" }),
  );

  expect(
    await screen.findByText(
      "Alex N. approved · membership Active until 31 Dec 2026",
    ),
  ).toBeDefined();
  expect(screen.getAllByText("Active until 31 Dec 2026")).toHaveLength(2);
  expect(screen.queryByRole("button", { name: "Approve Alex N." })).toBeNull();
  const decision = fetchMock.mock.calls.find(
    ([, init]) => init?.method === "POST",
  );
  expect(decision?.[0]).toBe(`${BASE}/applications/app-1/approve`);
  expect(new Headers(decision?.[1]?.headers).get("X-XSRF-TOKEN")).toBe(
    "token-123",
  );
});

test("rejecting keeps the row below the table with a Rejected badge", async () => {
  backend({ decision: new Response(null, { status: 204 }) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Reject", "Jamie P.");

  expect(
    await screen.findByText("Jamie P. rejected · status Rejected"),
  ).toBeDefined();
  const list = screen.getByRole("list", { name: "Rejected just now" });
  expect(within(list).getByText("Jamie P.")).toBeDefined();
  expect(within(list).getByText("Rejected")).toBeDefined();
  expect(screen.getByRole("button", { name: "Approve Alex N." })).toBeDefined();
});

test.each([503, 409])(
  "approval stays successful when member refresh returns %s, and retry only refreshes",
  async (memberRefreshStatus) => {
    backend({
      members: [],
      decision: json({ expiresAt: "2026-12-31T12:59:59Z" }),
      membersAfter: [{ ...CHRIS, displayName: ALEX.displayName }],
      memberRefreshFailures: 1,
      memberRefreshStatus,
    });
    render(<ApplicationsReview societyId={SOCIETY} />);

    await confirm("Approve", ALEX.displayName);

    expect(
      await screen.findByText(
        "Approval saved. The member list could not be refreshed.",
      ),
    ).toBeDefined();
    expect(
      screen.getByText(
        "Alex N. approved · membership Active until 31 Dec 2026",
      ),
    ).toBeDefined();
    expect(screen.queryByText(/Unable to approve/)).toBeNull();
    expect(screen.queryByText(/already decided/)).toBeNull();
    expect(screen.queryByText("No members yet")).toBeNull();

    fireEvent.click(screen.getByRole("button", { name: "Refresh members" }));

    expect(await screen.findByText(ALEX.displayName)).toBeDefined();
    expect(
      screen.queryByRole("button", { name: "Refresh members" }),
    ).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Applications/ }));
    expect(
      screen.queryByRole("button", { name: "Approve Alex N." }),
    ).toBeNull();
    expect(
      screen.getByRole("button", { name: "Approve Jamie P." }),
    ).toBeDefined();
    expect(
      fetchMock.mock.calls.filter(([, init]) => init?.method === "POST"),
    ).toHaveLength(1);
  },
);

test.each(["{not json", '{"expiresAt":"invalid"}', "{}"])(
  "approval stays successful when its response details cannot be used: %s",
  async (body) => {
    backend({
      decision: new Response(body, { status: 200 }),
      membersAfter: [{ ...CHRIS, displayName: ALEX.displayName }],
    });
    render(<ApplicationsReview societyId={SOCIETY} />);

    await confirm("Approve", ALEX.displayName);

    expect(
      await screen.findByText("Alex N. approved · membership Active"),
    ).toBeDefined();
    expect(await screen.findByText(ALEX.displayName)).toBeDefined();
    expect(screen.queryByText(/Unable to approve/)).toBeNull();
  },
);

test("an application another executive already decided is removed with a warning", async () => {
  backend({ applications: [ALEX], decision: json({}, 409) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Approve", "Alex N.");

  expect(
    await screen.findByText(/already decided by another executive/),
  ).toBeDefined();
  expect(screen.getByText("No pending applications")).toBeDefined();
});

test("a failed decision keeps the row and says so", async () => {
  backend({ applications: [JAMIE], decision: json({}, 500) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Reject", "Jamie P.");

  expect(
    await screen.findByText("Unable to reject this application. Try again."),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Reject Jamie P." })).toBeDefined();
});

test("an executive of another society gets the access denied panel", async () => {
  backend({ listStatus: 403 });

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
  expect(screen.queryByRole("link", { name: "Edit society page" })).toBeNull();
  expect(
    screen
      .getByRole("link", { name: "Back to my society" })
      .getAttribute("href"),
  ).toBe("/my-society");
});

test("a suspended society tells its executives why", async () => {
  backend({
    mine: [
      {
        ...MINE[0],
        status: "SUSPENDED",
        suspensionReason: "Breach of the code of conduct",
      },
    ],
  });

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(await screen.findByText("This society is suspended")).toBeDefined();
  expect(
    screen.getByText(/Reason from the admin: "Breach of the code of conduct"/),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Renewals" })).toBeNull();
  expect(
    fetchMock.mock.calls.some(([url]) => String(url) === `${BASE}/renewals`),
  ).toBe(false);
});

test("an active society shows no suspension notice", async () => {
  backend({
    mine: [{ ...MINE[0], status: "APPROVED", suspensionReason: null }],
  });

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(
    await screen.findByRole("heading", { name: "UNSW Robotics Society" }),
  ).toBeDefined();
  expect(screen.queryByText("This society is suspended")).toBeNull();
  expect(
    screen.getByRole("link", { name: "Event check-in" }).getAttribute("href"),
  ).toBe(`/my-society/${SOCIETY}/events/check-in`);
  fireEvent.click(screen.getByRole("button", { name: "Renewals" }));
  expect(
    await screen.findByText("No renewals awaiting approval."),
  ).toBeDefined();
  expect(
    screen.getByRole("heading", { name: "Membership renewals" }),
  ).toBeDefined();
});

async function revoke(name: string, reason?: string) {
  fireEvent.click(await screen.findByRole("button", { name: /Members/ }));
  fireEvent.click(
    await screen.findByRole("button", { name: `Revoke ${name}` }),
  );
  const dialog = await screen.findByRole("dialog");
  if (reason !== undefined) {
    fireEvent.change(within(dialog).getByRole("textbox", { name: "Reason" }), {
      target: { value: reason },
    });
  }
  fireEvent.click(within(dialog).getByRole("button", { name: "Revoke" }));
  return dialog;
}

const REVOKED_CHRIS = {
  ...CHRIS,
  status: "REVOKED",
  revokedAt: "2026-11-03T01:00:00Z",
  revocationReason: "Left the club",
};

test("revoking needs a reason and sends nothing without one", async () => {
  backend({});
  render(<ApplicationsReview societyId={SOCIETY} />);

  await revoke("Chris D.");

  expect(
    await screen.findByText("Give a reason for revoking this membership."),
  ).toBeDefined();
  expect(
    fetchMock.mock.calls.filter(([, init]) => init?.method === "POST"),
  ).toHaveLength(0);
});

test("revoking sends the reason and the CSRF token, then shows the member as Revoked with the date and reason", async () => {
  backend({ decision: json(REVOKED_CHRIS) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await revoke("Chris D.", "  Left the club ");

  expect(
    await screen.findByText("Chris D.'s membership revoked · status Revoked"),
  ).toBeDefined();
  const post = fetchMock.mock.calls.find(([, init]) => init?.method === "POST");
  expect(String(post?.[0])).toBe(`${BASE}/members/m-1/revoke`);
  expect(new Headers(post?.[1]?.headers).get("X-XSRF-TOKEN")).toBe("token-123");
  expect(JSON.parse(String(post?.[1]?.body))).toEqual({
    reason: "Left the club",
  });
  expect(screen.getByText("Revoked")).toBeDefined();
  expect(screen.getByText(/Revoked 3 Nov 2026 · Left the club/)).toBeDefined();
  // Nothing left to revoke on that row
  expect(screen.queryByRole("button", { name: "Revoke Chris D." })).toBeNull();
});

test("a member who is already revoked has no Revoke button", async () => {
  backend({ members: [REVOKED_CHRIS] });
  render(<ApplicationsReview societyId={SOCIETY} />);

  fireEvent.click(await screen.findByRole("button", { name: /Members/ }));

  expect(screen.getByText(/Revoked 3 Nov 2026 · Left the club/)).toBeDefined();
  expect(screen.queryByRole("button", { name: /^Revoke / })).toBeNull();
});

test("a member another executive already revoked is refreshed with a warning", async () => {
  backend({
    decision: json({ status: 409 }, 409),
    membersAfter: [REVOKED_CHRIS],
  });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await revoke("Chris D.", "Duplicate");

  expect(
    await screen.findByText(/membership was already changed/),
  ).toBeDefined();
  expect(await screen.findByText(/Revoked 3 Nov 2026/)).toBeDefined();
});

test("a revocation that succeeds but returns an unreadable body is not reported as failed", async () => {
  backend({
    decision: new Response("not json", { status: 200 }),
    membersAfter: [REVOKED_CHRIS],
  });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await revoke("Chris D.", "Left the club");

  expect(
    await screen.findByText("Chris D.'s membership revoked · status Revoked"),
  ).toBeDefined();
  expect(screen.queryByText(/could not be revoked/)).toBeNull();
  expect(await screen.findByText(/Revoked 3 Nov 2026/)).toBeDefined();
});

test("a successful revocation whose JSON has the wrong shape still retires the row and reloads the list", async () => {
  for (const body of [{}, null, [], { membershipId: "other" }]) {
    backend({
      decision: json(body),
      membersAfter: [REVOKED_CHRIS],
    });
    render(<ApplicationsReview societyId={SOCIETY} />);

    await revoke("Chris D.", "Left the club");

    expect(
      await screen.findByText("Chris D.'s membership revoked · status Revoked"),
    ).toBeDefined();
    expect(screen.queryByText(/could not be revoked/)).toBeNull();
    expect(await screen.findByText(/Revoked 3 Nov 2026/)).toBeDefined();
    // Nothing left to revoke on that row, so no second mutation is offered
    expect(
      screen.queryByRole("button", { name: "Revoke Chris D." }),
    ).toBeNull();
    cleanup();
    fetchMock.mockReset();
  }
});

test("when the member list cannot be reloaded after a revoke, the row still shows Revoked with no Revoke button", async () => {
  backend({
    decision: new Response("not json", { status: 200 }),
    memberRefreshFailures: 1,
  });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await revoke("Chris D.", "Left the club");

  expect(
    await screen.findByText(
      /Revocation saved\. The member list could not be refreshed/,
    ),
  ).toBeDefined();
  expect(screen.getByText(/Revoked .* · Left the club/)).toBeDefined();
  expect(screen.queryByRole("button", { name: "Revoke Chris D." })).toBeNull();
});

test("revoking your own membership is refused inside the dialog, which keeps the reason", async () => {
  backend({ decision: json({ status: 422 }, 422) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  const dialog = await revoke("Chris D.", "Self");

  expect(
    await within(dialog).findByText("You can't revoke your own membership."),
  ).toBeDefined();
  expect(
    (
      within(dialog).getByRole("textbox", {
        name: "Reason",
      }) as HTMLTextAreaElement
    ).value,
  ).toBe("Self");
});

test("revoking the last president says so, keeps the reason and does not report the member as changed", async () => {
  backend({
    decision: json({ status: 409, code: "LAST_PRESIDENT" }, 409),
  });
  render(<ApplicationsReview societyId={SOCIETY} />);

  const dialog = await revoke("Chris D.", "Coup");

  expect(
    await within(dialog).findByText(
      "Assign another president before revoking the last one.",
    ),
  ).toBeDefined();
  expect(screen.queryByText(/was already changed/)).toBeNull();
  expect(
    (
      within(dialog).getByRole("textbox", {
        name: "Reason",
      }) as HTMLTextAreaElement
    ).value,
  ).toBe("Coup");
});

test("a failed revocation keeps the member active, says so and keeps the typed reason for a retry", async () => {
  backend({ decision: new Response(null, { status: 500 }) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  const dialog = await revoke("Chris D.", "A long reason worth keeping");

  expect(await within(dialog).findByText(/could not be revoked/)).toBeDefined();
  expect(
    (
      within(dialog).getByRole("textbox", {
        name: "Reason",
      }) as HTMLTextAreaElement
    ).value,
  ).toBe("A long reason worth keeping");
  // The dialog stays open, so Revoke can be confirmed again
  expect(within(dialog).getByRole("button", { name: "Revoke" })).toBeDefined();
  expect(screen.getByText("Active until 31 Dec 2026")).toBeDefined();
});

test("the dialog closes once the revocation goes through", async () => {
  backend({ decision: json(REVOKED_CHRIS) });
  render(<ApplicationsReview societyId={SOCIETY} />);

  await revoke("Chris D.", "Left the club");

  expect(await screen.findByText(/Revoked 3 Nov 2026/)).toBeDefined();
  expect(screen.queryByRole("dialog")).toBeNull();
});

test("a member list in the wrong shape shows the load error, not a broken table", async () => {
  // A member without a status: the page would otherwise render an empty badge for it
  backend({ members: [{ ...CHRIS, status: undefined }] });
  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(await screen.findByText("Unable to load your society")).toBeDefined();
  expect(screen.queryByRole("table")).toBeNull();
});
