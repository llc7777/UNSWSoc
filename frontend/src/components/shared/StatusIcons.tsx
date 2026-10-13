import type { IconType } from "react-icons";
import {
  LuCircleCheck,
  LuCircleX,
  LuInfo,
  LuLoaderCircle,
  LuTriangleAlert,
} from "react-icons/lu";
import { cn } from "@/lib/cn";

// Types from the Status Icon component in Figma
export type StatusIconVariant =
  "success" | "error" | "warning" | "info" | "loading";

// Each type's icon and colour
const variantClasses: Record<
  StatusIconVariant,
  { Icon: IconType; className: string }
> = {
  success: { Icon: LuCircleCheck, className: "text-green-success" },
  error: { Icon: LuCircleX, className: "text-red-fail" },
  warning: { Icon: LuTriangleAlert, className: "text-orange-pending" },
  info: { Icon: LuInfo, className: "text-blue-status" },
  loading: { Icon: LuLoaderCircle, className: "animate-spin text-blue-status" },
};

type StatusIconProps = {
  variant: StatusIconVariant;
  className?: string;
};

/**
 * Status Icon from Figma: used in status panels, dialogs and empty states.
 * 96px by default; pass a size class to scale it
 *
 * @example
 * <StatusIcon variant="success" />
 * <StatusIcon variant="loading" className="size-14" />
 */
export function StatusIcon({ variant, className }: StatusIconProps) {
  const { Icon, className: variantClassName } = variantClasses[variant];
  // aria-hidden: the icon is decoration, the title next to it says what happened
  return (
    <Icon
      aria-hidden="true"
      className={cn("size-24", variantClassName, className)}
    />
  );
}
