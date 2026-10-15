import { afterEach, expect, test } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { AccessDenied } from "../src/components/layout/AccessDenied";

afterEach(cleanup);

test("says the role cannot do this and that nothing changed", () => {
  render(<AccessDenied />);

  expect(screen.getByRole("alert").textContent).toContain(
    "Access denied (403)",
  );
  expect(
    screen.getByText(
      "Your role cannot perform this action. Nothing was changed.",
    ),
  ).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: "Back to dashboard" })
      .getAttribute("href"),
  ).toBe("/dashboard");
});

test("the way back can be changed", () => {
  render(<AccessDenied backHref="/societies" backLabel="Back to societies" />);

  expect(
    screen
      .getByRole("link", { name: "Back to societies" })
      .getAttribute("href"),
  ).toBe("/societies");
});
