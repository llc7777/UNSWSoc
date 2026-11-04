"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { useNow } from "@/components/votes/VoteBadge";
import { ApiError, apiFetch } from "@/lib/api";
import { formatEventDay, formatEventTime } from "@/lib/dates";
import type {
  EventResponse,
  MyEventResponse,
  SocietyDetailResponse,
} from "@/lib/types";
import { useMyMemberships } from "@/lib/useMyMemberships";
import { ELIGIBILITY_LABEL } from "./EventBadge";
import { eventsPath } from "./useSocietyEvents";

type Load =
  | { state: "loading" }
  | { state: "error"; message: string }
  | {
      state: "ready";
      society: SocietyDetailResponse;
      event: EventResponse;
      // Unknown when /me/events failed: registering waits until it is known
      registered: boolean | undefined;
    };

const json = <T,>(path: string) =>
  apiFetch(path).then((r) => r.json() as Promise<T>);

const NOT_FOUND = "This event doesn't exist or isn't listed any more.";

function registerProblem(error: unknown, societyName: string) {
  if (error instanceof ApiError && error.code === "SOCIETY_SUSPENDED")
    return `${societyName} is suspended, so registration is paused.`;
  if (error instanceof ApiError && error.status === 403)
    return `Only active members of ${societyName} can register for this event.`;
  if (error instanceof ApiError && error.status === 409)
    return "You couldn't be registered: you may already be registered, or the event is full or has closed.";
  if (error instanceof ApiError && error.status === 404) return NOT_FOUND;
  return "You weren't registered. Try again.";
}

/**
 * H18CBANANA-21 and H18CBANANA-22: an event on its society's page. Any student sees its details; an eligible
 * one can register, and the event then shows on their dashboard.
 */
export function EventDetail({
  societyId,
  eventId,
}: {
  societyId: string;
  eventId: string;
}) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [attempt, setAttempt] = useState(0);
  const { load: memberships, reload: reloadMemberships } = useMyMemberships();
  const [registering, setRegistering] = useState(false);
  const [problem, setProblem] = useState<string>();
  const [justRegistered, setJustRegistered] = useState(false);
  const now = useNow();

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      json<SocietyDetailResponse>(
        `/societies/${encodeURIComponent(societyId)}`,
      ),
      json<EventResponse[]>(eventsPath(societyId)),
      json<MyEventResponse[]>("/me/events").then(
        (mine) => mine.some((e) => e.eventId === eventId),
        () => undefined,
      ),
    ])
      .then(([society, events, registered]) => {
        if (cancelled) return;
        const event = events.find((e) => e.eventId === eventId);
        setLoad(
          event === undefined
            ? { state: "error", message: NOT_FOUND }
            : { state: "ready", society, event, registered },
        );
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({
            state: "error",
            message:
              error instanceof ApiError && error.status === 404
                ? NOT_FOUND
                : "We couldn't load this event. Refresh the page to try again.",
          });
      });
    return () => {
      cancelled = true;
    };
  }, [societyId, eventId, attempt]);

  async function register() {
    if (load.state !== "ready") return;
    setRegistering(true);
    setProblem(undefined);
    try {
      const response = await apiFetch(
        `${eventsPath(societyId)}/${encodeURIComponent(eventId)}/registrations`,
        { method: "POST" },
      );
      const event = (await response.json()) as EventResponse;
      setLoad({ ...load, event, registered: true });
      setJustRegistered(true);
    } catch (error) {
      setProblem(registerProblem(error, load.society.name));
      // Places, membership or the event itself may have changed: show what is true now
      setAttempt((count) => count + 1);
      reloadMemberships();
    } finally {
      setRegistering(false);
    }
  }

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading event</span>
      </div>
    );
  }

  const back = {
    href: `/societies/${encodeURIComponent(societyId)}`,
    label: load.state === "ready" ? load.society.name : "Society",
  };

  if (load.state === "error") {
    return (
      <>
        <PageHeading title="Event" back={back} />
        <AlertBanner variant="error" title={load.message} />
      </>
    );
  }

  const { society, event, registered } = load;
  const placesLeft = Math.max(0, event.capacity - event.registeredCount);
  const membersOnly = event.eligibility === "MEMBERS_ONLY";
  const membership =
    memberships.state === "ready"
      ? memberships.memberships.find((m) => m.societyId === societyId)
      : undefined;

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageHeading
          title={event.title}
          subtitle={`${formatEventDay(event.startsAt)} · ${formatEventTime(event.startsAt)} to ${formatEventTime(event.endsAt)} · ${event.location}`}
          back={back}
        />
        {event.status === "CANCELLED" ? (
          <StatusBadge variant="revoked">Cancelled</StatusBadge>
        ) : (
          <StatusBadge variant="info">
            {ELIGIBILITY_LABEL[event.eligibility]}
          </StatusBadge>
        )}
      </div>

      <div className="grid items-start gap-8 md:grid-cols-[minmax(0,1fr)_minmax(0,20rem)]">
        <div className="flex flex-col gap-2">
          <DetailRow
            variant="key-value"
            label="Eligibility"
            value={membersOnly ? "Active members only" : "All current students"}
          />
          <DetailRow
            variant="key-value"
            label="Places"
            value={`${placesLeft} of ${event.capacity} left`}
          />
          <DetailRow variant="key-value" label="Host" value={society.name} />
        </div>

        <div className="flex flex-col gap-4">
          <RegisterPanel
            {...{ event, society, registered, placesLeft, now, justRegistered }}
            membership={
              memberships.state === "error"
                ? "unknown"
                : memberships.state === "loading"
                  ? "loading"
                  : membership?.status === "ACTIVE"
                    ? "active"
                    : "none"
            }
            registering={registering}
            onRegister={register}
            onRetry={() => {
              setAttempt((count) => count + 1);
              reloadMemberships();
            }}
          />
          {problem !== undefined && (
            <AlertBanner variant="error" title={problem} />
          )}
        </div>
      </div>
    </>
  );
}

