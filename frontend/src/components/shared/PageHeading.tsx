import Link from "next/link";
import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

// Shared by both types: stacked title block with 8px gaps
const baseClasses = "flex flex-col gap-2";

type PageHeadingProps = {
  title: ReactNode;
  subtitle?: ReactNode;
  back?: { href: string; label: string };
  className?: string;
};

/**
 * Page Heading from Figma: the title block at the top of a page.
 * Passing back shows the "with back link" type.
 *
 * @example
 * <PageHeading title="Societies" subtitle="Browse Active societies and apply to join." />
 * <PageHeading title="UNSW Robotics Society" back={{ href: "/societies", label: "All societies" }} />
 */
export function PageHeading({
  title,
  subtitle,
  back,
  className,
}: PageHeadingProps) {
  return (
    <header className={cn(baseClasses, className)}>
      {back !== undefined && (
        <Link
          href={back.href}
          className="focus-ring w-fit rounded-sm text-callout text-blue-status hover:underline"
        >
          {/* aria-hidden: the arrow is decoration, screen readers just read the label */}
          <span aria-hidden="true">← </span>
          {back.label}
        </Link>
      )}
      <h1 className="text-title-2 md:text-title-1">{title}</h1>
      {subtitle !== undefined && (
        <p className="text-body text-secondary-text">{subtitle}</p>
      )}
    </header>
  );
}
