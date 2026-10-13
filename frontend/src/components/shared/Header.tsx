"use client";

import Image from "next/image";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { type ReactNode } from "react";
import { cn } from "@/lib/cn";

// Roles from the Header component in Figma
export type HeaderRole = "signed-out" | "student" | "executive" | "admin";

export type NavLink = { label: string; href: string };

// Each role's nav tabs differ
const navByRole: Record<HeaderRole, NavLink[]> = {
  "signed-out": [],
  student: [
    { label: "Dashboard", href: "/dashboard" },
    { label: "Societies", href: "/societies" },
  ],
  executive: [
    { label: "Dashboard", href: "/dashboard" },
    { label: "Societies", href: "/societies" },
    { label: "My Society", href: "/my-society" },
  ],
  admin: [
    { label: "Dashboard", href: "/dashboard" },
    { label: "Societies", href: "/societies" },
    { label: "Admin", href: "/admin" },
  ],
};

// White 72px bar with a grey bottom border and 3 columns so the nav bar is centred
const baseClasses =
  "grid h-18 grid-cols-[1fr_auto_1fr] items-center gap-4 border-b border-border-grey bg-white px-8";

type HeaderProps = {
  role?: HeaderRole;
  user?: { name: string; roleLabel: string };
  menu?: ReactNode;
  className?: string;
};

// Initials for avatar
function initials(name: string) {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0].toUpperCase())
    .join("");
}

// Navigation Tabs - one pill in the header nav, tab is yellow when it's the current page
function NavTab({ link, active }: { link: NavLink; active: boolean }) {
  return (
    <Link
      href={link.href}
      aria-current={active ? "page" : undefined}
      className={cn(
        "focus-ring block rounded-full px-6 py-2 transition-colors",
        active
          ? "bg-unsw-yellow text-body-emphasised"
          : "text-body hover:bg-unsw-yellow/50",
      )}
    >
      {link.label}
    </Link>
  );
}

/**
 * Header from Figma: logo, role-based nav tabs and the signed-in identity chip.
 * The current tab is worked out from the URL.
 * Pass `menu` to replace the default avatar (e.g. with a profile menu).
 *
 * @example
 * <Header />
 * <Header role="student" user={{ name: "Alex N.", roleLabel: "Student" }} />
 */
export function Header({
  role = "signed-out",
  user,
  menu,
  className,
}: HeaderProps) {
  const pathname = usePathname();
  const links = navByRole[role];
  const signedIn = role !== "signed-out";

  // A tab is active on its own page and any pages under it
  const isActive = (href: string) =>
    pathname === href || pathname.startsWith(`${href}/`);

  return (
    <header className={cn(baseClasses, className)}>
      {/* Logo and name, linking home */}
      <Link
        href="/"
        className="focus-ring flex w-fit items-center gap-3 rounded-sm"
      >
        <Image
          src="/unsw-logo.png"
          alt="UNSW logo"
          width={44}
          height={44}
          className="size-11 rounded-sm"
        />
        <span className="text-headline">UNSWSoc</span>
      </Link>

      {/* Nav tabs in a light yellow pill when signed in only */}
      <nav aria-label="Main">
        {links.length > 0 && (
          <ul className="flex gap-1 rounded-full bg-light-yellow p-1">
            {links.map((link) => (
              <li key={link.href}>
                <NavTab link={link} active={isActive(link.href)} />
              </li>
            ))}
          </ul>
        )}
      </nav>

      {/* Right side: identity and avatar when signed in, Help when signed out */}
      <div className="flex items-center justify-end gap-3">
        {signedIn && user !== undefined && (
          <span className="rounded-full bg-grey-background px-4 py-2 text-subheadline">
            {user.name} · {user.roleLabel}
          </span>
        )}
        {/* A page's own menu if given, otherwise an initials shown in avatar */}
        {signedIn &&
          (menu ?? (
            <span
              aria-hidden="true"
              className="flex size-9 items-center justify-center rounded-full bg-charcoal text-caption text-white"
            >
              {user ? initials(user.name) : ""}
            </span>
          ))}
        {/* Signed-out visitors see a Help link */}
        {!signedIn && (
          <Link
            href="#"
            className="focus-ring rounded-sm text-body text-secondary-text hover:text-charcoal"
          >
            Help
          </Link>
        )}
      </div>
    </header>
  );
}
