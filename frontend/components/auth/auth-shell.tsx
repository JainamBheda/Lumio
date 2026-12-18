import Link from "next/link";
import {
  BellIcon,
  FileTextIcon,
  ListChecksIcon,
  SearchIcon,
} from "lucide-react";

import { BrandMark } from "@/components/common/brand-mark";

const highlights = [
  { label: "Search roles", icon: SearchIcon, place: "top-left" },
  { label: "Check eligibility", icon: ListChecksIcon, place: "top-right" },
  { label: "Review resume", icon: FileTextIcon, place: "bottom-left" },
  { label: "Set reminders", icon: BellIcon, place: "bottom-right" },
] as const;

/**
 * Layout for the signed-out pages. Phones show the form as a card. From tablet
 * width up, the screen splits into a brand panel and the form.
 */
export function AuthShell({
  heading,
  children,
}: {
  heading: string;
  children: React.ReactNode;
}) {
  return (
    <main id="main-content" className="auth-shell flex-1">
      <h1 className="sr-only">{heading}</h1>

      <aside className="auth-showcase dark ember" aria-label="About Pentalamp">
        <Link href="/" className="flex items-center gap-2.5 self-start text-2xl font-semibold tracking-tight" aria-label="Pentalamp home">
          <BrandMark className="size-10" />
          <span>Pentalamp</span>
        </Link>

        <div className="auth-showcase-art" aria-hidden="true">
          <BrandMark large className="lamp-glow size-3/5" />
          {highlights.map(({ label, icon: Icon, place }) => (
            <span key={label} className="auth-chip" data-place={place}>
              <Icon className="size-4" />
              {label}
            </span>
          ))}
        </div>

        <div className="space-y-3">
          <p className="auth-showcase-title">Light up your first job search.</p>
          <p className="max-w-md text-sm leading-6 opacity-90 lg:text-base lg:leading-7">
            Find roles, check your fit and track every application in one private workspace.
          </p>
        </div>
      </aside>

      <div className="auth-panel">{children}</div>
    </main>
  );
}
