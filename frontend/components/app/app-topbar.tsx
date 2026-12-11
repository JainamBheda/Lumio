"use client";

import { NotificationBell } from "@/components/app/notification-bell";
import Link from "next/link";
import { usePathname } from "next/navigation";

import { CreditChip } from "@/components/app/credit-balance";
import { MobileNav } from "@/components/app/mobile-nav";
import { ThemeToggle } from "@/components/app/theme-toggle";
import { SessionActions } from "@/components/auth/session-actions";
import { Button } from "@/components/ui/button";
import { useAdminAccess } from "@/components/admin/use-admin-access";
import { visibleSections } from "@/lib/admin-access";
import { site } from "@/lib/site";

export function AppTopbar() {
  const pathname = usePathname();
  const admin = useAdminAccess() === "admin";
  // A non-administrator on an admin address sees a plain "not found" page, so the title must not name it.
  const current = visibleSections(site.appNav, admin).find(
    (item) =>
      pathname === item.href || pathname?.startsWith(`${item.href}/`) === true,
  );

  return (
    <header className="sticky top-0 z-30 flex h-14 shrink-0 items-center gap-3 border-b bg-background/90 px-4 backdrop-blur lg:px-6">
      <div className="lg:hidden">
        <MobileNav />
      </div>

      <div className="min-w-0">
        <p className="text-[0.65rem] font-semibold tracking-[0.18em] text-muted-foreground uppercase">
          Workspace
        </p>
        <p className="truncate text-sm font-medium">{current?.label ?? "Lumio"}</p>
      </div>

      <div className="ml-auto flex items-center gap-2">
        <CreditChip className="lg:hidden" />
        <NotificationBell />
        <SessionActions variant="ghost" size="sm" />
        <ThemeToggle />
        <Button asChild variant="ghost" size="sm" className="hidden sm:inline-flex">
          <Link href="/">Back to site</Link>
        </Button>
      </div>
    </header>
  );
}
