"use client";

import { createProviderBackoff } from "@/lib/provider-backoff";

import { useEffect, useRef, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { SelectField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { RequestedClaims } from "@/components/shared/RequestedClaims";
import { Table } from "@/components/shared/Table";
import { ApiError, apiFetch } from "@/lib/api";
import { formatSydneyDate } from "@/lib/dates";
import {
  loadCheckInEvents,
  loadEventAttendance,
  readEventCheckIn,
  startEventCheckIn,
  type CheckInSimulation,
  type EventCheckInRequest,
  type EventCheckInResult,
} from "@/lib/event-check-in";
import {
  MEMBERSHIP_CLAIMS,
  type SimulationOutcome,
} from "@/lib/membership-proof";
import type {
  EventAttendanceResponse,
  SocietyEventResponse,
} from "@/lib/types";

const clock = new Intl.DateTimeFormat("en-AU", {
  timeZone: "Australia/Sydney",
  hour: "numeric",
  minute: "2-digit",
  second: "2-digit",
});

const time = (value: string) =>
  `${formatSydneyDate(value)}, ${clock.format(new Date(value))} (Sydney)`;

function denied(error: unknown) {
  return error instanceof ApiError && [401, 403].includes(error.status);
}

function problem(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 401) return "Sign in again to check in attendees.";
    if (error.status === 403)
      return "Only current executives of this society can manage event check-in.";
    if (error.status === 404)
      return "This event or check-in request is no longer available.";
    if (error.status === 409)
      return "This event or request cannot accept that change. Refresh events or check the request status again.";
    if (error.status === 429)
      return "Please wait a moment before starting another check-in.";
    if (error.status === 503)
      return "The credential verifier is unavailable. Try again shortly.";
  }
  return "Check-in could not be confirmed. Check the status again before admitting this attendee.";
}

function resultMessage(result: EventCheckInResult) {
  switch (result.status) {
    case "ADMITTED":
      return "Admitted";
    case "ALREADY_CHECKED_IN":
      return "Already checked in";
    case "PENDING":
      return "Waiting for the attendee's wallet";
    case "EXPIRED":
      return "This check-in request has expired";
    case "UNAVAILABLE":
      return "Check-in not confirmed: verifier unavailable";
    case "REFUSED":
      switch (result.reasonCode) {
        case "FRESHNESS_CHECK_FAILED":
          return "Entry refused: credential validity or freshness check failed";
        case "EVIDENCE_STALE":
          return "Entry refused: the membership proof is too old";
        case "STATUS_CHECK_FAILED":
          return "Entry refused: credential status check failed";
        case "SOCIETY_MISMATCH":
          return "Entry refused: membership is for another society";
        case "MEMBERSHIP_NOT_CURRENT":
        case "MEMBERSHIP_REQUIRED":
          return "Entry refused: membership is not current";
        case "EVENT_NOT_RUNNING":
          return "Entry refused: this event is not running";
        default:
          return "Entry refused: membership proof could not be verified";
      }
  }
}

type EventsLoad =
  | { state: "loading" }
  | { state: "error"; error: unknown }
  | { state: "ready"; events: SocietyEventResponse[]; selected: string };

/** Executives select a running event; each attendee gets a fresh credential request. */
export function EventCheckIn({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<EventsLoad>({ state: "loading" });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    loadCheckInEvents(societyId, controller.signal)
      .then((events) => {
        if (!controller.signal.aborted)
          setLoad({
            state: "ready",
            events,
            selected:
              (events.find((event) => event.running) ?? events[0])?.eventId ??
              "",
          });
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) setLoad({ state: "error", error });
      });
    return () => controller.abort();
  }, [societyId, revision]);

  const event =
    load.state === "ready"
      ? load.events.find((item) => item.eventId === load.selected)
      : undefined;

  return (
    <div className="flex max-w-5xl flex-col gap-8">
      <PageHeading
        title="Event check-in"
        subtitle="Confirm current society membership before admitting each attendee."
        back={{
          href: `/my-society/${encodeURIComponent(societyId)}/applications`,
          label: "Manage your society",
        }}
      />
      {load.state === "loading" && <p role="status">Loading events...</p>}
      {load.state === "error" && (
        <AlertBanner variant="warning" title={problem(load.error)} />
      )}
      {load.state === "error" && denied(load.error) && (
        <Button href="/" className="self-start">
          Sign in
        </Button>
      )}
      {load.state === "ready" &&
        (load.events.length === 0 ? (
          <AlertBanner variant="info" title="No events available">
            A running society event is needed to open check-in.
          </AlertBanner>
        ) : (
          <SelectField
            label="Event"
            value={load.selected}
            options={load.events.map((item) => ({
              value: item.eventId,
              label: item.title,
            }))}
            onChange={(change) =>
              setLoad({ ...load, selected: change.target.value })
            }
          />
        ))}
      <Button
        variant="outline"
        className="self-start"
        onClick={() => {
          setLoad({ state: "loading" });
          setRevision((value) => value + 1);
        }}
      >
        Refresh events
      </Button>
      {event && (
        <EventSession
          key={`${societyId}:${event.eventId}:${revision}`}
          societyId={societyId}
          event={event}
        />
      )}
    </div>
  );
}