function RegisterPanel({
  event,
  society,
  registered,
  placesLeft,
  now,
  justRegistered,
  membership,
  registering,
  onRegister,
  onRetry,
}: {
  event: EventResponse;
  society: SocietyDetailResponse;
  registered: boolean | undefined;
  placesLeft: number;
  now: number;
  justRegistered: boolean;
  membership: "loading" | "unknown" | "active" | "none";
  registering: boolean;
  onRegister: () => void;
  onRetry: () => void;
}) {
  if (event.status === "CANCELLED") {
    return (
      <TextTile title="Register">
        This event was cancelled by {society.name}.
      </TextTile>
    );
  }
  if (registered === true) {
    return (
      <TextTile title="Register">
        <div className="flex flex-col items-start gap-3">
          <p>
            {justRegistered
              ? "You're registered. This event is now on your dashboard."
              : "You're registered for this event."}
          </p>
          <StatusBadge variant="approved">Registered</StatusBadge>
          {justRegistered && (
            <Button variant="outline" href="/dashboard">
              View my dashboard
            </Button>
          )}
        </div>
      </TextTile>
    );
  }
  if (now >= Date.parse(event.startsAt)) {
    return (
      <TextTile title="Register">
        Registration closed when the event started.
      </TextTile>
    );
  }
  // Unknown is not "not registered" or "not a member", so registering waits until both are known
  if (
    registered === undefined ||
    (event.eligibility === "MEMBERS_ONLY" && membership === "unknown")
  ) {
    return (
      <TextTile title="Register">
        <div className="flex flex-col items-start gap-3">
          <p>
            We couldn&apos;t check whether you can register, so registering is
            paused.
          </p>
          <Button variant="outline" onClick={onRetry}>
            Try again
          </Button>
        </div>
      </TextTile>
    );
  }
  if (placesLeft === 0) {
    return <TextTile title="Register">This event is full.</TextTile>;
  }
  if (event.eligibility === "MEMBERS_ONLY" && membership !== "active") {
    return (
      <TextTile title="Register">
        {membership === "loading" ? (
          <p>Checking your membership…</p>
        ) : (
          <div className="flex flex-col items-start gap-3">
            <p>
              Only active members of {society.name} can register. Join the
              society to take part.
            </p>
            <Button
              variant="outline"
              href={`/societies/${encodeURIComponent(society.id)}`}
            >
              View society
            </Button>
          </div>
        )}
      </TextTile>
    );
  }

  return (
    <>
      <TextTile title="Register">
        {event.eligibility === "MEMBERS_ONLY"
          ? "You are an Active member, so you can register."
          : "Open to all current UNSW students, so you can register."}
      </TextTile>
      <Button
        className="self-start"
        onClick={onRegister}
        disabled={registering}
      >
        {registering ? "Registering…" : "Register"}
      </Button>
    </>
  );
}
