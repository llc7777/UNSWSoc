import { afterEach, expect, test } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import SignedOutPage from "../src/app/signed-out/page";

afterEach(cleanup);

test("confirms the session ended and offers to sign in again", () => {
  render(<SignedOutPage />);

  expect(
    screen.getByRole("heading", { name: "You have been signed out" }),
  ).toBeDefined();
  expect(screen.getByText(/invalidated on the server/)).toBeDefined();
  // Storyboard 6: back to the landing page, which then offers sign-in
  expect(
    screen.getByRole("link", { name: "Sign in again" }).getAttribute("href"),
  ).toBe("/");
});
