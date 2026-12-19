"use client";

import { useState } from "react";

import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetFooter, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { cvSummary, type OutreachDraft, type SendQueue } from "@/lib/outreach-api";

/**
 * Confirms sending every ready email: who each goes to, whether the CV goes with it, which inbox sends them, and the
 * pace. Nothing is sent until the candidate presses the button.
 */
export function SendAllSheet({ open, onOpenChange, drafts, queue, onConfirm }: {
  open: boolean; onOpenChange: (open: boolean) => void; drafts: OutreachDraft[]; queue: SendQueue;
  onConfirm: (ids: string[]) => Promise<boolean>;
}) {
  const [busy, setBusy] = useState(false);
  const count = drafts.length;
  const left = Math.max(0, queue.dailyLimit - queue.sentToday - queue.queued);

  async function confirm() {
    setBusy(true);
    const ok = await onConfirm(drafts.map((draft) => draft.id));
    setBusy(false);
    if (ok) onOpenChange(false);
  }

  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent className="overflow-y-auto data-[side=right]:sm:max-w-md">
        <SheetHeader>
          <SheetTitle>Send {count} ready {count === 1 ? "email" : "emails"}?</SheetTitle>
          <SheetDescription>
            {queue.fromAddress ? <>From <span className="font-medium text-foreground">{queue.fromAddress}</span>. </> : null}
            Each goes out exactly as shown, with Pentalamp&apos;s footer.
          </SheetDescription>
        </SheetHeader>
        <div className="space-y-4 px-4 text-sm">
          <ul className="divide-y rounded-lg border" aria-label="Emails to send">
            {drafts.map((draft) => (
              <li key={draft.id} className="space-y-0.5 p-3">
                <p className="font-medium">{draft.jobTitle} <span className="font-normal text-muted-foreground">· {draft.company}</span></p>
                <p className="break-all text-muted-foreground">To {draft.recipient?.email}</p>
                <p className="text-xs text-muted-foreground">
                  {draft.followUpNumber ? `Follow-up ${draft.followUpNumber} · ` : ""}{draft.attachCv ? "With your CV" : "Without your CV"}
                </p>
              </li>
            ))}
          </ul>
          <p>{cvSummary(drafts, queue.cv)}</p>
          <p className="text-xs text-muted-foreground">
            Pentalamp sends them one at a time, a minute or two apart, and at most {queue.dailyLimit} in 24 hours
            {count > left ? `, so ${count - left} will wait until there's room` : ""}. You can cancel any email until it goes out.
          </p>
        </div>
        <SheetFooter className="flex-row justify-end">
          <Button variant="outline" onClick={() => onOpenChange(false)} disabled={busy}>Cancel</Button>
          <Button onClick={() => void confirm()} disabled={busy || count === 0}>
            {busy ? "Adding…" : `Send ${count} ${count === 1 ? "email" : "emails"}`}
          </Button>
        </SheetFooter>
      </SheetContent>
    </Sheet>
  );
}
