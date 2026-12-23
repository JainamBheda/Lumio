"use client";

import { useEffect, useState } from "react";

import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Sheet, SheetContent, SheetDescription, SheetFooter, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Skeleton } from "@/components/ui/skeleton";
import { getResumeSuggestions, type ResumeSuggestion, type ReviewData } from "@/lib/resume-extraction-api";
import { suggestionPlace } from "@/lib/resume-workspace";

/** Wording fixes to accept one by one. Mounted each time it is opened, so it always reads the saved details. */
export function ResumeEnhanceSheet({ review, busy, onApply, onClose }: {
  review: ReviewData; busy: boolean; onApply: (accepted: ResumeSuggestion[]) => Promise<string | null>; onClose: () => void;
}) {
  const [found, setFound] = useState<ResumeSuggestion[] | null>(null);
  const [skipped, setSkipped] = useState<ReadonlySet<number>>(new Set());
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    getResumeSuggestions()
      .then((list) => { if (active) { setFound(list); setError(""); } })
      .catch((problem: unknown) => { if (active) setError(problem instanceof Error ? problem.message : "Suggestions are unavailable."); });
    return () => { active = false; };
  }, [attempt]);

  const accepted = found?.filter((_, index) => !skipped.has(index)) ?? [];
  async function apply() {
    setError("");
    const message = await onApply(accepted);
    if (message) setError(message);
  }

  return (
    <Sheet open onOpenChange={(open) => { if (!open && !busy) onClose(); }}>
      <SheetContent className="gap-0 data-[side=right]:w-full data-[side=right]:sm:max-w-xl">
        <SheetHeader className="border-b pr-12">
          <SheetTitle>Enhance your resume</SheetTitle>
          <SheetDescription>
            Small wording fixes from fixed rules, not AI. Nothing is added that you didn’t write, and your uploaded file stays as it is.
          </SheetDescription>
        </SheetHeader>
        <div className="min-h-0 flex-1 space-y-3 overflow-y-auto p-4">
          {error ? <p role="alert" className="text-destructive">{error}</p> : null}
          {found === null ? (
            error ? <Button variant="outline" size="sm" onClick={() => setAttempt(attempt + 1)}>Try again</Button>
              : <div className="space-y-3" role="status" aria-label="Reading your resume"><Skeleton className="h-24" /><Skeleton className="h-24" /></div>
          ) : found.length === 0 ? (
            <div className="py-10 text-center">
              <p className="font-medium">No wording fixes needed</p>
              <p className="mt-1 text-muted-foreground">Resume readiness, further down the page, lists what only you can add, such as results.</p>
            </div>
          ) : (
            <ul className="space-y-3">
              {found.map((suggestion, index) => (
                <li key={index}>
                  <label className="flex gap-3 rounded-lg border p-3">
                    <Checkbox className="mt-0.5" checked={!skipped.has(index)} disabled={busy}
                      onCheckedChange={(checked) => setSkipped((all) => {
                        const next = new Set(all);
                        if (checked === true) next.delete(index); else next.add(index);
                        return next;
                      })} />
                    <span className="min-w-0 flex-1 space-y-1.5 break-words">
                      <span className="block text-xs font-medium text-muted-foreground">{suggestionPlace(review, suggestion)}</span>
                      <del className="block text-muted-foreground">{suggestion.before}</del>
                      {suggestion.after ? <ins className="block font-medium no-underline">{suggestion.after}</ins> : <span className="block font-medium">Remove it</span>}
                      <span className="block text-xs text-muted-foreground">{suggestion.reasons.join(" · ")}</span>
                    </span>
                  </label>
                </li>
              ))}
            </ul>
          )}
        </div>
        {found?.length ? (
          <SheetFooter className="border-t">
            <p className="text-xs text-muted-foreground">Read each one: accept it only if it is still true.</p>
            <Button disabled={busy || accepted.length === 0} onClick={() => void apply()}>
              {busy ? "Saving…" : accepted.length ? `Apply ${accepted.length} ${accepted.length === 1 ? "change" : "changes"}` : "Nothing selected"}
            </Button>
          </SheetFooter>
        ) : null}
      </SheetContent>
    </Sheet>
  );
}
