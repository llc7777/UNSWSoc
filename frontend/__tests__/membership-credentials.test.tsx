import { afterEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MembershipCredentials } from "../src/components/membership/MembershipCredentials";

const fetchMock = vi.fn<typeof fetch>();
const waiting = { jobId: "job-1", societyName: "Chess Club", state: "WAITING_FOR_HOLDER", eligibility: "ELIGIBLE", simulated: true, canStart: true, walletUri: null, offerExpiresAt: null };
const response = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

afterEach(() => { cleanup(); fetchMock.mockReset(); vi.unstubAllGlobals(); });

test("test mode only reports issuance after explicit simulated receipt", async () => {
  vi.stubGlobal("fetch", fetchMock);
  fetchMock.mockResolvedValueOnce(response([waiting]))
    .mockResolvedValueOnce(response({ ...waiting, state: "OFFERED", canStart: false, walletUri: "unswsoc-simulated-issuance:id" }))
    .mockResolvedValueOnce(response({ ...waiting, state: "ISSUED", canStart: false }));
  render(<MembershipCredentials />);
  fireEvent.click(await screen.findByRole("button", { name: "Get wallet credential" }));
  expect(await screen.findByText(/Test mode: this does not issue a real credential/)).toBeDefined();
  fireEvent.click(await screen.findByRole("button", { name: "Simulate wallet receipt" }));
  expect(await screen.findByText(/The issuer has issued your credential/)).toBeDefined();
  expect(fetchMock.mock.calls[2][0]).toBe("/api/me/membership-credentials/job-1/simulate-receipt");
});

test("real offer refresh preserves confirmed state during an outage and stops after an uncertain outcome", async () => {
  vi.stubGlobal("fetch", fetchMock);
  fetchMock.mockResolvedValueOnce(response([{ ...waiting, state: "OFFERED", canStart: false, simulated: false }]))
    .mockResolvedValueOnce(response({ ...waiting, state: "OFFERED", canStart: false, simulated: false, walletUri: "openid-credential-offer://?credential_offer_uri=https%3A%2F%2Fissuer.test" }))
    .mockResolvedValueOnce(response({}, 503))
    .mockResolvedValueOnce(response({ ...waiting, state: "UNCERTAIN", canStart: false, simulated: false }));
  render(<MembershipCredentials />);
  fireEvent.click(await screen.findByRole("button", { name: "Check status" }));
  expect(await screen.findByRole("link", { name: "Open in wallet" })).toBeDefined();
  const contents = screen.getByRole("region", { name: "What this credential contains" });
  expect(contents.textContent).toContain("Membership reference");
  expect(contents.textContent).toContain("Your wallet keeps these 3 details");
  expect(contents.compareDocumentPosition(screen.getByTitle("Chess Club credential offer")) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Simulate wallet receipt" })).toBeNull();
  fireEvent.click(screen.getByRole("button", { name: "Check status" }));
  expect(await screen.findByRole("alert")).toBeDefined();
  expect(screen.queryByText(/The issuer has issued/)).toBeNull();
  expect(screen.getByRole("link", { name: "Open in wallet" })).toBeDefined();
  fireEvent.click(screen.getByRole("button", { name: "Check status" }));
  expect(await screen.findByText(/Contact the team before requesting another offer/)).toBeDefined();
  expect(screen.queryByRole("button", { name: "Get wallet credential" })).toBeNull();
  expect(screen.queryByRole("link", { name: "Open in wallet" })).toBeNull();
  expect(fetchMock).toHaveBeenCalledTimes(4);
});
