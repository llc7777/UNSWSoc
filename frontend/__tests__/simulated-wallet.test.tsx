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

test.each(["z1234567", "Z1234567", "opaque_" + "Ab9".repeat(12) + "X"])(
  "a valid result preserves %s exactly",
  async (studentId) => {
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
    render(<SimulatedWallet requestId="req-1" />);

    fireEvent.change(screen.getByLabelText("Student identifier"), {
      target: { value: studentId },
    });
    start();

    expect(await screen.findByText("Result sent")).toBeDefined();
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/simulated-wallet/req-1");
    expect(init?.method).toBe("POST");
    expect(JSON.parse(String(init?.body))).toEqual({
      outcome: "VALID",
      studentId,
    });
  },
);

test("a refusal is sent without an identifier", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.click(screen.getByLabelText("Fails status check"));
  start();

  expect(await screen.findByText("Result sent")).toBeDefined();
  expect(screen.queryByLabelText("Student identifier")).toBeNull();
  expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({
    outcome: "REVOKED",
  });
});

test.each(["", " leading", "trailing ", "x".repeat(129), "id\u0000x"])(
  "invalid identifier %s is refused before sending",
  (studentId) => {
    render(<SimulatedWallet requestId="req-1" />);

    fireEvent.change(screen.getByLabelText("Student identifier"), {
      target: { value: studentId },
    });
    start();

    expect(
      screen.getByText(
        "Enter 1 to 128 characters without surrounding whitespace or control characters.",
      ),
    ).toBeDefined();
    expect(fetchMock).not.toHaveBeenCalled();
  },
);

test("an expired or answered request says to start again", async () => {
  fetchMock.mockResolvedValueOnce(new Response(null, { status: 409 }));
  render(<SimulatedWallet requestId="req-1" />);

  fireEvent.click(screen.getByLabelText("Fails validity/freshness check"));
  start();

  expect(
    await screen.findByText(/Start again from the sign-in page/),
  ).toBeDefined();
});
