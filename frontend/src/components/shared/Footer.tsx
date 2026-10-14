import Link from "next/link";
import type { IconType } from "react-icons";
import {
  FaFacebook,
  FaInstagram,
  FaLinkedin,
  FaXTwitter,
  FaYoutube,
} from "react-icons/fa6";
import { cn } from "@/lib/cn";

export type FooterLink = { label: string; href: string };

type SocialLink = { label: string; href: string; Icon: IconType };

// Using placeholders as these pages aren't part of any Jira stories yet
const defaultLinks: FooterLink[] = [
  { label: "Privacy", href: "#" },
  { label: "Help", href: "#" },
  { label: "Accessibility", href: "#" },
  { label: "Contact us", href: "#" },
];

// Swap the placeholders for the real account URLs when available
const socialLinks: SocialLink[] = [
  { label: "Instagram", href: "#", Icon: FaInstagram },
  { label: "Facebook", href: "#", Icon: FaFacebook },
  { label: "LinkedIn", href: "#", Icon: FaLinkedin },
  { label: "X", href: "#", Icon: FaXTwitter },
  { label: "YouTube", href: "#", Icon: FaYoutube },
];

// Yellow 56px bar from md up: links on the left, social icons on the right. Stacks on phones
const baseClasses =
  "flex flex-col gap-4 bg-unsw-yellow px-4 py-5 text-charcoal sm:px-8 md:h-14 md:flex-row md:items-center md:justify-between md:px-12 md:py-0";

type FooterProps = {
  links?: FooterLink[];
  className?: string;
};

/**
 * Footer from Figma: yellow bar with site links, copyright and social icons.
 * Uses the default links unless a page passes its own.
 *
 * @example
 * <Footer />
 */
export function Footer({ links = defaultLinks, className }: FooterProps) {
  return (
    <footer className={cn(baseClasses, className)}>
      <div className="flex flex-wrap items-center gap-x-8 gap-y-2">
        <span className="text-headline">UNSWSoc</span>
        <nav aria-label="Footer">
          <ul className="flex flex-wrap gap-x-8 gap-y-2 text-subheadline">
            {links.map((link) => (
              <li key={link.label}>
                <Link
                  href={link.href}
                  className="focus-ring rounded-sm hover:underline"
                >
                  {link.label}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
        <span className="text-subheadline">© 2026 UNSW Sydney</span>
      </div>

      <div className="flex items-center gap-4">
        <span className="text-body-emphasised">Follow us</span>
        <ul className="flex items-center gap-4">
          {socialLinks.map(({ label, href, Icon }) => (
            <li key={label}>
              {/* aria-label: the icon has no text, so screen readers need a name */}
              <a
                href={href}
                aria-label={`UNSWSoc on ${label}`}
                className="focus-ring block rounded-sm hover:opacity-70"
              >
                <Icon aria-hidden="true" className="size-4" />
              </a>
            </li>
          ))}
        </ul>
      </div>
    </footer>
  );
}
