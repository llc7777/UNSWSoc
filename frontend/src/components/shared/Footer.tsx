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

// Yellow 56px bar: links on the left, social icons on the right
const baseClasses =
  "flex h-14 items-center justify-between bg-unsw-yellow px-12 text-charcoal";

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
      <div className="flex items-center gap-8">
        <span className="text-headline">UNSWSoc</span>
        <nav aria-label="Footer">
          <ul className="flex gap-8 text-subheadline">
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
