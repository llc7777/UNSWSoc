import { useId } from "react";
import { DetailRow } from "@/components/shared/DetailRow";
import { claimLabel } from "@/lib/claims";

type IssuedClaimsProps = {
  /** The claims the issued credential will contain. */
  claims: readonly string[];
  /** The heading level that fits the page's outline. */
  headingLevel?: 2 | 3 | 4;
  /** Test mode issues nothing, so the wording says what a real credential would hold. */
  simulated?: boolean;
};

/** What a credential offer puts in the wallet, shown before its QR code. */
export function IssuedClaims({
  claims,
  headingLevel = 3,
  simulated = false,
}: IssuedClaimsProps) {
  const headingId = useId();
  const Heading = `h${headingLevel}` as const;
  return (
    <section
      aria-labelledby={headingId}
      className="flex max-w-md flex-col gap-2"
    >
      <Heading id={headingId} className="text-body font-semibold">
        What this credential contains
      </Heading>
      <p className="text-callout text-secondary-text">
        {simulated
          ? `Nothing is issued in test mode. A real credential would hold these ${claims.length} details.`
          : `Your wallet keeps these ${claims.length} details. Each later check asks only for the ones it needs.`}
      </p>
      <ul className="flex flex-col gap-2">
        {claims.map((claim) => (
          <li key={claim}>
            <DetailRow
              variant="key-value"
              label={claimLabel(claim)}
              className="bg-white"
            />
          </li>
        ))}
      </ul>
    </section>
  );
}
