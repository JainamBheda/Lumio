"use client";

import { useEffect, useState } from "react";
import { getSession } from "@/lib/auth-api";
import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  BriefcaseIcon,
  ClipboardListIcon,
  FileTextIcon,
  LayoutDashboardIcon,
  MailIcon,
  SettingsIcon,
  ActivityIcon,
} from "lucide-react";

import { site, type AppSection } from "@/lib/site";
import { cn } from "@/lib/utils";

function SectionIcon({ href }: { href: AppSection["href"] }) {
  switch (href) {
    case "/dashboard":
      return <LayoutDashboardIcon aria-hidden="true" />;
    case "/jobs":
      return <BriefcaseIcon aria-hidden="true" />;
    case "/resume":
      return <FileTextIcon aria-hidden="true" />;
    case "/applications":
      return <ClipboardListIcon aria-hidden="true" />;
    case "/outreach":
      return <MailIcon aria-hidden="true" />;
    case "/settings":
      return <SettingsIcon aria-hidden="true" />;
    case "/admin":
      return <ActivityIcon aria-hidden="true" />;
    default:
      return null;
  }
}

function isActiveSection(pathname: string | null, href: AppSection["href"]) {
  return pathname === href || pathname?.startsWith(`${href}/`) === true;
}

export function AppNav({
  onNavigate,
  className,
}: {
  onNavigate?: () => void;
  className?: string;
}) {
  const pathname = usePathname();
  const [admin, setAdmin] = useState(false);
  useEffect(() => {
    getSession().then((session) => setAdmin(session.admin === true)).catch(() => setAdmin(false));
  }, []);
  // Hiding the link is a convenience; the API enforces access.
  const sections = site.appNav.filter((item) => item.href !== "/admin" || admin);

  return (
    <nav aria-label="Application sections" className={cn("w-full", className)}>
      <ul className="space-y-1">
        {sections.map((item) => {
          const active = isActiveSection(pathname, item.href);

          return (
            <li key={item.href}>
              <Link
                href={item.href}
                aria-current={active ? "page" : undefined}
                onClick={onNavigate}
                className={cn(
                  "flex items-center gap-3 rounded-lg px-3 py-2 text-sm transition-colors outline-none focus-visible:ring-3 focus-visible:ring-ring/50",
                  active
                    ? "bg-sidebar-accent text-sidebar-accent-foreground"
                    : "text-muted-foreground hover:bg-sidebar-accent/60 hover:text-foreground",
                )}
              >
                <span
                  className={cn(
                    "flex size-7 shrink-0 items-center justify-center rounded-md",
                    active
                      ? "bg-brand/10 text-brand"
                      : "bg-muted/70 text-muted-foreground",
                  )}
                >
                  <SectionIcon href={item.href} />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-medium">
                    {item.label}
                  </span>
                  <span className="block truncate text-xs text-muted-foreground">
                    {item.description}
                  </span>
                </span>
                {active ? (
                  <span
                    className="size-1.5 shrink-0 rounded-full bg-brand"
                    aria-hidden="true"
                  />
                ) : null}
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
