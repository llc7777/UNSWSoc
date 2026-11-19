"use client";

import { createProviderBackoff } from "@/lib/provider-backoff";

import { useCallback, useEffect, useRef, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { IssuedClaims } from "@/components/shared/IssuedClaims";
import { formatSydneyDate } from "@/lib/dates";
import { ApiError } from "@/lib/api";
import { MEMBERSHIP_CLAIMS } from "@/lib/membership-proof";
import {
  loadRenewalEligibility,
  renewalAction,
  renewalProblem,
  renewalReason,
  requestRenewal,
} from "@/lib/renewals";
import type {
  MembershipRenewal as Renewal,
  RenewalEligibility,
} from "@/lib/renewal-types";

export function MembershipRenewal({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<{
    societyId: string;
    details?: RenewalEligibility;
    error?: string;
  }>({ societyId });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    loadRenewalEligibility(societyId, controller.signal)
      .then((details) => {
        if (!controller.signal.aborted) setLoad({ societyId, details });
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted)
          setLoad({ societyId, error: renewalProblem(error) });
      });
    return () => controller.abort();
  }, [societyId, revision]);
  return (
    <div className="flex max-w-3xl flex-col gap-8">
      <PageHeading
        title="Renew membership"
        subtitle="Request a replacement credential before your current membership expires."
        back={{ href: "/dashboard", label: "My memberships" }}
      />
      {load.societyId === societyId && load.error && (
        <AlertBanner variant="warning" title={load.error} />
      )}
      {load.societyId !== societyId || (!load.details && !load.error) ? (
        <p role="status">Loading renewal options...</p>
      ) : (
        load.details && (
          <RenewalFlow
            key={`${societyId}:${revision}`}
            details={load.details}
          />
        )
      )}
      <Button
        variant="outline"
        className="self-start"
        onClick={() => {
          setLoad({ societyId });
          setRevision((value) => value + 1);
        }}
      >
        Refresh renewal options
      </Button>
    </div>
  );
}

const labels: Record<Renewal["status"], string> = {
  PENDING_APPROVAL: "Renewal awaiting executive approval",
  APPROVED: "Renewal approved: collect your replacement credential",
  OFFERED: "Waiting for your wallet to collect the replacement credential",
  ISSUED: "Replacement credential issued",
  REJECTED: "Renewal request rejected",
  FAILED: "Replacement credential was not issued",
  EXPIRED: "The credential offer has expired",
  UNAVAILABLE: "Renewal not confirmed: credential service unavailable",
};

