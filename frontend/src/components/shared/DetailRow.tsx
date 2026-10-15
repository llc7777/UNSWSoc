import type { ReactNode } from "react";
import { cn } from "@/lib/cn";
import { StatusBadge } from "@/components/shared/StatusBadge";

// Types from the Detail Row component in Figma
export type DetailRowVariant = "claim" | "key-value" | "role";

// Each type: row background/border, label style, value style
const variantClasses: Record<
  DetailRowVariant,
  { row: string; label: string; value: string }
> = {
  claim: { row: "bg-grey-background", label: "text-body", value: "" },
  "key-value": {
    row: "border border-border-grey bg-white",
    label: "text-body",
    value: "text-body",
  },
  role: {
    row: "bg-grey-background",
    label: "text-body-emphasised",
    value: "text-body text-secondary-text",
  },
};

// Shared by every type: label on the left, value on the right
const baseClasses =
  "flex items-center justify-between gap-4 rounded-md px-5 py-3.5";

type DetailRowProps = {
  variant?: DetailRowVariant;
  label: ReactNode;
  value?: ReactNode;
  className?: string;
};

/**
 * Detail Row from Figma: one label/value pair.
 * claim = a claim a sign-in asks for (shows a required badge unless value is given),
 * key-value = stored details, role = an executive role on a society page.
 *
 * @example
 * <DetailRow variant="claim" label="Current enrolment status" />
 * <DetailRow variant="key-value" label="Student number" value="z5123456" />
 * <DetailRow variant="role" label="President" value="Elected · 2026" />
 */
export function DetailRow({
  variant = "key-value",
  label,
  value,
  className,
}: DetailRowProps) {
  const style = variantClasses[variant];
  // Claim rows show a required badge by default
  const shownValue =
    value ?? (variant === "claim" ? <StatusBadge variant="required" /> : null);

  return (
    <div className={cn(baseClasses, style.row, className)}>
      <span className={style.label}>{label}</span>
      {shownValue !== null && <span className={style.value}>{shownValue}</span>}
    </div>
  );
}
