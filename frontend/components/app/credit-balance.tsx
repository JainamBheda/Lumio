"use client";

import Link from "next/link";
import { useEffect, useSyncExternalStore } from "react";
import { CoinsIcon } from "lucide-react";

import { creditCount, creditStatus, creditStore, planName, type CreditState } from "@/lib/credits-api";
import { cn } from "@/lib/utils";

/** The shared balance. A copy under a minute old is reused when another part of the page asks. */
export function useCredits(): CreditState {
  const state = useSyncExternalStore(creditStore.subscribe, creditStore.getSnapshot, creditStore.getServerSnapshot);
  useEffect(() => {
    void creditStore.refresh(60_000);
  }, []);
  return state;
}

const toneClass = {
  ok: "text-foreground",
  low: "text-amber-700 dark:text-amber-400",
  empty: "text-destructive",
} as const;

/** A small link to the plan card, for the top bar on screens without the sidebar. */
export function CreditChip({ className }: { className?: string }) {
  const { summary } = useCredits();
  if (!summary) return null;
  const status = creditStatus(summary);
  return (
    <Link
      href="/settings#plan"
      className={cn("inline-flex h-8 items-center gap-1.5 rounded-lg border px-2.5 text-xs font-medium hover:bg-muted", toneClass[status.tone], className)}
      aria-label={`${status.label}. Plan and credits`}
    >
      <CoinsIcon className="size-3.5" aria-hidden="true" />
      {summary.available}
    </Link>
  );
}

/** The balance with what credits are for, in the sidebar footer. */
export function CreditPanel() {
  const { summary, status: loading } = useCredits();
  if (!summary) {
    return loading === "error" ? null : <div className="h-[4.5rem] animate-pulse rounded-lg bg-muted/60" aria-hidden="true" />;
  }
  const status = creditStatus(summary);
  return (
    <div className="space-y-1.5 rounded-lg border border-sidebar-border bg-background/60 p-3">
      <div className="flex items-center justify-between gap-2">
        <p className="text-xs text-muted-foreground">{planName(summary.plan)}</p>
        <CoinsIcon className="size-3.5 text-muted-foreground" aria-hidden="true" />
      </div>
      <p className={cn("text-sm font-semibold", toneClass[status.tone])}>{status.label}</p>
      {summary.held > 0 ? (
        <p className="text-xs text-muted-foreground">{creditCount(summary.held)} set aside for drafts in progress</p>
      ) : null}
      <Link href="/settings#plan" className="inline-block text-xs font-medium text-brand underline-offset-4 hover:underline">
        Get more credits
      </Link>
    </div>
  );
}
