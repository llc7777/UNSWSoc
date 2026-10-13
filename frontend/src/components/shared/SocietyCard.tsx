import Link from "next/link";
import { cn } from "@/lib/cn";
import { StatusBadge } from "@/components/shared/StatusBadge";

// Membership options from Society Card component in fig
export type SocietyCardMembership = "none" | "pending" | "member";

// Shared by every membership: white card, grey border, rounded corners
const baseClasses =
  "flex flex-col gap-3 rounded-lg border border-border-grey bg-white p-6";

type SocietyCardProps = {
  name: string;
  category: string;
  description: string;
  href: string;
  membership?: SocietyCardMembership;
  className?: string;
};

// initials for avatar
function initials(name: string) {
  return name
    .split(/\s+/)
    .filter((word) => word && word.toUpperCase() !== "UNSW")
    .slice(0, 2)
    .map((word) => word[0].toUpperCase())
    .join("");
}

/**
 * Society Card from Figma: a society in the directory, with the viewer's membership status
 * None shows no badge, Pending shows a pending badge, Member shows an active badge
 *
 * @example
 * <SocietyCard
 *   name="UNSW Robotics Society"
 *   category="Engineering"
 *   description="Build and compete with robots…"
 *   href="/societies/robotics"
 *   membership="pending"
 * />
 */
export function SocietyCard({
  name,
  category,
  description,
  href,
  membership = "none",
  className,
}: SocietyCardProps) {
  return (
    <article className={cn(baseClasses, className)}>
      {/* Top row: initials avatar, then name and category */}
      <div className="flex items-center gap-3">
        {/* aria-hidden: the initials repeat the name, screen readers just read the name */}
        <span
          aria-hidden="true"
          className="flex size-14 shrink-0 items-center justify-center rounded-md bg-light-yellow text-headline"
        >
          {initials(name)}
        </span>
        <div className="flex flex-col gap-0.5">
          <h3 className="text-headline">{name}</h3>
          <p className="text-footnote text-secondary-text">{category}</p>
        </div>
      </div>

      <p className="text-callout text-secondary-text">{description}</p>

      {/* Bottom row: link on the left, membership badge on the right */}
      <div className="flex items-center justify-between gap-4">
        <Link
          href={href}
          className="focus-ring rounded-sm text-body-emphasised text-blue-status hover:underline"
        >
          View society <span aria-hidden="true">→</span>
        </Link>
        {membership === "pending" && <StatusBadge variant="pending" />}
        {membership === "member" && <StatusBadge variant="active" />}
      </div>
    </article>
  );
}
