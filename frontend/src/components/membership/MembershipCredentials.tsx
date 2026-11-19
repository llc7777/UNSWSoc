"use client";

import { useEffect, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import { Button } from "@/components/shared/Button";
import { IssuedClaims } from "@/components/shared/IssuedClaims";
import { PageHeading } from "@/components/shared/PageHeading";
import { apiFetch } from "@/lib/api";
import { MEMBERSHIP_CLAIMS } from "@/lib/membership-proof";

type Credential = {
  jobId: string;
  societyName: string;
  state: string;
  eligibility: string;
  simulated: boolean;
  canStart: boolean;
  offerExpiresAt: string | null;
  walletUri: string | null;
};

const descriptions: Record<string, string> = {
  WAITING_FOR_HOLDER: "Your membership is approved. Request your wallet credential below.",
  SENDING: "Preparing your wallet offer. Please wait before checking again.",
  OFFERED: "Open this offer in the same wallet you used to sign in.",
  ISSUED: "The issuer has issued your credential. Check that it appears in your wallet.",
  EXPIRED: "This wallet offer expired. You can request a fresh offer.",
  FAILED: "Issuance could not be completed. Contact the team for help.",
  UNCERTAIN: "We could not confirm the outcome. Contact the team before requesting another offer.",
};

export function MembershipCredentials() {
  const [credentials, setCredentials] = useState<Credential[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/membership-credentials", { cache: "no-store" })
      .then((response) => response.json() as Promise<Credential[]>)
      .then((items) => { if (!cancelled) setCredentials(items); })
      .catch(() => { if (!cancelled) setError("Could not load your membership credentials. Please reload."); });
    return () => { cancelled = true; };
  }, []);

  async function act(jobId: string, action: string) {
    setBusy(true);
    setError(null);
    try {
      const response = await apiFetch(`/me/membership-credentials/${jobId}/${action}`, { method: "POST" });
      const updated = await response.json() as Credential;
      setCredentials((items) => items?.map((item) => item.jobId === jobId ? updated : item) ?? null);
    } catch {
      setError("Could not complete this request. Check the status before trying again. Your membership remains approved.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeading title="Membership credentials" subtitle="Add your approved memberships to your wallet." />
      {error && <p role="alert">{error}</p>}
      {!credentials && !error && <p>Loading your membership credentials...</p>}
      {credentials?.length === 0 && <p>No approved memberships are waiting for a credential.</p>}
      {credentials?.map((credential) => (
        <section key={credential.jobId} className="flex flex-col items-start gap-4 rounded-lg border border-border-grey p-6">
          <h2 className="text-headline">{credential.societyName}</h2>
          {credential.simulated && <p>Test mode: this does not issue a real credential.</p>}
          <p>{descriptions[credential.state] ?? "Check your credential status."}</p>
          {credential.eligibility !== "ELIGIBLE" && <p>This membership is no longer eligible for a new credential.</p>}
          {credential.canStart && (
            <Button disabled={busy} onClick={() => void act(credential.jobId, "offer")}>Get wallet credential</Button>
          )}
          {credential.state === "WAITING_FOR_HOLDER" && !credential.canStart && credential.eligibility === "ELIGIBLE" && (
            <p>Wallet issuance is not available for this session. Sign in again with your receiving wallet, or contact the team.</p>
          )}
          {credential.walletUri && <IssuedClaims claims={MEMBERSHIP_CLAIMS} simulated={credential.simulated} />}
          {credential.walletUri && !credential.simulated && (
            <>
              <QRCodeSVG value={credential.walletUri} size={220} title={`${credential.societyName} credential offer`} />
              <a href={credential.walletUri} className="underline">Open in wallet</a>
            </>
          )}
          {credential.walletUri && credential.simulated && (
            <Button disabled={busy} onClick={() => void act(credential.jobId, "simulate-receipt")}>Simulate wallet receipt</Button>
          )}
          {["SENDING", "OFFERED"].includes(credential.state) && (
            <Button variant="outline" disabled={busy} onClick={() => void act(credential.jobId, "refresh")}>Check status</Button>
          )}
        </section>
      ))}
    </>
  );
}
