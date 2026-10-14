import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { RequestSociety } from "../src/components/societies/RequestSociety";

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

function backend(onCreate: () => Response, mine: unknown[] = []) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url.endsWith("/api/societies/requests/mine")) {
      return json(mine);
    }
    if (url.endsWith("/api/auth/csrf")) {
      return new Response(null, { status: 204 });
    }
    if (url.endsWith("/api/societies/requests")) {
      return onCreate();
    }
    return new Response(null, { status: 404 });
  });
}

function fill(name: string, description: string) {
  fireEvent.change(screen.getByLabelText("Society name"), {
    target: { value: name },
  });
  fireEvent.change(screen.getByLabelText("Description"), {
    target: { value: description },
  });
  fireEvent.click(screen.getByRole("button", { name: "Send request" }));
}

test("a request is sent and appears as pending", async () => {
  backend(() => json(robotics, 201));
  render(<RequestSociety />);

  fill(" Robotics Club ", "We build robots");

  expect(
    await screen.findByText("Request sent for Robotics Club"),
  ).toBeDefined();
  expect(screen.getByText("Pending")).toBeDefined();
  const create = fetchMock.mock.calls.find(([url]) =>
    String(url).endsWith("/api/societies/requests"),
  );
  expect(create?.[1]?.method).toBe("POST");
  expect(JSON.parse(String(create?.[1]?.body))).toEqual({
    name: "Robotics Club",
    description: "We build robots",
  });
});

test("a duplicate name explains why it was refused", async () => {
  backend(() => json({ status: 409 }, 409));
  render(<RequestSociety />);

  fill("Chess Society", "Chess");

  expect(
    await screen.findByText(/already exists or is waiting for review/),
  ).toBeDefined();
});

test("existing requests show their status and rejection reason", async () => {
  backend(
    () => json(robotics, 201),
    [
      {
        ...robotics,
        status: "REJECTED",
        rejectionReason: "Duplicate of RoboSoc",
      },
    ],
  );
  render(<RequestSociety />);

  expect(await screen.findByText("Duplicate of RoboSoc")).toBeDefined();
  expect(screen.getByText("Rejected")).toBeDefined();
});
