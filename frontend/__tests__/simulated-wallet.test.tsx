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

function start() {
  fireEvent.click(
    screen.getByRole("button", { name: "Start simulated sign-in" }),
  );
}

test("a valid result sends the zID", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.change(screen.getByLabelText("Student number (zID)"), {
    target: { value: " Z1234567 " },
  });
  start();

  expect(await screen.findByText("Result sent")).toBeDefined();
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

  fireEvent.click(screen.getByLabelText("Fails status check"));
  start();

  expect(await screen.findByText("Result sent")).toBeDefined();
  expect(screen.queryByLabelText("Student number (zID)")).toBeNull();
  expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({
    outcome: "REVOKED",
  });
});

test("a valid result needs a zID before anything is sent", () => {
  render(<SimulatedWallet requestId="req-1" />);

  start();

  expect(screen.getByText("Enter a zID like z1234567.")).toBeDefined();
  expect(fetchMock).not.toHaveBeenCalled();
});

test("an expired or answered request says to start again", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 409 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.click(screen.getByLabelText("Fails validity/freshness check"));
  start();

  expect(
    await screen.findByText(/Start again from the sign-in page/),
  ).toBeDefined();
});
