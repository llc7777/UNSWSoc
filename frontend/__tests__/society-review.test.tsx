import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { SocietyReview } from "../src/components/admin/SocietyReview";

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

const robotics = {
  id: "s-1",
  slug: "robotics-club",
  name: "Robotics Club",
  description: "We build robots",
  status: "PENDING",
  rejectionReason: null,
  createdAt: "2026-10-14T10:00:00Z",
};

function backend(
  pending: unknown[],
  decision = () => json({ ...robotics, status: "APPROVED" }),
) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url.endsWith("/api/admin/societies/pending")) {
      return json(pending);
    }
    if (url.endsWith("/api/auth/csrf")) {
      return new Response(null, { status: 204 });
    }
    if (url.includes("/api/admin/societies/s-1/")) {
      return decision();
    }
    return new Response(null, { status: 404 });
  });
}

test("nothing pending shows the empty state", async () => {
  backend([]);
  render(<SocietyReview />);

  expect(await screen.findByText("No requests waiting")).toBeDefined();
});

test("approving removes the request and confirms", async () => {
  backend([robotics]);
  render(<SocietyReview />);

  fireEvent.click(await screen.findByRole("button", { name: "Approve" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Approve" }));

  expect(await screen.findByText("Robotics Club approved")).toBeDefined();
  expect(screen.queryByText("We build robots")).toBeNull();
  const call = fetchMock.mock.calls.find(([url]) =>
    String(url).endsWith("/s-1/approve"),
  );
  expect(call?.[1]?.method).toBe("POST");
});

test("rejecting needs a reason and sends it", async () => {
  backend([robotics], () => json({ ...robotics, status: "REJECTED" }));
  render(<SocietyReview />);

  fireEvent.click(await screen.findByRole("button", { name: "Reject" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Reject" }));
  expect(within(dialog).getByText("Give the student a reason.")).toBeDefined();

  fireEvent.change(within(dialog).getByLabelText("Reason"), {
    target: { value: "Duplicate of RoboSoc" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Reject" }));

  expect(await screen.findByText("Robotics Club rejected")).toBeDefined();
  const call = fetchMock.mock.calls.find(([url]) =>
    String(url).endsWith("/s-1/reject"),
  );
  expect(JSON.parse(String(call?.[1]?.body))).toEqual({
    reason: "Duplicate of RoboSoc",
  });
});

test("a request someone else already reviewed explains the conflict", async () => {
  backend([robotics], () => json({ status: 409 }, 409));
  render(<SocietyReview />);

  fireEvent.click(await screen.findByRole("button", { name: "Approve" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Approve" }));

  expect(
    await screen.findByText("Someone already reviewed this request."),
  ).toBeDefined();
});
