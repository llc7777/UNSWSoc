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

// UNSW yellow band: one 72px row from md up with the nav centred, two rows on phones with the tabs underneath
const baseClasses =
  "grid grid-cols-[1fr_auto] items-center gap-x-4 bg-unsw-yellow px-4 text-charcoal sm:px-8 md:h-18 md:grid-cols-[1fr_auto_1fr]";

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

// Navigation Tabs - plain text on the band, the current page gets a charcoal underline
// pt-[3px] balances the 3px bottom border so the label stays centred in the bar
function NavTab({ link, active }: { link: NavLink; active: boolean }) {
  return (
    <Link
      href={link.href}
      aria-current={active ? "page" : undefined}
      className={cn(
        "focus-ring flex h-11 items-center border-b-3 px-1 pt-[3px] whitespace-nowrap transition-colors md:h-18",
        active
          ? "border-charcoal text-body-emphasised"
          : "border-transparent text-body text-charcoal/75 hover:border-charcoal/30 hover:text-charcoal",
      )}
    >
      {link.label}
    </Link>
  );
}

/**
 * Header: UNSW crest and name, role-based nav tabs and the signed-in identity on the yellow band.
 * The current tab is worked out from the URL.
 * Pass `menu` to replace the default avatar (e.g. with a profile menu).
 * On phones the tabs drop to a second row that scrolls sideways if it has to.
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
      {/* Crest and name, linking home. The png has a transparent background so it sits on the band */}
      <Link
        href="/"
        className="focus-ring col-start-1 row-start-1 flex w-fit items-center gap-3 rounded-sm py-2.5 md:py-0"
      >
        <Image
          src="/unsw-logo.png"
          alt="UNSW logo"
          width={44}
          height={44}
          className="size-9 md:size-11"
        />
        <span className="text-headline">UNSWSoc</span>
      </Link>

      {/* Nav tabs when signed in only; each role gets its own set from navByRole */}
      <nav
        aria-label="Main"
        className="col-span-2 row-start-2 overflow-x-auto md:col-span-1 md:col-start-2 md:row-start-1 md:overflow-visible"
      >
        {links.length > 0 && (
          <ul className="flex gap-6 md:gap-8">
            {links.map((link) => (
              <li key={link.href}>
                <NavTab link={link} active={isActive(link.href)} />
              </li>
            ))}
          </ul>
        )}
      </nav>

      {/* Right side: identity and avatar when signed in, Help when signed out */}
      <div className="col-start-2 row-start-1 flex items-center justify-end gap-4 md:col-start-3">
        {signedIn && user !== undefined && (
          <span className="hidden text-subheadline sm:inline">
            {user.name}{" "}
            <span className="text-charcoal/70">· {user.roleLabel}</span>
          </span>
        )}
        {/* A page's own menu if given, otherwise the initials avatar */}
        {signedIn &&
          (menu ?? (
            <span
              aria-hidden="true"
              className="flex size-9 items-center justify-center rounded-full bg-charcoal text-caption text-unsw-yellow"
            >
              {user ? initials(user.name) : ""}
            </span>
          ))}
        {/* Signed-out visitors see a Help link */}
        {!signedIn && (
          <Link
            href="#"
            className="focus-ring rounded-sm text-body text-charcoal/80 hover:text-charcoal"
          >
            Help
          </Link>
        )}
      </div>
    </header>
  );
}
