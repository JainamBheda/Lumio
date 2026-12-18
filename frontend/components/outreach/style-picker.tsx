"use client";

import { useEffect, useState } from "react";

import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetFooter, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Skeleton } from "@/components/ui/skeleton";
import { outreachOptions, type OutreachOptions } from "@/lib/career-api";
import { getStyles, STYLE_COPY, STYLE_ORDER, type EmailStyleId, type StyleInfo } from "@/lib/outreach-api";
import { cn } from "@/lib/utils";

export type StyleChoice = { style: EmailStyleId; useAi: boolean; consent: boolean };

/** The five styles as radio cards, with the word range the server enforces. */
export function StyleOptions({ value, onChange, styles, name }: {
  value: EmailStyleId | null; onChange: (style: EmailStyleId) => void; styles: StyleInfo[]; name: string;
}) {
  return (
    <fieldset className="grid gap-2">
      <legend className="sr-only">Email style</legend>
      {STYLE_ORDER.map((id) => {
        const copy = STYLE_COPY[id];
        const range = styles.find((style) => style.id === id);
        const checked = value === id;
        return (
          <label key={id} className={cn("cursor-pointer rounded-lg border p-3 transition-colors focus-within:ring-3 focus-within:ring-ring/50",
            checked ? "border-foreground bg-salmon/15" : "hover:bg-muted/50")}>
            <span className="flex items-start gap-3">
              <input type="radio" name={name} value={id} checked={checked} onChange={() => onChange(id)} className="mt-1 accent-primary" />
              <span className="grid gap-1">
                <span className="font-medium">{copy.label}
                  {range ? <span className="ml-2 text-xs font-normal text-muted-foreground">{range.minWords}–{range.maxWords} words</span> : null}
                </span>
                <span className="text-muted-foreground">{copy.summary}</span>
                <span className="whitespace-pre-line border-l-2 pl-2 text-xs italic text-muted-foreground">{copy.example}</span>
              </span>
            </span>
          </label>
        );
      })}
    </fieldset>
  );
}

/** "Write with AI" and the consent it needs, shown only when AI writing is switched on for Lumio. */
export function AiChoice({ options, useAi, consent, onUseAi, onConsent }: {
  options: OutreachOptions | null; useAi: boolean; consent: boolean; onUseAi: (on: boolean) => void; onConsent: (on: boolean) => void;
}) {
  if (!options?.available) {
    return <p className="text-xs text-muted-foreground">Emails are written from Pentalamp&apos;s templates using only your confirmed details. Nothing is shared outside Pentalamp.</p>;
  }
  return (
    <div className="space-y-2 rounded-lg border p-3">
      <label className="flex items-center gap-2"><input type="checkbox" checked={useAi} onChange={(e) => onUseAi(e.target.checked)} />
        Write with AI ({options.remaining} left this month)</label>
      {useAi ? (
        <label className="flex items-start gap-2 text-xs"><input type="checkbox" className="mt-0.5" checked={consent} onChange={(e) => onConsent(e.target.checked)} />
          <span>Send my name, degree, field, institution, graduation year, experience, employers, roles, confirmed skills, results, project names and each job&apos;s public details to {options.provider} to write these emails. The person you&apos;re writing to is never shared.</span>
        </label>
      ) : null}
      <p className="text-xs text-muted-foreground">Pentalamp checks every AI email against your confirmed details and uses a template instead if anything doesn&apos;t match.</p>
    </div>
  );
}

/**
 * Chooses how emails are written before drafting. Each email holds a credit while it is written and
 * spends it only when it is ready. `title`, `confirmLabel` and `note` let Auto Apply say what it does.
 */
export function StylePicker({ open, onOpenChange, count, available, onConfirm, title, confirmLabel, note }: {
  open: boolean; onOpenChange: (open: boolean) => void; count: number; available: number | null;
  onConfirm: (choice: StyleChoice) => Promise<void>; title?: string; confirmLabel?: string; note?: React.ReactNode;
}) {
  const [styles, setStyles] = useState<StyleInfo[] | null>(null);
  const [options, setOptions] = useState<OutreachOptions | null>(null);
  const [style, setStyle] = useState<EmailStyleId | null>(null);
  const [useAi, setUseAi] = useState(false);
  const [consent, setConsent] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!open) return;
    let live = true;
    Promise.all([getStyles(), outreachOptions().catch(() => null)])
      .then(([loaded, ai]) => {
        if (!live) return;
        setStyles(loaded.styles);
        setStyle((current) => current ?? loaded.chosen ?? "GAP_PROOF");
        setOptions(ai);
        setError("");
      })
      .catch((problem: unknown) => { if (live) setError(problem instanceof Error ? problem.message : "Couldn't load the styles."); });
    return () => { live = false; };
  }, [open]);

  async function confirm() {
    if (!style) return;
    setBusy(true);
    setError("");
    try {
      await onConfirm({ style, useAi: useAi && options?.available === true, consent });
      onOpenChange(false);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "The emails couldn't be queued.");
    } finally {
      setBusy(false);
    }
  }

  const short = available !== null && available < count;
  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent className="overflow-y-auto data-[side=right]:sm:max-w-md">
        <SheetHeader>
          <SheetTitle>{title ?? (count === 1 ? "How should your email read?" : "How should your emails read?")}</SheetTitle>
          <SheetDescription>Every style uses only what you confirmed from your CV. You can rewrite any email in another style later.</SheetDescription>
        </SheetHeader>
        <div className="space-y-4 px-4">
          {note ? <div className="rounded-lg border bg-muted/40 p-3 text-sm">{note}</div> : null}
          {styles ? <StyleOptions value={style} onChange={setStyle} styles={styles} name="batch-style" /> : (
            <div className="space-y-2" aria-busy="true" aria-label="Loading styles">
              {STYLE_ORDER.map((id) => <Skeleton key={id} className="h-24 w-full" />)}
            </div>
          )}
          <AiChoice options={options} useAi={useAi} consent={consent} onUseAi={setUseAi} onConsent={setConsent} />
          <p className="text-xs text-muted-foreground">
            Each email holds 1 credit while Pentalamp finds a published hiring address and writes it, and spends it only when the email is ready.
            If it can&apos;t be finished, the credit comes back. Nothing is sent until you review the email and click Send in Outreach.
            {short ? ` You have ${available} available, so ${count - (available ?? 0)} of these won't be queued.` : ""}
          </p>
          {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
        </div>
        <SheetFooter className="flex-row justify-end">
          <Button variant="outline" onClick={() => onOpenChange(false)} disabled={busy}>Cancel</Button>
          <Button onClick={() => void confirm()} disabled={busy || !style || !styles || (useAi && !consent)}>
            {busy ? "Queuing…" : confirmLabel ?? (count === 1 ? "Draft email" : `Draft ${count} emails`)}
          </Button>
        </SheetFooter>
      </SheetContent>
    </Sheet>
  );
}
