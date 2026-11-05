import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { formatSydneyDate } from "@/lib/dates";
import type { MyMembershipResponse } from "@/lib/types";
import { REMINDER_WINDOW_MS } from "@/lib/useMyMemberships";

/** Active memberships that end within the next 14 days, soonest first. */
function endingSoon(memberships: MyMembershipResponse[], now: number) {
  const cutoff = now + REMINDER_WINDOW_MS;
  return memberships
    .flatMap((membership) =>
      membership.status === "ACTIVE" && membership.expiresAt !== null
        ? [{ membership, ends: Date.parse(membership.expiresAt) }]
        : [],
    )
    .filter(({ ends }) => ends > now && ends <= cutoff)
    .sort((a, b) => a.ends - b.ends);
}

/** Warns the student before a membership expires (H18CBANANA-30). */
export function ExpiryReminder({
  memberships,
  now,
}: {
  memberships: MyMembershipResponse[];
  now: number;
}) {
  const soon = endingSoon(memberships, now);
  if (soon.length === 0) {
    return null;
  }

  return (
    <AlertBanner
      variant="warning"
      title={
        soon.length === 1
          ? "A membership ends soon"
          : `${soon.length} memberships end soon`
      }
    >
      {/* AlertBanner wraps children in a <p>, so a list here has to be spans */}
      <span role="list" className="flex flex-col gap-1">
        {soon.map(({ membership, ends }) => (
          <span role="listitem" key={membership.societyId}>
            {membership.societyName} ends on {formatSydneyDate(ends)}.
          </span>
        ))}
      </span>
      <span className="mt-1 block">
        Check your society&apos;s renewal window before your membership expires.
      </span>
      <span className="mt-3 flex flex-wrap gap-2">
        {soon.map(({ membership }) => (
          <Button
            key={membership.societyId}
            variant="outline"
            href={`/memberships/${encodeURIComponent(membership.societyId)}/renew`}
          >
            Renew {membership.societyName}
          </Button>
        ))}
      </span>
    </AlertBanner>
  );
}
