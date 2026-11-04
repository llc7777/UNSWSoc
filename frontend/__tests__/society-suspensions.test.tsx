import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { SocietySuspensions } from "../src/components/admin/SocietySuspensions";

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

const chess = {
  id: "s-1",
  slug: "chess",
  name: "Chess Society",
  description: "We play chess",
  status: "APPROVED",
  rejectionReason: null,
  suspensionReason: null,
  createdAt: "2026-09-01T10:00:00Z",
};

const rowing = {
  ...chess,
  id: "s-2",
  slug: "rowing",
  name: "Rowing Club",
  status: "SUSPENDED",
  suspensionReason: "Unpaid venue fees",
};

function backend(
  societies: unknown[],
  change = () => new Response(null, { status: 200 }),
) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url.endsWith("/api/admin/societies")) {
      return json(societies);
    }
    if (url.endsWith("/api/auth/csrf")) {
      return new Response(null, { status: 204 });
    }
    if (url.includes("/api/admin/societies/s-")) {
      return change();
    }
    return new Response(null, { status: 404 });
  });
}

function postTo(path: string) {
  return fetchMock.mock.calls.find(([url]) => String(url).endsWith(path));
}

test("lists approved and suspended societies with the right action", async () => {
  backend([chess, rowing]);
  render(<SocietySuspensions />);

  expect(await screen.findByText("Chess Society")).toBeDefined();
  expect(screen.getByText("Unpaid venue fees")).toBeDefined();
  expect(screen.getByText("Suspended")).toBeDefined();
  expect(screen.getByRole("button", { name: "Suspend" })).toBeDefined();
  expect(screen.getByRole("button", { name: "Reactivate" })).toBeDefined();
});

test("suspending needs a reason, sends it and updates the row", async () => {
  backend([chess]);
  render(<SocietySuspensions />);

  fireEvent.click(await screen.findByRole("button", { name: "Suspend" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Suspend" }));
  expect(within(dialog).getByText("Give the executives a reason.")).toBeDefined();
  expect(postTo("/s-1/suspend")).toBeUndefined();

  fireEvent.change(within(dialog).getByLabelText("Reason"), {
    target: { value: "  Breach of the code of conduct  " },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Suspend" }));

  expect(await screen.findByText("Chess Society suspended")).toBeDefined();
  expect(JSON.parse(String(postTo("/s-1/suspend")?.[1]?.body))).toEqual({
    reason: "Breach of the code of conduct",
  });
  expect(screen.getByText("Breach of the code of conduct")).toBeDefined();
  expect(screen.getByRole("button", { name: "Reactivate" })).toBeDefined();
});

test("reactivating clears the reason and offers suspend again", async () => {
  backend([rowing]);
  render(<SocietySuspensions />);

  fireEvent.click(await screen.findByRole("button", { name: "Reactivate" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Reactivate" }));

  expect(await screen.findByText("Rowing Club reactivated")).toBeDefined();
  expect(postTo("/s-2/reactivate")?.[1]?.method).toBe("POST");
  expect(screen.queryByText("Unpaid venue fees")).toBeNull();
  expect(screen.getByRole("button", { name: "Suspend" })).toBeDefined();
});

test("a society another admin already changed explains the conflict", async () => {
  backend([rowing], () => json({ status: 409 }, 409));
  render(<SocietySuspensions />);

  fireEvent.click(await screen.findByRole("button", { name: "Reactivate" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Reactivate" }));

  expect(
    await screen.findByText(
      "Someone already changed this society's status. Refresh to see it.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Unpaid venue fees")).toBeDefined();
});

test("a failed load says so", async () => {
  fetchMock.mockResolvedValue(new Response(null, { status: 500 }));
  render(<SocietySuspensions />);

  expect(
    await screen.findByText("Unable to load societies. Refresh to try again."),
  ).toBeDefined();
});
