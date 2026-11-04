import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { AppShell } from "../src/components/layout/AppShell";
import { displayNameError } from "../src/components/profile/ChooseDisplayName";
import { AuthProvider } from "../src/lib/auth";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();
let me: { displayName: string; displayNameRequired: boolean };
let saveStatus: number;

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

// Set to make /auth/me fail once the name is saved (an outage right after the PUT)
let meDownAfterSave = false;
let meDown = false;

beforeEach(() => {
  me = { displayName: "UNSW student", displayNameRequired: true };
  saveStatus = 200;
  meDownAfterSave = false;
  meDown = false;
  document.cookie = "XSRF-TOKEN=token-123";
  vi.stubGlobal("fetch", fetchMock);
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    if (url.endsWith("/api/auth/me")) {
      if (meDown) return new Response(null, { status: 503 });
      return json({ userId: "u-1", roles: ["STUDENT"], ...me });
    }
    if (url.endsWith("/api/me/display-name") && init?.method === "PUT") {
      if (saveStatus !== 200) {
        return json({ status: saveStatus, code: "BAD_REQUEST" }, saveStatus);
      }
      const { displayName } = JSON.parse(String(init.body)) as {
        displayName: string;
      };
      me = { displayName, displayNameRequired: false };
      if (meDownAfterSave) meDown = true;
      return json({ displayName });
    }
    return json({}, 404);
  });
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

function renderShell() {
  render(
    <AuthProvider>
      <AppShell>
        <p>Dashboard content</p>
      </AppShell>
    </AuthProvider>,
  );
}

test("a new account is asked for a display name instead of seeing the page", async () => {
  renderShell();

  expect(
    await screen.findByRole("heading", { name: "Choose your display name" }),
  ).toBeDefined();
  expect(screen.queryByText("Dashboard content")).toBeNull();
});

test("saving a name shows the page", async () => {
  renderShell();

  fireEvent.change(await screen.findByLabelText("Display name"), {
    target: { value: "Alex N." },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save and continue" }));

  expect(await screen.findByText("Dashboard content")).toBeDefined();
  const save = fetchMock.mock.calls.find(([url]) =>
    String(url).endsWith("/api/me/display-name"),
  );
  expect(save?.[1]?.method).toBe("PUT");
});

test("if the account can't be reloaded after saving, the step says so instead of staying on Saving", async () => {
  meDownAfterSave = true;
  renderShell();

  fireEvent.change(await screen.findByLabelText("Display name"), {
    target: { value: "Alex N." },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save and continue" }));

  expect(
    await screen.findByText(
      "Your name was saved, but we couldn't load your account. Try again.",
    ),
  ).toBeDefined();
  expect(
    screen.getByRole("button", { name: "Save and continue" }),
  ).toHaveProperty("disabled", false);

  // Once the backend is back, trying again gets through
  meDown = false;
  meDownAfterSave = false;
  fireEvent.click(screen.getByRole("button", { name: "Save and continue" }));
  expect(await screen.findByText("Dashboard content")).toBeDefined();
});

test("an invalid name is explained without asking the backend", async () => {
  renderShell();

  fireEvent.change(await screen.findByLabelText("Display name"), {
    target: { value: "z1234567" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save and continue" }));

  expect(
    await screen.findByText(
      "Use letters, spaces, hyphens, apostrophes or full stops only. No numbers.",
    ),
  ).toBeDefined();
  expect(
    fetchMock.mock.calls.some(([url]) =>
      String(url).endsWith("/api/me/display-name"),
    ),
  ).toBe(false);
});

test("a name the backend refuses keeps the student on the step", async () => {
  saveStatus = 400;
  renderShell();

  fireEvent.change(await screen.findByLabelText("Display name"), {
    target: { value: "Alex" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save and continue" }));

  expect(
    await screen.findByText(
      "That name can't be used. Use letters, spaces, hyphens, apostrophes or full stops only.",
    ),
  ).toBeDefined();
  expect(screen.queryByText("Dashboard content")).toBeNull();
});

test("an account that already has a name goes straight to the page", async () => {
  me = { displayName: "Alex N.", displayNameRequired: false };
  renderShell();

  expect(await screen.findByText("Dashboard content")).toBeDefined();
});

test("the name rules match the backend", () => {
  expect(displayNameError("Alex N.")).toBeUndefined();
  expect(displayNameError("O'Brien")).toBeUndefined();
  expect(displayNameError("Zoe\u0308")).toBeUndefined();
  expect(displayNameError("김민준")).toBeUndefined();
  expect(displayNameError("A")).toBe("Use 2 to 50 characters.");
  // Invisible combining characters on their own are not a name
  expect(displayNameError("\u034F\u034F")).toBe(
    "Use letters, spaces, hyphens, apostrophes or full stops only. No numbers.",
  );
  // Hangul fillers are letters but invisible
  for (const filler of [
    "\u3164\u3164",
    "\u115F\u115F",
    "\u1160\u1160",
    "\uFFA0\uFFA0",
  ]) {
    expect(displayNameError(filler)).toBe(
      "Use letters, spaces, hyphens, apostrophes or full stops only. No numbers.",
    );
  }
  expect(displayNameError("unsw student")).toBe(
    "Choose a name other than UNSW student.",
  );
});
