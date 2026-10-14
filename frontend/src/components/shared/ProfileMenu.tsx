"use client";

import Link from "next/link";
import { useEffect, useId, useRef, useState } from "react";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { cn } from "@/lib/cn";

type ProfileMenuProps = {
  name: string;
  /** Shown under the name, e.g. "Verified student" */
  badge: string;
  /** Adds "Session ends after N min inactivity" when given */
  sessionMinutes?: number;
  dashboardHref?: string;
  onSignOut: () => void;
  className?: string;
};

// Initials for the avatar
function initials(name: string) {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0].toUpperCase())
    .join("");
}

/**
 * Profile menu from Storyboard 6: the avatar opens a menu with who is signed in, their role, how long an
 * idle session lasts, and Sign out. Pass it to Header's `menu`.
 *
 * @example
 * <Header role="student" menu={<ProfileMenu name="Alex N." badge="Verified student" sessionMinutes={30} onSignOut={signOut} />} />
 */
export function ProfileMenu({
  name,
  badge,
  sessionMinutes,
  dashboardHref = "/dashboard",
  onSignOut,
  className,
}: ProfileMenuProps) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const menuId = useId();

  // Closes on Escape (back to the avatar) and on a click anywhere outside
  useEffect(() => {
    if (!open) return;
    function onMouseDown(event: MouseEvent) {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    }
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setOpen(false);
        button.current?.focus();
      }
    }
    document.addEventListener("mousedown", onMouseDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onMouseDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  return (
    <div ref={root} className={cn("relative", className)}>
      <button
        ref={button}
        type="button"
        aria-label="Account menu"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={() => setOpen((current) => !current)}
        className="focus-ring flex size-9 items-center justify-center rounded-full bg-charcoal text-caption text-unsw-yellow"
      >
        {initials(name)}
      </button>
      {open && (
        <div
          id={menuId}
          role="menu"
          aria-label="Account"
          className="absolute top-full right-0 z-20 mt-2 flex w-64 flex-col gap-3 rounded-md border border-border-grey bg-white p-4 shadow-tile"
        >
          <div className="flex flex-col items-start gap-1.5">
            <p className="text-headline">{name}</p>
            <StatusBadge variant="verified">{badge}</StatusBadge>
          </div>
          <Link
            role="menuitem"
            href={dashboardHref}
            onClick={() => setOpen(false)}
            className="focus-ring w-fit rounded-sm text-body hover:underline"
          >
            My dashboard
          </Link>
          {sessionMinutes !== undefined && (
            <p className="border-t border-border-grey pt-3 text-caption text-secondary-text">
              Session ends after {sessionMinutes} min inactivity
            </p>
          )}
          <button
            role="menuitem"
            type="button"
            onClick={() => {
              setOpen(false);
              onSignOut();
            }}
            className="focus-ring w-fit rounded-sm text-body-emphasised text-red-fail hover:underline"
          >
            Sign out
          </button>
        </div>
      )}
    </div>
  );
}
