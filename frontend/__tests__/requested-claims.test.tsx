import { afterEach, expect, test } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";
import { RequestedClaims } from "../src/components/shared/RequestedClaims";
import { claimLabel } from "../src/lib/claims";

afterEach(cleanup);

test("lists each requested claim by name with its purpose", () => {
  render(
    <RequestedClaims
      claims={["membership_id", "society_id", "member"]}
      purpose="To confirm membership."
    />,
  );

  const panel = screen.getByRole("region", { name: "Information requested" });
  expect(within(panel).getByText("To confirm membership.")).toBeDefined();
  expect(
    within(panel).getByText(/Only these 3 claims are requested/),
  ).toBeDefined();
  const rows = within(panel).getAllByRole("listitem");
  expect(rows.map((row) => row.textContent)).toEqual([
    "Membership referenceRequired",
    "Society referenceRequired",
    "Current membership statusRequired",
  ]);
});

test("the heading is announced once, at the level the page asks for", () => {
  render(
    <RequestedClaims claims={["member"]} purpose="Why." headingLevel={3} />,
  );

  expect(
    screen.getAllByRole("heading", { name: "Information requested" }),
  ).toHaveLength(1);
  expect(
    screen.getByRole("heading", { name: "Information requested", level: 3 }).id,
  ).toBe(
    screen
      .getByRole("region", { name: "Information requested" })
      .getAttribute("aria-labelledby"),
  );
});

test("a single claim reads naturally", () => {
  render(<RequestedClaims claims={["enrolled"]} purpose="Why." />);

  expect(screen.getByText(/Only this claim is requested/)).toBeDefined();
});

test("an unknown claim falls back to a readable name", () => {
  expect(claimLabel("date_of_birth")).toBe("Date of birth");
  expect(claimLabel("givenName")).toBe("Given name");
});
