import { StatusBadge } from "@/components/shared/StatusBadge";
import type { EventEligibility, EventStatus } from "@/lib/types";

export const ELIGIBILITY_LABEL = {
  MEMBERS_ONLY: "Members only",
  ALL_STUDENTS: "All students",
} as const satisfies Record<EventEligibility, string>;

/** Cancelled comes from the backend. Upcoming, happening now and ended come from the times. */
export function EventBadge({
  event,
  now,
}: {
  event: { status: EventStatus; startsAt: string; endsAt: string };
  now: number;
}) {
  if (event.status === "CANCELLED")
    return <StatusBadge variant="revoked">Cancelled</StatusBadge>;
  if (now < Date.parse(event.startsAt))
    return <StatusBadge variant="info">Upcoming</StatusBadge>;
  if (now < Date.parse(event.endsAt))
    return <StatusBadge variant="active">Happening now</StatusBadge>;
  return <StatusBadge variant="neutral">Ended</StatusBadge>;
}

/** Only an event that hasn't started or been cancelled can still be edited or cancelled. */
export const isChangeable = (
  event: { status: EventStatus; startsAt: string },
  now: number,
) => event.status !== "CANCELLED" && now < Date.parse(event.startsAt);
