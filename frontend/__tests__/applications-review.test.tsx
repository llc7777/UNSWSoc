import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { ApplicationsReview } from "../src/components/applications/ApplicationsReview";

const SOCIETY = "society-1";
const LIST_URL = `/api/societies/${SOCIETY}/applications`;
const JAMIE = {
  applicationId: "app-1",
  displayName: "Jamie Chen",
  appliedAt: "2026-10-10T09:30:00Z",
};
const ALEX = {
  applicationId: "app-2",
  displayName: "Alex Park",
  appliedAt: "2026-10-11T01:00:00Z",
};

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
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
  const buttons = Array.from(dialog.querySelectorAll("button")).filter(
    (b) => b.textContent === action,
  );
  fireEvent.click(buttons[0]);
}

test("lists pending applications with name and date only", async () => {
  fetchMock.mockResolvedValueOnce(json([JAMIE, ALEX]));

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(await screen.findByText("Jamie Chen")).toBeDefined();
  expect(screen.getByText("10 Oct 2026")).toBeDefined();
  expect(screen.getByText("Alex Park")).toBeDefined();
  expect(fetchMock).toHaveBeenCalledWith(
    LIST_URL,
    expect.objectContaining({ credentials: "same-origin" }),
  );
});

test("approving sends the CSRF token, removes the row and confirms", async () => {
  fetchMock
    .mockResolvedValueOnce(json([JAMIE, ALEX]))
    .mockResolvedValueOnce(json({ status: "ACTIVE" }));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Approve", "Jamie Chen");

  expect(await screen.findByText("Approved Jamie Chen")).toBeDefined();
  expect(
    screen.queryByRole("button", { name: "Approve Jamie Chen" }),
  ).toBeNull();
  expect(screen.getByText("Alex Park")).toBeDefined();
  const [url, init] = fetchMock.mock.calls[1];
  expect(url).toBe(`${LIST_URL}/app-1/approve`);
  expect(init?.method).toBe("POST");
  expect(new Headers(init?.headers).get("X-XSRF-TOKEN")).toBe("token-123");
});

test("rejecting removes the row and confirms", async () => {
  fetchMock
    .mockResolvedValueOnce(json([JAMIE]))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Reject", "Jamie Chen");

  expect(await screen.findByText("Rejected Jamie Chen")).toBeDefined();
  expect(fetchMock.mock.calls[1][0]).toBe(`${LIST_URL}/app-1/reject`);
  expect(screen.getByText("No pending applications")).toBeDefined();
});

test("an application another executive already decided is removed with a warning", async () => {
  fetchMock
    .mockResolvedValueOnce(json([JAMIE]))
    .mockResolvedValueOnce(json({}, 409));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Approve", "Jamie Chen");

  expect(
    await screen.findByText(/already decided by another executive/),
  ).toBeDefined();
  expect(screen.queryByText("Jamie Chen")).toBeNull();
});

test("a failed decision keeps the row and shows an error", async () => {
  fetchMock
    .mockResolvedValueOnce(json([JAMIE]))
    .mockResolvedValueOnce(json({}, 500));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Reject", "Jamie Chen");

  expect(
    await screen.findByText("Couldn't reject Jamie Chen. Please try again."),
  ).toBeDefined();
  await waitFor(() =>
    expect(
      screen.getByRole("button", { name: "Reject Jamie Chen" }),
    ).toBeDefined(),
  );
});

test("shows an empty state when nothing is pending", async () => {
  fetchMock.mockResolvedValueOnce(json([]));

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(await screen.findByText("No pending applications")).toBeDefined();
});

test("someone who is not an executive of the society is told so", async () => {
  fetchMock.mockResolvedValueOnce(json({}, 403));

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(
    await screen.findByText(
      "Only this society's executives can review its applications.",
    ),
  ).toBeDefined();
});
