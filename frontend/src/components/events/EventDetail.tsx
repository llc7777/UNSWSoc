"use client";

import { useCallback, useEffect, useState, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { Toast } from "@/components/shared/Toast";
import { useNow } from "@/components/votes/VoteBadge";
import { ApiError, apiFetch } from "@/lib/api";
import { formatEventDay, formatEventTime } from "@/lib/dates";
import type {
  EventResponse,
  MyEventResponse,
  SocietyDetailResponse,
} from "@/lib/types";
import { useMyMemberships } from "@/lib/useMyMemberships";
import {
  CancelRegistrationDialog,
  cancelRegistration,
  cancelRegistrationProblem,
} from "./CancelRegistration";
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
  if (error instanceof ApiError && error.code === "NOT_ACTIVE_MEMBER")
    return `Only Active members of ${societyName} can register. Apply to join first.`;
  if (error instanceof ApiError && error.code === "EVENT_FULL")
    return "The last place was taken before your registration went through.";
  if (error instanceof ApiError && error.code === "ALREADY_REGISTERED")
    return "You're already registered for this event.";
  if (error instanceof ApiError && error.code === "EVENT_CLOSED")
    return "Registration closed: the event has started or was cancelled.";
  if (error instanceof ApiError && error.status === 404) return NOT_FOUND;
  return "You weren't registered. Try again.";
}

/**
 * An event on its society's page. Any student sees its details; an eligible one can register, and the event then
 * shows on their dashboard.
 */
export function EventDetail({
  societyId,
  eventId,
}: {
  societyId: string;
  eventId: string;
}) {
  const router = useRouter();
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [attempt, setAttempt] = useState(0);
  const { load: memberships, reload: reloadMemberships } = useMyMemberships();
  const [registering, setRegistering] = useState(false);
  const [problem, setProblem] = useState<string>();
  const [askingToCancel, setAskingToCancel] = useState(false);
  const [cancellingRegistration, setCancellingRegistration] = useState(false);
  const [cancelled, setCancelled] = useState(false);
  const dismissCancelled = useCallback(() => setCancelled(false), []);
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
      // The confirmation is on the dashboard, where the registration now shows
      router.push(`/dashboard?registered=${encodeURIComponent(eventId)}`);
    } catch (error) {
      setProblem(registerProblem(error, load.society.name));
      // Places, membership or the event itself may have changed: show what is true now
      setAttempt((count) => count + 1);
      reloadMemberships();
    } finally {
      setRegistering(false);
    }
  }

  async function cancelMine() {
    if (load.state !== "ready") return;
    setCancellingRegistration(true);
    setProblem(undefined);
    try {
      const event = await cancelRegistration(societyId, eventId);
      setLoad({ ...load, event, registered: false });
      setCancelled(true);
    } catch (error) {
      setProblem(cancelRegistrationProblem(error));
      setAttempt((count) => count + 1);
    } finally {
      setCancellingRegistration(false);
      setAskingToCancel(false);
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
            {...{ event, society, registered, placesLeft, now }}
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
            onCancelRegistration={() => setAskingToCancel(true)}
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
      {cancelled && (
        <Toast variant="success" onDismiss={dismissCancelled}>
          Registration cancelled. Your place has been released.
        </Toast>
      )}
      <CancelRegistrationDialog
        title={event.title}
        open={askingToCancel}
        busy={cancellingRegistration}
        onConfirm={() => void cancelMine()}
        onClose={() => setAskingToCancel(false)}
      />
    </>
  );
}

function RegisterPanel({
  event,
  society,
  registered,
  placesLeft,
  now,
  membership,
  registering,
  onRegister,
  onCancelRegistration,
  onRetry,
}: {
  event: EventResponse;
  society: SocietyDetailResponse;
  registered: boolean | undefined;
  placesLeft: number;
  now: number;
  membership: "loading" | "unknown" | "active" | "none";
  registering: boolean;
  onRegister: () => void;
  onCancelRegistration: () => void;
  onRetry: () => void;
}) {
  if (event.status === "CANCELLED") {
    return (
      <Closed title="Registration closed">
        {society.name} cancelled this event.
      </Closed>
    );
  }
  if (registered === true) {
    return (
      <TextTile title="Register">
        <div className="flex flex-col items-start gap-3">
          <p>You&apos;re registered for this event.</p>
          <StatusBadge variant="approved">Registered</StatusBadge>
          {now < Date.parse(event.startsAt) && (
            <>
              <Button variant="outline" onClick={onCancelRegistration}>
                Cancel registration
              </Button>
              <p className="text-footnote text-secondary-text">
                Cancelling releases your place.
              </p>
            </>
          )}
        </div>
      </TextTile>
    );
  }
  if (now >= Date.parse(event.startsAt)) {
    return (
      <Closed title="Registration closed">
        Registration closed when the event started.
      </Closed>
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
    return (
      <Closed title="Registration closed" badge="Full">
        This event is full; all {event.capacity} places are taken.
      </Closed>
    );
  }
  if (event.eligibility === "MEMBERS_ONLY" && membership === "loading") {
    return <TextTile title="Register">Checking your membership…</TextTile>;
  }
  if (event.eligibility === "MEMBERS_ONLY" && membership !== "active") {
    return (
      <Closed variant="error" title="Registration refused: members only">
        Only Active members of {society.name} can register. Apply to join first.
      </Closed>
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

/** Why registration isn't possible, with the Register button greyed out under it. */
function Closed({
  title,
  badge,
  variant = "warning",
  children,
}: {
  title: string;
  badge?: string;
  variant?: "warning" | "error";
  children: ReactNode;
}) {
  return (
    <>
      <AlertBanner variant={variant} title={title}>
        {children}
      </AlertBanner>
      {badge !== undefined && (
        <StatusBadge variant="neutral" className="self-start">
          {badge}
        </StatusBadge>
      )}
      <Button className="self-start" disabled>
        Register
      </Button>
    </>
  );
}
