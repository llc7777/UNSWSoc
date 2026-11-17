import type { ReactNode } from "react";
import { DetailRow } from "@/components/shared/DetailRow";
import { TextTile } from "@/components/shared/TextTile";
import { claimLabel } from "@/lib/claims";
import { cn } from "@/lib/cn";

type RequestedClaimsProps = {
  /** The claims this request asks the wallet to disclose. */
  claims: readonly string[];
  /** Why the portal needs them, in one or two sentences. */
  purpose: ReactNode;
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
  onGrey = false,
  className,
}: RequestedClaimsProps) {
  return (
    <section
      aria-label="Information requested"
      className={cn("flex max-w-md flex-col gap-3", className)}
    >
      <TextTile title="Information requested" className="self-start">
        <p>{purpose}</p>
        <p>
          Only{" "}
          {claims.length === 1
            ? "this claim is"
            : `these ${claims.length} claims are`}{" "}
          requested. Nothing else in the credential is shared.
        </p>
      </TextTile>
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
    </section>
  );
}
