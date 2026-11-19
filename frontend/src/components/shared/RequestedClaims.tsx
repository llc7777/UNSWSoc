import { useId, type ReactNode } from "react";
import { DetailRow } from "@/components/shared/DetailRow";
import { TextTile } from "@/components/shared/TextTile";
import { claimLabel } from "@/lib/claims";
import { cn } from "@/lib/cn";

type RequestedClaimsProps = {
  /** The claims this request asks the wallet to disclose. */
  claims: readonly string[];
  /** Why the portal needs them, in one or two sentences. */
  purpose: ReactNode;
  /** The heading level that fits the page's outline. */
  headingLevel?: 2 | 3 | 4;
  /** Use white rows when the panel sits on a grey background. */
  onGrey?: boolean;
  className?: string;
};

/**
 * Lists exactly what a presentation request asks for, and why. Shown before any
 * QR code so the holder knows what they are sharing before they scan.
 */
export function RequestedClaims({
  claims,
  purpose,
  headingLevel = 2,
  onGrey = false,
  className,
}: RequestedClaimsProps) {
  const headingId = useId();
  const Heading = `h${headingLevel}` as const;
  return (
    <section
      aria-labelledby={headingId}
      className={cn("flex max-w-md flex-col gap-3", className)}
    >
      <TextTile className="self-start">
        <Heading id={headingId} className="text-body font-semibold">
          Information requested
        </Heading>
        <p>{purpose}</p>
        <p>
          Only{" "}
          {claims.length === 1
            ? "this claim is"
            : `these ${claims.length} claims are`}{" "}
          requested. Nothing else in the credential is shared.
        </p>
      </TextTile>
      <ClaimRows claims={claims} onGrey={onGrey} />
    </section>
  );
}

/** One row per claim, with a required badge. */
function ClaimRows({
  claims,
  onGrey = false,
}: {
  claims: readonly string[];
  onGrey?: boolean;
}) {
  return (
    <ul className="flex flex-col gap-2">
      {claims.map((claim) => (
        <li key={claim}>
          <DetailRow
            variant="claim"
            label={claimLabel(claim)}
            className={onGrey ? "bg-white" : undefined}
          />
        </li>
      ))}
    </ul>
  );
}
