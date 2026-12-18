"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { CheckIcon, ChevronDownIcon, ChevronUpIcon, SendIcon } from "lucide-react";
import { toast } from "sonner";

import { Button } from "@/components/ui/button";
import { getGmail } from "@/lib/gmail-api";
import {
  checklistSteps, getChecklist, setChecklistDismissed, TOP_MATCHES, type Checklist, type ChecklistGmail, type ChecklistStep,
} from "@/lib/matches-api";
import { cn } from "@/lib/utils";

/**
 * The three steps to the first applications, at the top of Apply Jobs: add a CV, connect Gmail, apply to the best
 * matches with the free credits. It can be folded to one line (kept on the account) and leaves once every step is done.
 * `applied` counts the jobs that already have an application email; `onApply` drafts the best matches' emails.
 */
export function OnboardingChecklist({ applied, appliedLoaded, applying, credits, onApply }: {
  applied: number; appliedLoaded: boolean; applying: boolean; credits: number | null; onApply: () => void;
}) {
  const [state, setState] = useState<Checklist | null>(null);
  const [gmail, setGmail] = useState<ChecklistGmail>("OFF");

  useEffect(() => {
    let live = true;
    getChecklist().then((value) => { if (live) setState(value); }).catch(() => { /* The checklist is optional. */ });
    getGmail().then((status) => {
      if (!live) return;
      setGmail(!status.available ? "OFF" : status.connected ? "CONNECTED" : status.reconnect ? "RECONNECT" : "NOT_CONNECTED");
    }).catch(() => { /* Shown as switched off. */ });
    return () => { live = false; };
  }, []);

  if (!state || !appliedLoaded) return null;
  const steps = checklistSteps({ resumeConfirmed: state.resumeConfirmed, applied, gmail });
  const done = steps.filter((step) => step.done).length;
  if (done === steps.length) return null;
  // The one step to do now: it is the only one with a solid button.
  const next = steps.find((step) => !step.done)?.key;

  async function fold(folded: boolean) {
    const previous = state;
    setState((current) => current && { ...current, dismissed: folded });
    try {
      await setChecklistDismissed(folded);
    } catch {
      setState(previous);
      toast.error(folded ? "Couldn't fold the steps. Try again." : "Couldn't show the steps. Try again.");
    }
  }

  const progress = (
    <div className="flex items-center gap-3">
      <div className="h-1.5 w-24 overflow-hidden rounded-full bg-muted" aria-hidden="true">
        <div className="h-full rounded-full bg-(image:--flame) transition-[width]" style={{ width: `${(done / steps.length) * 100}%` }} />
      </div>
      <span className="text-sm text-muted-foreground">{done} of {steps.length} done</span>
    </div>
  );

  if (state.dismissed) {
    return (
      <section aria-label="Get started" className="dark ember-soft flex flex-wrap items-center justify-between gap-3 rounded-xl px-4 py-3">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="font-semibold">Get started</h2>
          {progress}
        </div>
        <Button size="sm" variant="ghost" onClick={() => void fold(false)} aria-expanded={false}>
          Show steps<ChevronDownIcon aria-hidden="true" />
        </Button>
      </section>
    );
  }

  return (
    <section aria-labelledby="checklist-title" className="dark ember-soft rounded-xl p-4 sm:p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="space-y-1">
          <h2 id="checklist-title" className="font-semibold">Get started</h2>
          {progress}
        </div>
        <Button size="sm" variant="ghost" onClick={() => void fold(true)} aria-expanded={true}>
          Fold<ChevronUpIcon aria-hidden="true" />
        </Button>
      </div>
      <ol className="mt-4 grid gap-3 md:grid-cols-3">
        {steps.map((step) => (
          <li key={step.key} aria-current={step.key === next ? "step" : undefined}
            className={cn("flex gap-3 rounded-lg border p-3", step.key === next ? "border-brand/60 bg-card" : "bg-card/50")}>
            <StepMark step={step} />
            <div className="min-w-0 flex-1 space-y-2">
              <div>
                <p className={cn("text-sm font-medium", step.done && "text-muted-foreground")}>
                  {step.number}. {step.title}
                  {step.key === "apply" ? (
                    <span className="ml-1.5 inline-block rounded-full border px-1.5 py-0.5 align-middle text-[11px] leading-none font-medium text-muted-foreground">
                      Free credits
                    </span>
                  ) : null}
                </p>
                <p className="text-xs text-muted-foreground">{step.detail}</p>
              </div>
              <StepAction step={step} next={step.key === next} cvReady={steps[0].done} applying={applying} credits={credits} onApply={onApply} />
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}

/** A ticked box once the step is done, its number until then. */
function StepMark({ step }: { step: ChecklistStep }) {
  return (
    <span className={cn("flex size-6 shrink-0 items-center justify-center rounded-md border text-xs font-semibold",
      step.done ? "border-success bg-success text-background" : "border-border text-muted-foreground")}>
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
