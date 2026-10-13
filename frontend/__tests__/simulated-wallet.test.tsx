import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { SimulatedWallet } from "../src/components/wallet/SimulatedWallet";

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

function share() {
  fireEvent.click(screen.getByRole("button", { name: "Share with UNSWSoc" }));
}

test("a valid answer sends the zID", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.change(screen.getByLabelText("Student ID (zID)"), {
    target: { value: " Z1234567 " },
  });
  share();

  expect(await screen.findByText("Answer sent")).toBeDefined();
  const [url, init] = fetchMock.mock.calls[0];
  expect(url).toBe("/api/simulated-wallet/req-1");
  expect(init?.method).toBe("POST");
  expect(JSON.parse(String(init?.body))).toEqual({
    outcome: "VALID",
    studentId: "z1234567",
  });
});

test("a refusal is sent without a zID", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.click(screen.getByLabelText("Revoked credential"));
  share();

  expect(await screen.findByText("Answer sent")).toBeDefined();
  expect(screen.queryByLabelText("Student ID (zID)")).toBeNull();
  expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({
    outcome: "REVOKED",
  });
});

test("a valid answer needs a zID before anything is sent", () => {
  render(<SimulatedWallet requestId="req-1" />);

  share();

  expect(screen.getByText("Enter a zID like z1234567.")).toBeDefined();
  expect(fetchMock).not.toHaveBeenCalled();
});

test("an answered or expired request says to start again", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 409 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.click(screen.getByLabelText("Expired credential"));
  share();

  expect(
    await screen.findByText(/already been answered or has expired/),
  ).toBeDefined();
});