function EventSession({
  societyId,
  event,
}: {
  societyId: string;
  event: SocietyEventResponse;
}) {
  const [request, setRequest] = useState<EventCheckInRequest>();
  const [result, setResult] = useState<EventCheckInResult>();
  const [error, setError] = useState<string>();
  const [blocked, setBlocked] = useState(false);
  const [starting, setStarting] = useState(false);
  const [paused, setPaused] = useState(false);
  const [retry, setRetry] = useState(0);
  const [simulation, setSimulation] = useState<CheckInSimulation>();
  const [simulationAnswered, setSimulationAnswered] = useState(false);
  const [attendance, setAttendance] = useState<EventAttendanceResponse[]>([]);
  const [attendanceError, setAttendanceError] = useState<string>();
  const [attendanceLoading, setAttendanceLoading] = useState(true);
  const [attendanceRevision, setAttendanceRevision] = useState(0);
  const startController = useRef<AbortController | null>(null);
  const pollController = useRef<AbortController | null>(null);
  const running = event.running && event.status === "PUBLISHED";

  useEffect(() => () => startController.current?.abort(), []);

  useEffect(() => {
    const controller = new AbortController();
    loadEventAttendance(societyId, event.eventId, controller.signal)
      .then((entries) => {
        if (controller.signal.aborted) return;
        setAttendance(entries);
        setAttendanceError(undefined);
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) {
          setAttendanceError(
            denied(failure)
              ? problem(failure)
              : "Attendance could not be refreshed. Try again.",
          );
          if (denied(failure)) setBlocked(true);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setAttendanceLoading(false);
      });
    return () => controller.abort();
  }, [societyId, event.eventId, attendanceRevision]);

  async function start() {
    startController.current?.abort();
    pollController.current?.abort();
    const controller = new AbortController();
    startController.current = controller;
    setStarting(true);
    setRequest(undefined);
    setResult(undefined);
    setError(undefined);
    setSimulation(undefined);
    setSimulationAnswered(false);
    setPaused(false);
    try {
      const created = await startEventCheckIn(
        societyId,
        event.eventId,
        controller.signal,
      );
      if (!controller.signal.aborted) setRequest(created);
    } catch (failure) {
      if (!controller.signal.aborted) {
        setError(problem(failure));
        if (denied(failure)) setBlocked(true);
      }
    } finally {
      if (!controller.signal.aborted) setStarting(false);
    }
  }

  useEffect(() => {
    if (!request || blocked) return;
    const controller = new AbortController();
    pollController.current = controller;
    let timer: ReturnType<typeof setTimeout>;
    // Serial polls have a firm elapsed-time bound; the server decides request expiry.
    // A wrong device clock must not hide a fresh wallet request or stop its first poll.
    const deadline = performance.now() + 180_000;
    let pendingSimulation = simulation;
    const retryDelay = createProviderBackoff();
    async function poll() {
      let again = true;
      let delay = 2_000;
      try {
        const submitted = pendingSimulation;
        pendingSimulation = undefined;
        const answer = await readEventCheckIn(
          societyId,
          event.eventId,
          request!,
          controller.signal,
          submitted,
        );
        if (controller.signal.aborted) return;
        setResult(answer);
        delay = retryDelay(answer.status === "UNAVAILABLE");
        setError(undefined);
        again = answer.status === "PENDING" || answer.status === "UNAVAILABLE";
        if (
          answer.status === "ADMITTED" ||
          answer.status === "ALREADY_CHECKED_IN"
        ) {
          setAttendanceLoading(true);
          setAttendanceRevision((value) => value + 1);
        }
      } catch (failure) {
        if (controller.signal.aborted) return;
        setResult(undefined);
        setError(problem(failure));
        delay = retryDelay(true, failure);
        if (denied(failure)) setBlocked(true);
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
  }, [request, blocked, societyId, event.eventId, retry, simulation]);

  const waiting =
    request &&
    (!result || result.status === "PENDING" || result.status === "UNAVAILABLE");

  return (
    <>
      <section className="flex flex-col gap-2 rounded-lg bg-grey-background p-6">
        <h2 className="text-title-3">{event.title}</h2>
        <p>{event.location}</p>
        <p>
          {time(event.startsAt)} – {time(event.endsAt)}
        </p>
        <p className="text-body-emphasised">
          {running
            ? "Running — check-in open"
            : event.status === "CANCELLED"
              ? "Cancelled — check-in closed"
              : event.status === "DRAFT"
                ? "Draft — check-in closed"
                : event.status === "COMPLETED"
                  ? "Completed — check-in closed"
                  : "Not running — check-in closed outside the event schedule"}
        </p>
      </section>
      <RequestedClaims
        claims={request?.requestedClaims ?? MEMBERSHIP_CLAIMS}
        purpose="To confirm the attendee is a current member of this society. Attendance shows their existing portal display name."
      />
      {error && <AlertBanner variant="warning" title={error} />}
      {blocked && !error && (
        <AlertBanner
          variant="warning"
          title={
            attendanceError ??
            "Access to event check-in is no longer available."
          }
        />
      )}
      {!blocked && (
        <>
          {!request && (
            <Button
              className="self-start"
              disabled={starting || !running}
              onClick={start}
            >
              {starting ? "Preparing check-in..." : "Open check-in"}
            </Button>
          )}
          {request?.simulated && (
            <AlertBanner
              variant="test-mode"
              title="TEST MODE: simulated event check-in"
            >
              This uses local test members. The test QR does not open a real
              credential wallet.
            </AlertBanner>
          )}
          {request && waiting && running && (
            <section className="flex flex-col items-start gap-4 rounded-lg bg-grey-background p-6">
              <h2 className="text-title-3">
                {request.simulated
                  ? "Test check-in QR"
                  : "Scan with the attendee's wallet"}
              </h2>
              <QRCodeSVG
                value={request.walletUri}
                size={220}
                title={
                  request.simulated
                    ? "Simulated event check-in QR code"
                    : "Event check-in QR code"
                }
                className="rounded-md bg-white p-2"
              />
              {!request.simulated && (
                <Button href={request.walletUri} variant="secondary">
                  Open credential wallet
                </Button>
              )}
              <p>
                One proof for this attendee. Expires {time(request.expiresAt)}.
              </p>
            </section>
          )}
          {request?.simulated && waiting && running && !simulationAnswered && (
            <Simulation
              societyId={societyId}
              onSubmit={(answer) => {
                pollController.current?.abort();
                setResult(undefined);
                setSimulationAnswered(true);
                setSimulation(answer);
              }}
            />
          )}
          {request && !result && !error && (
            <p role="status">Waiting for the attendee&apos;s wallet</p>
          )}
          {result && (
            <AlertBanner
              variant={
                result.status === "ADMITTED"
                  ? "success"
                  : result.status === "PENDING"
                    ? "info"
                    : "warning"
              }
              title={resultMessage(result)}
            >
              {(result.status === "ADMITTED" ||
                result.status === "ALREADY_CHECKED_IN") && (
                <p>
                  {result.attendeeName} ·{" "}
                  {result.status === "ALREADY_CHECKED_IN"
                    ? "Original check-in: "
                    : "Checked in: "}
                  {time(result.checkedInAt!)}
                </p>
              )}
              {result.status === "ALREADY_CHECKED_IN" && (
                <p>No additional attendance entry was created.</p>
              )}
              {result.status === "REFUSED" && (
                <p>
                  Do not admit on this proof. Start a fresh request for the next
                  attendee.
                </p>
              )}
              {result.status === "UNAVAILABLE" && (
                <p>
                  Do not admit yet. Retrying this request does not create a
                  second check-in.
                </p>
              )}
            </AlertBanner>
          )}
          {paused && (
            <AlertBanner
              variant="warning"
              title="Automatic status checks have paused"
            >
              Check the status again before admitting anyone. Prepare the next
              attendee once this request has finished.
            </AlertBanner>
          )}
          {request && (
            <div className="flex flex-wrap gap-3">
              {waiting && (
                <Button
                  variant="outline"
                  onClick={() => {
                    pollController.current?.abort();
                    setSimulation(undefined);
                    setPaused(false);
                    setRetry((value) => value + 1);
                  }}
                >
                  Check status again
                </Button>
              )}
              <Button
                disabled={starting || !running || Boolean(waiting)}
                onClick={start}
              >
                Next attendee
              </Button>
            </div>
          )}
          <section className="flex flex-col gap-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h2 className="text-title-3">Attendance ({attendance.length})</h2>
              <Button
                variant="outline"
                disabled={attendanceLoading}
                onClick={() => {
                  setAttendanceLoading(true);
                  setAttendanceRevision((value) => value + 1);
                }}
              >
                Refresh attendance
              </Button>
            </div>
            {attendanceError && (
              <AlertBanner variant="warning" title={attendanceError} />
            )}
            {attendanceLoading && <p role="status">Loading attendance...</p>}
            {attendance.length > 0 ? (
              <Table
                columns={[
                  { header: "Attendee" },
                  { header: "Checked in (Sydney)" },
                ]}
                rows={attendance.map((entry) => ({
                  id: entry.attendanceId,
                  cells: [entry.displayName, time(entry.checkedInAt)],
                }))}
              />
            ) : (
              !attendanceLoading &&
              !attendanceError && <p>No attendees checked in yet.</p>
            )}
          </section>
        </>
      )}
    </>
  );
}

function Simulation({
  societyId,
  onSubmit,
}: {
  societyId: string;
  onSubmit: (answer: CheckInSimulation) => void;
}) {
  const [members, setMembers] = useState<
    { membershipId: string; displayName: string }[]
  >([]);
  const [error, setError] = useState<string>();
  const [membershipId, setMembershipId] = useState("");
  const [outcome, setOutcome] = useState<SimulationOutcome>("VALID");
  useEffect(() => {
    const controller = new AbortController();
    apiFetch(`/societies/${encodeURIComponent(societyId)}/members`, {
      signal: AbortSignal.any([controller.signal, AbortSignal.timeout(10_000)]),
    })
      .then((response) => response.json() as Promise<unknown>)
      .then((value) => {
        if (
          !Array.isArray(value) ||
          !value.every(
            (member) =>
              typeof member?.membershipId === "string" &&
              typeof member?.displayName === "string",
          )
        )
          throw new Error("Invalid test members");
        if (!controller.signal.aborted) setMembers(value);
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted)
          setError(
            denied(failure)
              ? problem(failure)
              : "Test members could not be loaded. Start a fresh request to retry.",
          );
      });
    return () => controller.abort();
  }, [societyId]);
  return (
    <section className="flex flex-col items-start gap-4 rounded-lg bg-grey-background p-6">
      <h2 className="text-title-3">Answer with test data</h2>
      {error && <AlertBanner variant="warning" title={error} />}
      <SelectField
        label="Test member"
        value={membershipId}
        placeholder="Choose a test member"
        options={members.map((member) => ({
          value: member.membershipId,
          label: member.displayName,
        }))}
        onChange={(change) => setMembershipId(change.target.value)}
      />
      <SelectField
        label="Test outcome"
        value={outcome}
        options={[
          { value: "VALID", label: "Valid membership" },
          { value: "EXPIRED", label: "Expired credential" },
          { value: "REVOKED", label: "Revoked credential" },
          { value: "INVALID", label: "Invalid credential" },
          { value: "WRONG_SOCIETY", label: "Wrong society" },
          { value: "SERVICE_UNAVAILABLE", label: "Verifier unavailable" },
        ]}
        onChange={(change) =>
          setOutcome(change.target.value as SimulationOutcome)
        }
      />
      <Button
        disabled={!membershipId}
        onClick={() => onSubmit({ membershipId, outcome })}
      >
        Submit simulated proof
      </Button>
    </section>
  );
}
