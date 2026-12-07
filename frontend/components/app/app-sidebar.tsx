import Link from "next/link";
import { SparklesIcon } from "lucide-react";

import { AppNav } from "@/components/app/app-nav";
import { CreditPanel } from "@/components/app/credit-balance";
import { site } from "@/lib/site";

export function AppSidebar() {
  return (
    <aside className="sticky top-0 hidden h-dvh w-[var(--sidebar-width)] shrink-0 flex-col border-r border-sidebar-border bg-sidebar lg:flex">
      <div className="flex h-14 shrink-0 items-center gap-2 border-b border-sidebar-border px-4">
        <span className="flex size-8 items-center justify-center rounded-lg bg-brand text-brand-foreground">
          <SparklesIcon className="size-4" aria-hidden="true" />
        </span>
        <div className="min-w-0">
          <Link
            href="/"
            className="block truncate text-sm font-semibold tracking-tight"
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
