"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { CheckCircle2Icon, CircleIcon, XIcon } from "lucide-react";
import { toast } from "sonner";

import { Button } from "@/components/ui/button";
import { drafts } from "@/lib/career-api";
import { getGmail } from "@/lib/gmail-api";
import { checklistSteps, getChecklist, setChecklistDismissed, type Checklist, type ChecklistGmail } from "@/lib/matches-api";
import { cn } from "@/lib/utils";

/** Three steps to the first outreach. Hidden once dismissed; the choice is kept on the account. */
export function OnboardingChecklist() {
  const [state, setState] = useState<Checklist | null>(null);
  const [draftCount, setDraftCount] = useState(0);
  const [gmail, setGmail] = useState<ChecklistGmail>("OFF");

  useEffect(() => {
    let live = true;
    getChecklist().then((value) => { if (live) setState(value); }).catch(() => { /* The checklist is optional. */ });
    drafts().then((items) => { if (live) setDraftCount(items.length); }).catch(() => { /* Counted as none. */ });
    getGmail().then((status) => {
      if (!live) return;
      setGmail(!status.available ? "OFF" : status.connected ? "CONNECTED" : status.reconnect ? "RECONNECT" : "NOT_CONNECTED");
    }).catch(() => { /* Shown as switched off. */ });
    return () => { live = false; };
  }, []);

  if (!state || state.dismissed) return null;
  const steps = checklistSteps({ resumeConfirmed: state.resumeConfirmed, drafts: draftCount, gmail });
  const done = steps.filter((step) => step.done).length;

  async function dismiss() {
    const previous = state;
    setState((current) => current && { ...current, dismissed: true });
    try {
      await setChecklistDismissed(true);
    } catch {
      setState(previous);
      toast.error("Couldn't hide the checklist. Try again.");
    }
  }

  return (
    <section aria-labelledby="checklist-title" className="rounded-xl border bg-card p-4 sm:p-5">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h2 id="checklist-title" className="font-semibold">Get started</h2>
          <p className="text-sm text-muted-foreground">{done} of {steps.length} done</p>
        </div>
        <Button size="icon-sm" variant="ghost" onClick={() => void dismiss()} aria-label="Hide the getting started checklist">
          <XIcon aria-hidden="true" />
        </Button>
      </div>
      <ol className="mt-3 grid gap-2 sm:grid-cols-3">
        {steps.map((step) => {
          const body = (
            <>
              {step.done
                ? <CheckCircle2Icon className="mt-0.5 size-4 shrink-0 text-emerald-600" aria-hidden="true" />
                : <CircleIcon className="mt-0.5 size-4 shrink-0 text-muted-foreground" aria-hidden="true" />}
              <span className="min-w-0">
                <span className={cn("block text-sm font-medium", step.done && "text-muted-foreground line-through")}>{step.title}</span>
                <span className="block text-xs text-muted-foreground">{step.detail}</span>
              </span>
              <span className="sr-only">{step.done ? "Done" : "Not done"}</span>
            </>
          );
          return (
            <li key={step.key}>
              {step.href && !step.done ? (
                <Link href={step.href} className="flex gap-2 rounded-lg border p-3 hover:bg-muted/50">{body}</Link>
              ) : (
                <div className="flex gap-2 rounded-lg border p-3">{body}</div>
              )}
            </li>
          );
        })}
      </ol>
    </section>
  );
}
