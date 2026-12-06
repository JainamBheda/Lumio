"use client";

import type { ReactNode } from "react";
import Link from "next/link";

import { LoadingPanel } from "@/components/common/loading-panel";
import { Button } from "@/components/ui/button";
import { useAdminAccess } from "@/components/admin/use-admin-access";

/**
 * Renders admin pages only for administrators. Everyone else gets the same "not found" page as any
 * unknown address, and no admin component mounts, so no admin request is ever sent from their browser.
 * The backend refuses every admin API to non-administrators regardless.
 */
export function AdminGate({ children }: { children: ReactNode }) {
  const access = useAdminAccess();
  if (access === "checking") return <LoadingPanel />;
  if (access === "denied") {
    return (
      <div className="mx-auto flex max-w-xl flex-col items-start gap-4 py-16">
        <p className="text-sm font-medium text-muted-foreground">404</p>
        <h1 className="text-2xl font-semibold tracking-tight">Page not found</h1>
        <p className="text-sm text-muted-foreground">This page does not exist or is not available to your account.</p>
        <Button asChild variant="outline">
          <Link href="/dashboard">Go to dashboard</Link>
        </Button>
      </div>
    );
  }
  return <>{children}</>;
}
