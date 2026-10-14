"use client";

import { useEffect, type ReactNode } from "react";
import { cn } from "@/lib/cn";

export type ToastVariant = "success" | "error";

// The coloured dot before the message
const dotClasses: Record<ToastVariant, string> = {
  success: "bg-green-success",
  error: "bg-red-fail",
};

type ToastProps = {
  variant: ToastVariant;
  children: ReactNode;
  // Called after `duration` ms so the page can remove the toast
  onDismiss?: () => void;
  duration?: number;
  className?: string;
};

/**
 * Toast from Figma: a short dark message in the top-right corner after an action, e.g. an
 * approval. It disappears by itself; use AlertBanner for anything the user must not miss.
 *
 * @example
 * {toast && (
 *   <Toast variant="success" onDismiss={() => setToast(undefined)}>
 *     Alex N. approved · membership Active until 31 Dec 2026
 *   </Toast>
 * )}
 */
export function Toast({
  variant,
  children,
  onDismiss,
  duration = 5000,
  className,
}: ToastProps) {
  useEffect(() => {
    if (onDismiss === undefined) return;
    const timer = setTimeout(onDismiss, duration);
    return () => clearTimeout(timer);
  }, [onDismiss, duration]);

  return (
    <div
      role="status"
      className={cn(
        "fixed top-24 right-8 z-50 flex items-center gap-3 rounded-md bg-charcoal px-5 py-3 text-body text-white shadow-dialog",
        className,
      )}
    >
      <span
        aria-hidden="true"
        className={cn("size-2.5 shrink-0 rounded-full", dotClasses[variant])}
      />
      {children}
    </div>
  );
}
