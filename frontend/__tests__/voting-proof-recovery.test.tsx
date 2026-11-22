import { act, cleanup, render } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import { VotingProofStep } from "../src/components/votes/VotingProofStep";
import { ApiError } from "../src/lib/api";
import { readVotingProof, startVotingProof } from "../src/lib/voting-proof";

vi.mock("../src/lib/voting-proof", () => ({
  readVotingProof: vi.fn(),
  startVotingProof: vi.fn(),
}));

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.resetAllMocks();
});

test.each(["unavailable outcome", "Retry-After response"])(
  "recovers the same voting ceremony after a temporary %s",
  async (failure) => {
    vi.useFakeTimers();
    const request = {
      requestId: "request-1",
      walletUri: "https://wallet.example.test/present",
      requestedClaims: ["membership_id", "society_id", "member"],
      expiresAt: new Date(Date.now() + 120_000).toISOString(),
      simulated: false,
    };
    vi.mocked(startVotingProof).mockResolvedValue(request);
    const read = vi.mocked(readVotingProof);
    if (failure === "Retry-After response") {
      read.mockRejectedValueOnce(new ApiError(503, "SERVICE_UNAVAILABLE", 8));
    } else {
      read.mockResolvedValueOnce({
        requestId: request.requestId,
        status: "UNAVAILABLE",
        reasonCode: "PROVIDER_UNAVAILABLE",
        simulated: false,
        verifiedAt: null,
      });
    }
    read.mockResolvedValueOnce({
      requestId: request.requestId,
      status: "VERIFIED",
      reasonCode: null,
      simulated: false,
      verifiedAt: new Date().toISOString(),
    });
    const verified = vi.fn();
    const failed = vi.fn();
    await act(async () => {
      render(
        <VotingProofStep
          societyId="society-1"
          voteId="vote-1"
          onVerified={verified}
          onFailed={failed}
          onCancel={vi.fn()}
        />,
      );
    });
    expect(read).toHaveBeenCalledTimes(1);
    const delay = failure === "Retry-After response" ? 8_000 : 2_000;
    await act(async () => vi.advanceTimersByTimeAsync(delay - 1));
    expect(read).toHaveBeenCalledTimes(1);
    await act(async () => vi.advanceTimersByTimeAsync(1));
    expect(verified).toHaveBeenCalledOnce();
    expect(failed).not.toHaveBeenCalled();
    expect(startVotingProof).toHaveBeenCalledOnce();
    expect(read.mock.calls.every((call) => call[2] === request)).toBe(true);
  },
);
