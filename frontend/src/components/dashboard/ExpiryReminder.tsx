import { AlertBanner } from "@/components/shared/AlertBanner";
import type { MyMembershipResponse } from "@/lib/types";

const REMINDER_DAYS = 14;
const DAY_MS = 24 * 60 * 60 * 1000;

/** Active memberships that end within the next 14 days, soonest first. */
function endingSoon(memberships: MyMembershipResponse[], now: number) {
  const cutoff = now + REMINDER_DAYS * DAY_MS;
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
      <ul className="flex flex-col gap-1">
        {soon.map(({ membership, ends }) => (
          <li key={membership.societyId}>
            {membership.societyName} ends on {formatDate(ends)}.
          </li>
        ))}
      </ul>
      <p>Apply again from the society&apos;s page once it expires to renew.</p>
    </AlertBanner>
  );
}

function formatDate(time: number) {
  return new Date(time).toLocaleDateString("en-AU", {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "Australia/Sydney",
  });
}