function RenewalFlow({ details }: { details: RenewalEligibility }) {
  const [current, setCurrent] = useState<Renewal | null>(details.renewal);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const [paused, setPaused] = useState(false);
  const [blocked, setBlocked] = useState(false);
  const [issuedThisVisit, setIssuedThisVisit] = useState(false);
  const [retry, setRetry] = useState(0);
  const actionController = useRef<AbortController | null>(null);
  const pollController = useRef<AbortController | null>(null);
  const societyId = details.societyId;
  const renewalId = current?.renewalId;
  const polling =
    current?.status === "OFFERED" || current?.status === "UNAVAILABLE";
  useEffect(() => () => actionController.current?.abort(), []);

  const update = useCallback((value: Renewal) => {
    setCurrent(value);
    setError(undefined);
    if (value.status === "ISSUED") {
      setIssuedThisVisit(true);
      window.dispatchEvent(new Event("memberships-changed"));
    }
  }, []);

  useEffect(() => {
    if (!renewalId || !polling || blocked) return;
    const controller = new AbortController();
    pollController.current = controller;
    let timer: ReturnType<typeof setTimeout>;
    const deadline = performance.now() + 180_000;
    const retryDelay = createProviderBackoff();
    async function poll() {
      let again = true;
      let delay = 2_000;
      try {
        const value = await renewalAction(
          societyId,
          renewalId!,
          "result",
          controller.signal,
        );
        if (controller.signal.aborted) return;
        update(value);
        delay = retryDelay(value.status === "UNAVAILABLE");
        again = value.status === "OFFERED" || value.status === "UNAVAILABLE";
      } catch (failure) {
        if (controller.signal.aborted) return;
        setError(renewalProblem(failure));
        delay = retryDelay(true, failure);
        if (failure instanceof ApiError && [401, 403].includes(failure.status))
          setBlocked(true);
        if (
          failure instanceof ApiError &&
          [401, 403, 404, 409].includes(failure.status)
        )
          again = false;
      }
      if (!controller.signal.aborted && again) {
        if (performance.now() < deadline)
          timer = setTimeout(
            poll,
            Math.min(delay, Math.max(0, deadline - performance.now())),
          );
        else setPaused(true);
      }
    }
    void poll();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [societyId, renewalId, polling, retry, update, blocked]);

  async function act(
    action: "request" | "offer" | "result" | "simulate",
    successful?: boolean,
  ) {
    actionController.current?.abort();
    pollController.current?.abort();
    const controller = new AbortController();
    actionController.current = controller;
    setBusy(true);
    setError(undefined);
    setPaused(false);
    try {
      const value =
        action === "request"
          ? await requestRenewal(societyId, controller.signal)
          : await renewalAction(
              societyId,
              current!.renewalId,
              action,
              controller.signal,
              action === "simulate" ? { successful } : undefined,
            );
      if (!controller.signal.aborted) {
        update(value);
        setRetry((count) => count + 1);
      }
    } catch (failure) {
      if (!controller.signal.aborted) {
        setError(renewalProblem(failure));
        if (failure instanceof ApiError && [401, 403].includes(failure.status))
          setBlocked(true);
        setRetry((count) => count + 1);
      }
    } finally {
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  const terminal =
    !current ||
    ["ISSUED", "REJECTED", "FAILED", "EXPIRED"].includes(current.status);
  const expires =
    current?.status === "ISSUED" ? current.newExpiry : details.currentExpiry;
  return (
    <div className="flex flex-col gap-6">
      <h2 className="text-title-3">{details.societyName}</h2>
      {details.simulated && (
        <AlertBanner
          variant="test-mode"
          title="TEST MODE: simulated membership renewal"
        >
          This demonstrates issuance with local test data. It does not issue a
          real wallet credential.
        </AlertBanner>
      )}
      <p>
        Current membership expiry:{" "}
        {expires ? formatSydneyDate(expires) : "No expiry date"}.
      </p>
      {details.windowOpensAt && (
        <p>Renewal window opens {formatSydneyDate(details.windowOpensAt)}.</p>
      )}
      {!details.eligible && terminal && (
        <AlertBanner variant="info" title={renewalReason(details.reasonCode)} />
      )}
      {details.proposedExpiry && terminal && !issuedThisVisit && (
        <p>
          Estimated replacement expiry if prepared now:{" "}
          {formatSydneyDate(details.proposedExpiry)}. The replacement lasts 365
          days from offer preparation; it does not add a year to your existing
          expiry. Final dates are fixed when the offer is prepared.
        </p>
      )}
      {current?.status === "APPROVED" && details.proposedExpiry && (
        <p>
          Estimated replacement expiry if prepared now:{" "}
          {formatSydneyDate(details.proposedExpiry)}. The 365-day term starts
          when the offer is prepared.
        </p>
      )}
      {details.eligible && terminal && !blocked && !issuedThisVisit && (
        <>
          <p>
            {details.approvalRequired
              ? "An executive must approve your request before you collect the replacement credential."
              : "This society does not require executive approval for renewal."}{" "}
            Your expiry changes only after issuance is confirmed.
          </p>
          <Button
            disabled={busy}
            className="self-start"
            onClick={() => act("request")}
          >
            {busy ? "Submitting renewal..." : "Request renewal"}
          </Button>
        </>
      )}
      {error && <AlertBanner variant="warning" title={error} />}
      {current && (
        <>
          <AlertBanner
            variant={
              current.status === "ISSUED"
                ? "success"
                : ["REJECTED", "FAILED", "EXPIRED", "UNAVAILABLE"].includes(
                      current.status,
                    )
                  ? "warning"
                  : "info"
            }
            title={labels[current.status]}
          >
            {current.status === "ISSUED" ? (
              <>
                Your server-confirmed membership expiry is{" "}
                {formatSydneyDate(current.newExpiry!)}.
              </>
            ) : (
              <>Your membership expiry has not changed.</>
            )}
            {current.status === "REJECTED" && current.rejectionReason && (
              <span className="block">Reason: {current.rejectionReason}</span>
            )}
          </AlertBanner>
          {!blocked &&
            (current.status === "APPROVED" ||
              current.status === "UNAVAILABLE") && (
              <Button
                disabled={busy}
                className="self-start"
                onClick={() => act("offer")}
              >
                {busy
                  ? "Preparing credential offer..."
                  : "Prepare wallet offer"}
              </Button>
            )}
          {!blocked && current.status === "OFFERED" && current.walletUri && (
            <section className="flex flex-col items-start gap-4 rounded-lg bg-grey-background p-6">
              <h3 className="text-headline">
                {current.simulated
                  ? "Simulated renewal offer"
                  : "Collect your replacement credential"}
              </h3>
              <IssuedClaims
                claims={MEMBERSHIP_CLAIMS}
                headingLevel={4}
                simulated={current.simulated}
              />
              <QRCodeSVG
                value={current.walletUri}
                size={220}
                title={
                  current.simulated
                    ? "Simulated renewal QR code"
                    : "Membership renewal offer QR code"
                }
                className="rounded-md bg-white p-2"
              />
              {current.newExpiry && (
                <p>
                  Replacement membership expiry after successful issuance:{" "}
                  {formatSydneyDate(current.newExpiry)}.
                </p>
              )}
              {!current.simulated && (
                <Button href={current.walletUri}>
                  Open wallet renewal offer
                </Button>
              )}
              <p>
                {current.simulated
                  ? "This test QR does not open a real wallet."
                  : "Open this offer on your wallet device and complete the credential collection steps."}
              </p>
              {current.offerExpiresAt && (
                <p>
                  Offer expires {formatSydneyDate(current.offerExpiresAt)},{" "}
                  {new Date(current.offerExpiresAt).toLocaleTimeString(
                    "en-AU",
                    {
                      timeZone: "Australia/Sydney",
                      hour: "numeric",
                      minute: "2-digit",
                      second: "2-digit",
                    },
                  )}{" "}
                  (Sydney).
                </p>
              )}
              {current.simulated && (
                <div className="flex flex-wrap gap-3">
                  <Button disabled={busy} onClick={() => act("simulate", true)}>
                    Simulate successful issuance
                  </Button>
                  <Button
                    variant="outline"
                    disabled={busy}
                    onClick={() => act("simulate", false)}
                  >
                    Simulate issuance failure
                  </Button>
                </div>
              )}
            </section>
          )}
          {!blocked && !terminal && (
            <Button
              variant="outline"
              disabled={busy}
              className="self-start"
              onClick={() => act("result")}
            >
              Check renewal status
            </Button>
          )}
          {paused && (
            <AlertBanner
              variant="warning"
              title="Automatic status checks have paused"
            >
              Check the status again to continue. A pending offer does not
              confirm issuance.
            </AlertBanner>
          )}
          {["FAILED", "EXPIRED"].includes(current.status) && (
            <p>
              The old offer cannot be reused. Refresh renewal options to check
              whether a new request is available.
            </p>
          )}
        </>
      )}
      <Button
        variant="outline"
        href={`/societies/${encodeURIComponent(societyId)}`}
        className="self-start"
      >
        View society page
      </Button>
    </div>
  );
}
