import Link from "next/link";

import { AppNav } from "@/components/app/app-nav";
import { CreditPanel } from "@/components/app/credit-balance";
import { BrandMark } from "@/components/common/brand-mark";
import { site } from "@/lib/site";

export function AppSidebar() {
  return (
    <aside className="dark sticky top-0 hidden h-dvh w-[var(--sidebar-width)] shrink-0 flex-col border-r border-sidebar-border bg-sidebar text-sidebar-foreground lg:flex">
      <div className="flex h-14 shrink-0 items-center gap-2 border-b border-sidebar-border px-4">
        <BrandMark />
        <div className="min-w-0">
          <Link
            href="/"
            className="block truncate font-semibold tracking-tight"
          >
            {site.name}
          </Link>
          <p className="truncate text-xs text-muted-foreground">Workspace</p>
        </div>
      </div>

      <div className="flex-1 overflow-y-auto p-3">
        <AppNav />
      </div>

      <div className="space-y-3 border-t border-sidebar-border p-4">
        <CreditPanel />
        <p className="text-xs leading-5 text-muted-foreground">
          Emails go out only when you click Send. Review each source before applying.
        </p>
      </div>
    </aside>
  );
}
