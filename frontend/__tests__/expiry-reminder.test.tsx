import { afterEach, expect, test } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { ExpiryReminder } from "../src/components/dashboard/ExpiryReminder";

const NOW = Date.parse("2026-12-20T00:00:00Z");

function membership(
  societyName: string,
  status: "ACTIVE" | "EXPIRED" | "REVOKED",
  expiresAt: string | null,
) {
  return {
    societyId: `${societyName}-id`,
    societyName,
    status,
    joinedAt: "2026-02-01T00:00:00Z",
    expiresAt,
    revokedAt: status === "REVOKED" ? "2026-11-03T01:00:00Z" : null,
  };
}

afterEach(() => {
  cleanup();
});

test("warns about an active membership ending within 14 days", () => {
  render(
    <ExpiryReminder
      now={NOW}
      memberships={[membership("Chess Club", "ACTIVE", "2026-12-31T12:59:59Z")]}
    />,
  );

  expect(screen.getByText("A membership ends soon")).toBeDefined();
  expect(screen.getByText("Chess Club ends on 31 Dec 2026.")).toBeDefined();
});

test("lists several ending memberships soonest first", () => {
  render(
    <ExpiryReminder
      now={NOW}
      memberships={[
        membership("Chess Club", "ACTIVE", "2026-12-31T12:59:59Z"),
        membership("Film Society", "ACTIVE", "2026-12-24T12:59:59Z"),
      ]}
    />,
  );

  expect(screen.getByText("2 memberships end soon")).toBeDefined();
  expect(
    screen.getAllByRole("listitem").map((item) => item.textContent),
  ).toEqual([
    "Film Society ends on 24 Dec 2026.",
    "Chess Club ends on 31 Dec 2026.",
  ]);
});

test("shows nothing for memberships that end later, have ended or have no expiry", () => {
  const { container } = render(
    <ExpiryReminder
      now={NOW}
      memberships={[
        membership("Chess Club", "ACTIVE", "2027-03-01T00:00:00Z"),
        membership("Film Society", "EXPIRED", "2026-12-24T12:59:59Z"),
        membership("Robotics Society", "REVOKED", "2026-12-24T12:59:59Z"),
        membership("Coding Club", "ACTIVE", null),
        membership("Debating Club", "ACTIVE", "2026-12-19T00:00:00Z"),
      ]}
    />,
  );

  expect(container.textContent).toBe("");
});
