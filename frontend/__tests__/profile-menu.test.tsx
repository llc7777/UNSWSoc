import { afterEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { ProfileMenu } from "../src/components/shared/ProfileMenu";

afterEach(cleanup);

function renderMenu(props: Partial<Parameters<typeof ProfileMenu>[0]> = {}) {
  const onSignOut = vi.fn();
  render(
    <div>
      <ProfileMenu
        name="Alex N."
        badge="Verified student"
        sessionMinutes={30}
        onSignOut={onSignOut}
        {...props}
      />
      <p>elsewhere</p>
    </div>,
  );
  return { onSignOut };
}

const avatar = () => screen.getByRole("button", { name: "Account menu" });

test("is closed until the avatar is used, and shows the initials", () => {
  renderMenu();

  expect(avatar().textContent).toBe("AN");
  expect(avatar().getAttribute("aria-expanded")).toBe("false");
  expect(screen.queryByRole("menu")).toBeNull();
});

test("shows who is signed in, their role, the session length and the actions", () => {
  renderMenu();
  fireEvent.click(avatar());

  expect(avatar().getAttribute("aria-expanded")).toBe("true");
  expect(screen.getByText("Alex N.")).toBeDefined();
  expect(screen.getByText("Verified student")).toBeDefined();
  expect(
    screen.getByText("Session ends after 30 min inactivity"),
  ).toBeDefined();
  expect(
    screen.getByRole("menuitem", { name: "My dashboard" }).getAttribute("href"),
  ).toBe("/dashboard");
  expect(screen.getByRole("menuitem", { name: "Sign out" })).toBeDefined();
});

test("leaves out the session line when the backend does not say how long it is", () => {
  renderMenu({ sessionMinutes: undefined });
  fireEvent.click(avatar());

  expect(screen.queryByText(/Session ends after/)).toBeNull();
});

test("Sign out closes the menu and signs out", () => {
  const { onSignOut } = renderMenu();
  fireEvent.click(avatar());

  fireEvent.click(screen.getByRole("menuitem", { name: "Sign out" }));

  expect(onSignOut).toHaveBeenCalledOnce();
  expect(screen.queryByRole("menu")).toBeNull();
});

test("closes on Escape and returns focus to the avatar", () => {
  renderMenu();
  fireEvent.click(avatar());

  fireEvent.keyDown(document, { key: "Escape" });

  expect(screen.queryByRole("menu")).toBeNull();
  expect(document.activeElement).toBe(avatar());
});

test("closes on a click outside, but not on a click inside", () => {
  renderMenu();
  fireEvent.click(avatar());

  fireEvent.mouseDown(screen.getByText("Alex N."));
  expect(screen.getByRole("menu")).toBeDefined();

  fireEvent.mouseDown(screen.getByText("elsewhere"));
  expect(screen.queryByRole("menu")).toBeNull();
});
