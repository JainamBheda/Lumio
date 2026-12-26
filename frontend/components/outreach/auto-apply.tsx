"use client";

import { MailIcon, SendIcon } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, useSyncExternalStore } from "react";

import { useCached } from "@/components/common/use-cached";
import { StylePicker, type StyleChoice } from "@/components/outreach/style-picker";
import { Button } from "@/components/ui/button";
import { getCsrfToken } from "@/lib/auth-api";
import { creditStore } from "@/lib/credits-api";
import {
  draftedEmail, emailOffer, getDraftedJobs, outreachHref, prepareDrafts, queueDrafts, type Batch,
} from "@/lib/outreach-api";
import { draftStore, queuedDraft } from "@/lib/outreach-store";

/** What Auto Apply needs to know about a listing, on a match card or on its own page. */
export type ApplyJob = { id: string; title: string; company: string; status: string; hasContact: boolean };

/**
 * Work done while the style is chosen, so drafting starts sooner: the search for a hiring address where none is known
 * yet, and the CSRF token. Drafting works without either.
 */
export function lookAhead(jobs: Pick<ApplyJob, "id" | "hasContact">[]) {
  const ids = jobs.filter((job) => !job.hasContact).map((job) => job.id);
  const ready: Promise<unknown> = ids.length > 0 ? prepareDrafts(ids) : getCsrfToken();
  ready.catch(() => undefined);
}

/** Puts the queued emails on Outreach at once, with what is known of them already. */
export function showQueued(batch: Batch, jobs: Pick<ApplyJob, "id" | "title" | "company">[], choice: StyleChoice) {
  draftStore.queued(batch.queued.flatMap(({ jobId, draftId }) => {
    const job = jobs.find((entry) => entry.id === jobId);
    return job ? [queuedDraft(draftId, job, choice.style)] : [];
  }));
}

/** Queues one listing's email and says where in Outreach it is written. An error is for the picker to show. */
export async function draftOne(job: Pick<ApplyJob, "id" | "title" | "company">, choice: StyleChoice): Promise<string> {
  const batch = await queueDrafts([job.id], choice.style, choice.useAi, choice.consent);
  void creditStore.refresh();
  showQueued(batch, [job], choice);
  return outreachHref(draftedEmail(batch, job.id));
}

/** What Auto Apply is about to do for one listing, shown above the styles. */
export function AutoApplyNote({ job }: { job: Pick<ApplyJob, "title" | "company" | "hasContact"> }) {
  return (
    <p>
      <span className="font-medium">{job.title}</span> at {job.company}.{" "}
      {job.hasContact ? "Pentalamp drafts your email to the hiring address the employer published and opens it in Outreach."
        : "No hiring address is known for this employer yet. Pentalamp looks for a published one while drafting; if there is none, the email waits in Outreach for an address you add, and the credit comes back."}
    </p>
  );
}

/** Auto Apply on a listing's own page: drafts the email and opens it in Outreach, or opens the one there already is. */
export function AutoApplyButton({ job }: { job: ApplyJob }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const credits = useSyncExternalStore(creditStore.subscribe, creditStore.getSnapshot, creditStore.getServerSnapshot);
  const drafted = useCached("drafted-jobs", getDraftedJobs, "");
  // Until the list is here, an email that already exists could be missed; without the list the server still refuses twice.
  const known = drafted.data !== null || drafted.error !== "";
  const offer = emailOffer(job, drafted.data?.find((entry) => entry.jobId === job.id));

  if (offer === null) return null;
  if (offer.kind === "OPEN") {
    return <Button asChild><Link href={outreachHref(offer.draftId)}><MailIcon aria-hidden="true" />Open email</Link></Button>;
  }
  return (
    <>
      <Button disabled={!known} onClick={() => { setOpen(true); lookAhead([job]); void creditStore.refresh(30_000); }}>
        <SendIcon aria-hidden="true" />Auto Apply
      </Button>
      <StylePicker open={open} onOpenChange={setOpen} count={1} available={credits.summary ? credits.summary.available : null}
        onConfirm={async (choice) => router.push(await draftOne(job, choice))} title="Auto Apply" confirmLabel="Auto Apply"
        note={<AutoApplyNote job={job} />} />
    </>
  );
}
