"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { TextField } from "@/components/shared/InputField";
import { renewalPolicy, renewalProblem } from "@/lib/renewals";
import type { RenewalPolicy } from "@/lib/renewal-types";

export function RenewalPolicyEditor({ societyId }: { societyId: string }) {
  const [policy, setPolicy] = useState<RenewalPolicy>();
  const [error, setError] = useState<string>();
  const [saved, setSaved] = useState(false);
  const [saving, setSaving] = useState(false);
  const [revision, setRevision] = useState(0);
  const actionController = useRef<AbortController | null>(null);
  useEffect(() => () => actionController.current?.abort(), []);
  useEffect(() => {
    const controller = new AbortController();
    renewalPolicy(societyId, controller.signal)
      .then((value) => {
        if (!controller.signal.aborted) {
          setPolicy(value);
          setError(undefined);
        }
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(renewalProblem(failure));
      });
    return () => controller.abort();
  }, [societyId, revision]);

  async function save(event: FormEvent) {
    event.preventDefault();
    if (
      !policy ||
      !Number.isInteger(policy.windowDays) ||
      policy.windowDays < 1 ||
      policy.windowDays > 365
    ) {
      setError("Enter a renewal window from 1 to 365 days.");
      return;
    }
    const controller = new AbortController();
    actionController.current = controller;
    setSaving(true);
    setSaved(false);
    setError(undefined);
    try {
      const value = await renewalPolicy(societyId, controller.signal, policy);
      if (!controller.signal.aborted) {
        setPolicy(value);
        setSaved(true);
      }
    } catch (failure) {
      if (!controller.signal.aborted) setError(renewalProblem(failure));
    } finally {
      if (!controller.signal.aborted) setSaving(false);
    }
  }

  return (
    <section
      className="flex max-w-2xl flex-col gap-4"
      aria-labelledby="renewal-policy-heading"
    >
      <h2 id="renewal-policy-heading" className="text-title-3">
        Membership renewal policy
      </h2>
      <p>
        Control when current members may request renewal and whether an
        executive must approve it. Saving this policy does not renew any
        membership.
      </p>
      {error && <AlertBanner variant="warning" title={error} />}
      {saved && <AlertBanner variant="success" title="Renewal policy saved" />}
      {!policy ? (
        <Button
          className="self-start"
          variant="outline"
          onClick={() => setRevision((value) => value + 1)}
        >
          Reload renewal policy
        </Button>
      ) : (
        <form onSubmit={save} className="flex flex-col gap-5">
          <fieldset disabled={saving} className="flex flex-col gap-4">
            <label className="flex items-center gap-3">
              <input
                type="checkbox"
                checked={policy.enabled}
                onChange={(event) => {
                  setPolicy({ ...policy, enabled: event.target.checked });
                  setSaved(false);
                }}
              />
              Enable membership renewal
            </label>
            <TextField
              label="Renewal window (days before expiry)"
              type="number"
              min={1}
              max={365}
              step={1}
              value={
                Number.isFinite(policy.windowDays) ? policy.windowDays : ""
              }
              onChange={(event) => {
                setPolicy({
                  ...policy,
                  windowDays:
                    event.target.value === ""
                      ? Number.NaN
                      : Number(event.target.value),
                });
                setSaved(false);
              }}
            />
            <label className="flex items-center gap-3">
              <input
                type="checkbox"
                checked={policy.approvalRequired}
                onChange={(event) => {
                  setPolicy({
                    ...policy,
                    approvalRequired: event.target.checked,
                  });
                  setSaved(false);
                }}
              />
              Require executive approval
            </label>
            <Button className="self-start" type="submit">
              {saving ? "Saving policy..." : "Save renewal policy"}
            </Button>
          </fieldset>
        </form>
      )}
    </section>
  );
}
