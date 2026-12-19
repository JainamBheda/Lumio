"use client";

import { useEffect, useRef, useState } from "react";
import { CheckIcon, CircleIcon, LightbulbIcon, PenLineIcon, SearchIcon, XIcon } from "lucide-react";

import { Button } from "@/components/ui/button";
import { livePreview, progressText, type OutreachDraft } from "@/lib/outreach-api";
import { groupText, nextTip, typedCount, WRITING_TIPS, writingSteps, type GroupProgress, type WritingStep } from "@/lib/writing-progress";
import { cn } from "@/lib/utils";

/** How much of a text to show while it types itself out; all of it at once for people who prefer less motion. */
function useTyped(text: string): number {
  const [shown, setShown] = useState(0);
  const count = useRef(0);
  const total = text.length;
  useEffect(() => {
    const still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    let last = performance.now();
    let frame = requestAnimationFrame(function type(now) {
      count.current = still ? total : typedCount(count.current, total, now - last);
      last = now;
      setShown(count.current);
      if (count.current < total) frame = requestAnimationFrame(type);
    });
    return () => cancelAnimationFrame(frame);
  }, [total]);
  return Math.min(shown, total);
}

/**
 * A text being typed. What hasn't appeared yet is laid out but see-through, so nothing below it moves, and screen
 * readers get the whole text.
 */
export function TypedText({ text, className }: { text: string; className?: string }) {
  const shown = useTyped(text);
  return (
    <p className={cn("whitespace-pre-wrap", className)}>
      {text.slice(0, shown)}
      <span aria-hidden="true" className="relative">
        <span className="animate-caret absolute top-[0.1em] left-px h-[1.1em] w-0.5 rounded-full bg-pumpkin" />
      </span>
      <span className="opacity-0">{text.slice(shown)}</span>
    </p>
  );
}

/** Lines writing themselves, for when there is no text to show yet. */
export function WritingLines() {
  return (
    <div className="space-y-2.5 rounded-lg border bg-muted/30 p-3" aria-hidden="true">
      {["w-2/5", "w-full", "w-11/12", "w-3/4"].map((width, line) => (
        <div key={width} className={cn("animate-writing-line h-2.5 rounded-full", width, line === 0 ? "bg-pumpkin/50" : "bg-foreground/15")}
          style={{ animationDelay: `${line * 220}ms` }} />
      ))}
    </div>
  );
}

const ICONS = { write: PenLineIcon, address: SearchIcon };

function Step({ step }: { step: WritingStep }) {
  const Icon = step.state === "done" ? CheckIcon : step.state === "active" ? ICONS[step.key] : CircleIcon;
  return (
    <li className={cn("flex items-center gap-2", step.state !== "active" && "text-muted-foreground")}>
      <span aria-hidden="true" className={cn("grid size-5 shrink-0 place-items-center rounded-full border",
        step.state === "done" && "border-transparent bg-amber/40 text-foreground", step.state === "active" && "border-pumpkin bg-pumpkin/15")}>
        <Icon className={cn("size-3", step.state === "done" && "animate-pop", step.state === "active" && "animate-pen",
          step.state === "waiting" && "size-1.5 fill-current")} />
      </span>
      <span className={cn("min-w-0", step.state === "active" && "font-medium")}>{step.label}</span>
      <span className="sr-only">{step.state === "done" ? "(done)" : step.state === "active" ? "(in progress)" : "(next)"}</span>
    </li>
  );
}

/** Something useful to read during a longer wait, such as an employer's site being read for the first time. */
function WaitingTip({ start }: { start: number }) {
  const [tip, setTip] = useState<number | null>(null);
  useEffect(() => {
    const timer = setTimeout(() => setTip(start % WRITING_TIPS.length), 2500);
    return () => clearTimeout(timer);
  }, [start]);
  if (tip === null) return null;
  return (
    <div className="flex animate-in items-center gap-2 rounded-lg bg-amber/15 p-3 text-sm fade-in motion-reduce:animate-none">
      <LightbulbIcon aria-hidden="true" className="size-4 shrink-0" />
      <p key={tip} className="min-w-0 flex-1 animate-in fade-in slide-in-from-right-2 motion-reduce:animate-none">{WRITING_TIPS[tip]}</p>
      <Button size="xs" variant="ghost" onClick={() => setTip(nextTip(tip))}>Next tip</Button>
    </div>
  );
}

/** An email on its way: what is done, what is happening now, and its text as it is written. */
export function WritingProgress({ draft, live, tips }: { draft: OutreachDraft; live: string | undefined; tips: boolean }) {
  // A template's text is stored before the address search ends; a model's text arrives as it is written.
  const preview = live ? livePreview(live) : { subject: draft.subject, body: draft.content };
  return (
    <div className="space-y-3">
      <p role="status" className="sr-only">{progressText(draft)}</p>
      <ul className="space-y-1.5 text-sm">
        {writingSteps(draft, live).map((step) => <Step key={step.key} step={step} />)}
      </ul>
      {preview.subject || preview.body ? (
        <div className="rounded-lg border bg-muted/30 p-3 text-sm">
          {preview.subject ? <p className="font-medium">{preview.subject}</p> : null}
          <TypedText text={preview.body} className="mt-2 text-muted-foreground" />
          <p className="mt-2 text-xs text-muted-foreground">
            {live ? "Pentalamp checks this against your details when it's done." : "You can edit this as soon as the address search ends."}
          </p>
        </div>
      ) : <WritingLines />}
      {tips ? <WaitingTip start={draft.company.length} /> : null}
    </div>
  );
}

/** How far a group of emails has come. */
export function GroupStatus({ progress, onRead, onDismiss }: { progress: GroupProgress; onRead: () => void; onDismiss: () => void }) {
  const finished = progress.done === progress.total;
  return (
    <section className="space-y-2 rounded-xl border bg-card p-4 text-sm shadow-xs" aria-label="Emails being written">
      <div className="flex items-center gap-2">
        <span aria-hidden="true" className={cn("grid size-6 shrink-0 place-items-center rounded-full",
          finished ? "bg-amber/40" : "border border-pumpkin bg-pumpkin/15")}>
          {finished ? <CheckIcon className="animate-pop size-3.5" /> : <PenLineIcon className="animate-pen size-3.5" />}
        </span>
        <p role="status" className="min-w-0 flex-1 font-medium">{groupText(progress)}</p>
        {finished ? (
          <>
            <Button size="sm" variant="outline" onClick={onRead}>{progress.done > progress.needYou ? "Read them" : "Show them"}</Button>
            <Button size="icon-sm" variant="ghost" aria-label="Dismiss" onClick={onDismiss}><XIcon aria-hidden="true" /></Button>
          </>
        ) : null}
      </div>
      <div role="progressbar" aria-label="Emails finished" aria-valuemin={0} aria-valuemax={progress.total} aria-valuenow={progress.done}
        className="h-1.5 overflow-hidden rounded-full bg-muted">
        <div className="h-full rounded-full bg-pumpkin transition-[width] duration-500 motion-reduce:transition-none" style={{ width: `${progress.percent}%` }} />
      </div>
      {progress.current ? <p className="truncate text-xs text-muted-foreground">Now: {progress.current}</p> : null}
    </section>
  );
}
