"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { CheckIcon, ChevronDownIcon, ChevronUpIcon, SendIcon } from "lucide-react";

import { Button } from "@/components/ui/button";
import { getGmail } from "@/lib/gmail-api";
import {
  checklistSteps, getChecklist, TOP_MATCHES, type Checklist, type ChecklistGmail, type ChecklistStep,
} from "@/lib/matches-api";
import { pageCache } from "@/lib/page-cache";
import { cn } from "@/lib/utils";

/**
 * The three steps to the first applications, at the top of Apply Jobs: add a CV, connect Gmail, apply to the best
 * matches with the free credits. One line with the step to do now; the rest unfold. It leaves once every step is done.
 * `applied` counts the jobs that already have an application email; `onApply` drafts the best matches' emails.
 */
export function OnboardingChecklist({ applied, appliedLoaded, applying, credits, onApply }: {
  applied: number; appliedLoaded: boolean; applying: boolean; credits: number | null; onApply: () => void;
}) {
  const [state, setState] = useState<Checklist | null>(() => pageCache.get<Checklist>("checklist"));
  const [gmail, setGmail] = useState<ChecklistGmail>(() => pageCache.get<ChecklistGmail>("checklist-gmail") ?? "OFF");
  const [open, setOpen] = useState(false);

  useEffect(() => {
    let live = true;
    pageCache.load("checklist", getChecklist).then((value) => { if (live) setState(value); }).catch(() => { /* The checklist is optional. */ });
    pageCache.load<ChecklistGmail>("checklist-gmail", async () => {
      const status = await getGmail();
      return !status.available ? "OFF" : status.connected ? "CONNECTED" : status.reconnect ? "RECONNECT" : "NOT_CONNECTED";
    }).then((value) => { if (live) setGmail(value); }).catch(() => { /* Shown as switched off. */ });
    return () => { live = false; };
  }, []);

  if (!state || !appliedLoaded) return null;
  const steps = checklistSteps({ resumeConfirmed: state.resumeConfirmed, applied, gmail });
  const done = steps.filter((step) => step.done).length;
  if (done === steps.length) return null;
  // The one step to do now. A step with nothing to open (Gmail not switched on) waits its turn in the full list.
  const next = steps.find((step) => !step.done && (step.href !== null || step.key === "apply"));

  return (
    <section aria-labelledby="checklist-title" className="dark ember-soft rounded-xl px-4 py-3">
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-3">
        <div className="min-w-0">
          <h2 id="checklist-title" className="text-sm font-semibold">{next ? `Next: ${next.title}` : "Get started"}</h2>
          <p className="text-xs text-muted-foreground">{done} of {steps.length} steps done</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {next ? <StepAction step={next} next cvReady={steps[0].done} applying={applying} credits={credits} onApply={onApply} /> : null}
          <Button size="sm" variant="ghost" onClick={() => setOpen((value) => !value)} aria-expanded={open}>
            {open ? "Hide steps" : "All steps"}{open ? <ChevronUpIcon aria-hidden="true" /> : <ChevronDownIcon aria-hidden="true" />}
          </Button>
        </div>
      </div>
      {open ? (
        <ol className="mt-3 grid gap-3 border-t pt-3 md:grid-cols-3">
          {steps.map((step) => (
            <li key={step.key} aria-current={step.key === next?.key ? "step" : undefined} className="flex gap-3">
              <StepMark step={step} />
              <div className="min-w-0 flex-1 space-y-2">
                <div>
                  <p className={cn("text-sm font-medium", step.done && "text-muted-foreground")}>{step.title}</p>
                  <p className="text-xs text-muted-foreground">{step.detail}</p>
                </div>
                {step.key === next?.key ? null
                  : <StepAction step={step} next={false} cvReady={steps[0].done} applying={applying} credits={credits} onApply={onApply} />}
              </div>
            </li>
          ))}
        </ol>
      ) : null}
    </section>
  );
}

/** A ticked box once the step is done, its number until then. */
function StepMark({ step }: { step: ChecklistStep }) {
  return (
    <span className={cn("flex size-6 shrink-0 items-center justify-center rounded-md border text-xs font-semibold",
      step.done ? "border-amber bg-amber text-background" : "border-border text-muted-foreground")}>
      {step.done ? <CheckIcon aria-hidden="true" className="size-4" strokeWidth={3} /> : <span aria-hidden="true">{step.number}</span>}
      <span className="sr-only">{step.done ? "Done" : "Not done"}</span>
    </span>
  );
}

function StepAction({ step, next, cvReady, applying, credits, onApply }: {
  step: ChecklistStep; next: boolean; cvReady: boolean; applying: boolean; credits: number | null; onApply: () => void;
}) {
  if (step.done) return null;
  if (step.key === "apply") {
    const noCredits = credits !== null && credits <= 0;
    return (
      <div className="space-y-1">
        <Button size="sm" variant={next ? "default" : "outline"} onClick={onApply} disabled={!cvReady || applying || noCredits}>
          <SendIcon aria-hidden="true" />{applying ? "Choosing matches…" : `Apply to top ${TOP_MATCHES}`}
        </Button>
        {!cvReady ? <p className="text-xs text-muted-foreground">Add your CV first.</p> : null}
        {cvReady && noCredits ? <p className="text-xs text-muted-foreground">No credits left.</p> : null}
      </div>
    );
  }
  if (!step.href) return null;
  return (
    <Button size="sm" variant={next ? "default" : "outline"} asChild>
      <Link href={step.href}>{step.key === "cv" ? "Add your CV" : step.title}</Link>
    </Button>
  );
}
