"use client";

import Link from "next/link";
import { useState } from "react";
import { ExternalLinkIcon, Loader2Icon, MailIcon, PaperclipIcon, SendIcon } from "lucide-react";

import { CompanyLogo } from "@/components/app/company-logo";
import { AiChoice, StyleOptions } from "@/components/outreach/style-picker";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import type { OutreachOptions } from "@/lib/career-api";
import {
  attachCv, cancelSend, closeDraft, confidenceText, cvProblem, failureText, followUpDue, fullText, livePreview, mailtoLink, markBounced,
  markDraftSent, markReplied, progressText, removeDraft, retryDraft, rewriteDraft, rewriteLabel, saveDraftText, setRecipient,
  SOURCE_TEXT, statusLabel, STYLE_COPY, wordCount, writeFollowUp,
  type CvFile, type EmailStyleId, type GmailState, type OutreachDraft, type StyleInfo,
} from "@/lib/outreach-api";
import { cn } from "@/lib/utils";

/** The candidate's Gmail, and the CV that goes with emails sent from it, as the card needs them; null while unknown. */
export type Sender = { gmail: GmailState; from: string | null; cv: CvFile | null; send: (ids: string[]) => Promise<boolean> };

const TONES: Record<ReturnType<typeof statusLabel>["tone"], string> = {
  ready: "border-pumpkin bg-pumpkin/15 text-foreground",
  attention: "border-amber bg-amber/25 text-foreground",
  failed: "border-destructive/40 bg-destructive/10 text-destructive",
  progress: "border-salmon bg-salmon/20 text-foreground",
  done: "border-border bg-muted/40 text-muted-foreground",
};

export type Run = (action: () => Promise<OutreachDraft | void>, done?: string) => Promise<boolean>;

/** One styled email: its progress while Lumio works, then the address, the text and what can be done with it. */
export function EmailDraftCard({ draft, live, styles, options, pending, run, sender, onOpen }: {
  draft: OutreachDraft; live: string | undefined; styles: StyleInfo[]; options: OutreachOptions | null; pending: boolean; run: Run;
  sender: Sender | null; onOpen: (id: string) => void;
}) {
  const status = statusLabel(draft);
  const editable = draft.status === "READY" || draft.status === "NEEDS_USER";
  const sending = draft.status === "SENDING";
  const inProgress = draft.group === "IN_PROGRESS" && !sending;
  const finished = draft.group === "SENT" || draft.group === "CLOSED";
  const style = draft.style && !draft.followUpTo ? STYLE_COPY[draft.style] : null;
  const sentLine = draft.sentAt
    ? `${draft.sentVia === "GMAIL" ? "Sent from Gmail" : "Marked as sent"} ${new Date(draft.sentAt).toLocaleDateString()}`
    : null;

  return (
    <article className="rounded-xl border bg-card p-4 shadow-xs sm:p-5" aria-labelledby={`draft-${draft.id}`} aria-busy={inProgress}>
      <div className="flex gap-3 sm:gap-4">
        <CompanyLogo company={draft.company} />
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <h2 id={`draft-${draft.id}`} className="font-semibold leading-snug">{draft.jobTitle} <span className="font-normal text-muted-foreground">· {draft.company}</span></h2>
            <span className={cn("rounded-full border px-2 py-0.5 text-xs font-medium", TONES[status.tone])}>{status.text}</span>
          </div>
          <p className="text-xs text-muted-foreground">
            {[
              draft.followUpNumber ? `Follow-up ${draft.followUpNumber}` : style?.label,
              inProgress || !draft.content ? null : draft.generator === "AI" ? `Written with AI (${draft.aiModel})` : "Written from a template",
              sentLine,
              draft.cvFilename ? `CV attached: ${draft.cvFilename}` : null,
              draft.bouncedAt ? `Marked as bounced ${new Date(draft.bouncedAt).toLocaleDateString()}` : null,
            ].filter(Boolean).join(" · ")}
          </p>
        </div>
      </div>

      <div className="mt-4 space-y-4">
        {inProgress ? <Progress draft={draft} live={live} /> : null}
        {sending ? (
          <p className="flex items-center gap-2 text-sm" role="status">
            <Loader2Icon aria-hidden="true" className="size-4 animate-spin text-muted-foreground motion-reduce:animate-none" />
            {progressText(draft)}
          </p>
        ) : null}
        {draft.status === "FAILED" ? (
          <div className="space-y-3">
            <p className="text-sm">{failureText(draft.errorCode)}</p>
            <div className="flex flex-wrap gap-2">
              <Button size="sm" disabled={pending} onClick={() => void run(() => retryDraft(draft.id), "Trying again.")}>Try again</Button>
              <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => closeDraft(draft.id))}>Close</Button>
            </div>
          </div>
        ) : null}
        {draft.notice && !inProgress ? <p role="status" className="text-sm text-warning">{draft.notice}</p> : null}
        {editable || sending || finished ? <Contact draft={draft} editable={editable} pending={pending} run={run} /> : null}
        {editable ? (
          <Editor key={`${draft.id}:${draft.updatedAt}`} draft={draft} live={live} styles={styles} options={options} pending={pending}
            run={run} sender={sender} />
        ) : null}
        {(sending || finished) && draft.content ? <ReadOnly draft={draft} open={sending} /> : null}
        {sending ? <p className="text-xs text-muted-foreground">{draft.attachCv ? "Your CV goes with it." : "Goes without your CV."}</p> : null}
        {draft.group === "SENT" && !draft.followUpTo ? <FollowUp draft={draft} pending={pending} run={run} onOpen={onOpen} /> : null}
        {sending ? (
          <div className="flex flex-wrap items-center justify-end gap-2">
            <p className="mr-auto text-xs text-muted-foreground">You can cancel until it goes out.</p>
            <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(() => cancelSend(draft.id), "Sending cancelled.")}>Cancel sending</Button>
          </div>
        ) : null}
        {!editable && !inProgress && !sending ? (
          <div className="flex flex-wrap items-center justify-end gap-2">
            {draft.group === "SENT" && draft.recipient && !draft.bouncedAt ? <Bounce draft={draft} pending={pending} run={run} /> : null}
            {draft.followUpTo && draft.status === "SENT" ? (
              <p className="text-xs text-muted-foreground">Kept with the first email. Remove that one to remove both.</p>
            ) : (
              <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => removeDraft(draft.id), "Removed.")}>Remove</Button>
            )}
          </div>
        ) : null}
        {inProgress ? (
          <div className="flex justify-end">
            <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => removeDraft(draft.id), "Removed. The credit is back.")}>Stop and remove</Button>
          </div>
        ) : null}
      </div>
    </article>
  );
}

function Progress({ draft, live }: { draft: OutreachDraft; live: string | undefined }) {
  // A template's text is stored before the address search ends; a model's text arrives as it is written.
  const preview = live ? livePreview(live) : { subject: draft.subject, body: draft.content };
  return (
    <div className="space-y-3">
      <p className="flex items-center gap-2 text-sm" role="status">
        <Loader2Icon aria-hidden="true" className="size-4 animate-spin text-muted-foreground motion-reduce:animate-none" />
        {progressText(draft)}
      </p>
      {preview.subject || preview.body ? (
        <div className="rounded-lg border bg-muted/30 p-3 text-sm">
          {preview.subject ? <p className="font-medium">{preview.subject}</p> : null}
          <p className="mt-2 whitespace-pre-wrap text-muted-foreground">{preview.body}</p>
          <p className="mt-2 text-xs text-muted-foreground">
            {live ? "Pentalamp checks this against your details when it's done." : "You can edit this as soon as the address search ends."}
          </p>
        </div>
      ) : (
        <div className="space-y-2" aria-hidden="true">
          <Skeleton className="h-4 w-2/3" />
          <Skeleton className="h-4 w-full" />
          <Skeleton className="h-4 w-5/6" />
        </div>
      )}
    </div>
  );
}

function Contact({ draft, editable, pending, run }: { draft: OutreachDraft; editable: boolean; pending: boolean; run: Run }) {
  const [changing, setChanging] = useState(false);
  const [address, setAddress] = useState("");
  const [name, setName] = useState("");
  const recipient = draft.recipient;
  const charged = draft.readyAt !== null;

  async function save() {
    const ok = await run(() => setRecipient(draft.id, address, name), "Address saved.");
    if (ok) { setChanging(false); setAddress(""); setName(""); }
  }

  const form = (
    <form className="grid gap-2 sm:grid-cols-[1fr_1fr_auto] sm:items-end" onSubmit={(event) => { event.preventDefault(); void save(); }}>
      <label className="grid gap-1 text-sm">Email address
        <Input type="email" required maxLength={254} autoComplete="off" value={address} onChange={(e) => setAddress(e.target.value)} />
      </label>
      <label className="grid gap-1 text-sm">Their name <span className="sr-only">(optional)</span>
        <Input maxLength={160} autoComplete="off" placeholder="Optional" value={name} onChange={(e) => setName(e.target.value)} />
      </label>
      <Button type="submit" size="sm" disabled={pending || !address.trim()}>{charged ? "Save address" : "Save and finish (1 credit)"}</Button>
    </form>
  );

  if (!recipient) {
    if (!editable) return null;
    return (
      <section className="space-y-2 rounded-lg border border-dashed p-3" aria-label="Who this email goes to">
        <p className="text-sm font-medium">Add who this email goes to</p>
        <p className="text-xs text-muted-foreground">
          Use an address the employer published or gave you. Pentalamp checks it can receive mail and that the person hasn&apos;t asked not to be contacted.
          {charged ? "" : " Adding it makes this email ready and spends 1 credit."}
        </p>
        {form}
      </section>
    );
  }

  const confidence = confidenceText(recipient.confidence);
  return (
    <section className="space-y-2 rounded-lg bg-muted/40 p-3 text-sm" aria-label="Who this email goes to">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="flex items-center gap-1.5 font-medium break-all"><MailIcon aria-hidden="true" className="size-3.5 shrink-0" />{recipient.email}</p>
          {recipient.name || recipient.role ? <p className="text-muted-foreground">{[recipient.name, recipient.role].filter(Boolean).join(" · ")}</p> : null}
          <p className="text-xs text-muted-foreground">
            {SOURCE_TEXT[recipient.source]}
            {recipient.sourceUrl ? <> · <a className="inline-flex items-center gap-0.5 underline underline-offset-2" href={recipient.sourceUrl} target="_blank" rel="noopener noreferrer">where it was published<ExternalLinkIcon aria-hidden="true" className="size-3" /></a></> : null}
            {confidence ? ` · ${confidence}` : ""}
          </p>
        </div>
        {editable && !changing && !draft.followUpTo ? <Button size="xs" variant="outline" onClick={() => setChanging(true)}>Change address</Button> : null}
      </div>
      {changing ? (
        <div className="space-y-2 pt-1">
          {form}
          <Button size="xs" variant="ghost" onClick={() => setChanging(false)}>Cancel</Button>
        </div>
      ) : null}
    </section>
  );
}

function Editor({ draft, live, styles, options, pending, run, sender }: {
  draft: OutreachDraft; live: string | undefined; styles: StyleInfo[]; options: OutreachOptions | null; pending: boolean; run: Run;
  sender: Sender | null;
}) {
  const [subject, setSubject] = useState(draft.subject ?? "");
  const [content, setContent] = useState(draft.content);
  const [copied, setCopied] = useState("");
  const [rewriting, setRewriting] = useState(false);
  const [confirmSend, setConfirmSend] = useState(false);
  const [sendBusy, setSendBusy] = useState(false);
  const [style, setStyle] = useState<EmailStyleId | null>(draft.style);
  const [useAi, setUseAi] = useState(false);
  const [consent, setConsent] = useState(false);
  const followUp = Boolean(draft.followUpTo);
  const range = followUp ? undefined : styles.find((entry) => entry.id === draft.style);
  const words = wordCount(content);
  const changed = content !== draft.content || subject !== (draft.subject ?? "");
  const ready = draft.status === "READY";
  const mailto = ready && !changed ? mailtoLink(draft) : null;
  const canSend = ready && draft.recipient !== null && sender?.gmail === "CONNECTED";
  const cv = sender?.cv ?? null;
  const cvInTheWay = cvProblem(draft, cv);

  async function send() {
    if (!sender) return;
    setSendBusy(true);
    const ok = await sender.send([draft.id]);
    setSendBusy(false);
    if (ok) setConfirmSend(false);
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(`Subject: ${subject}\n\n${fullText(draft, content)}`);
      setCopied("Copied with Pentalamp's footer.");
    } catch {
      setCopied("Select the text and copy it.");
    }
  }

  async function rewrite() {
    const ok = await run(() => rewriteDraft(draft.id, style, useAi && options?.available === true, consent), "Rewritten.");
    if (ok) setRewriting(false);
  }

  return (
    <div className="space-y-3">
      <label className="grid gap-1 text-sm">Subject
        <Input maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} />
      </label>
      <label className="grid gap-1 text-sm">Email
        <Textarea rows={12} maxLength={8000} value={content} onChange={(e) => setContent(e.target.value)} />
      </label>
      <p className={cn("text-xs", range && (words < range.minWords || words > range.maxWords) ? "text-warning" : "text-muted-foreground")}>
        {words} words{range ? ` · ${STYLE_COPY[range.id].label} aims for ${range.minWords}–${range.maxWords}` : ""}
      </p>
      {draft.footer ? (
        <div className="rounded-lg border border-dashed p-3 text-xs text-muted-foreground">
          <p className="font-medium text-foreground">Added below your email</p>
          <p className="mt-1">{draft.footer}</p>
        </div>
      ) : null}
      {sender && sender.gmail !== "OFF" ? (
        <div className="space-y-1 rounded-lg border p-3 text-sm">
          <label className="flex items-start gap-2">
            <input type="checkbox" className="mt-1" checked={Boolean(draft.attachCv)} disabled={pending || changed} aria-describedby={`cv-${draft.id}`}
              onChange={(e) => void run(() => attachCv(draft.id, e.target.checked))} />
            <span className="min-w-0">
              <span className="flex items-center gap-1.5 font-medium"><PaperclipIcon aria-hidden="true" className="size-3.5 shrink-0" />Attach my CV</span>
              {cv ? <span className="block text-muted-foreground break-all">{cv.filename}</span> : null}
            </span>
          </label>
          <p id={`cv-${draft.id}`} className={cn("text-xs", cvInTheWay ? "text-warning" : "text-muted-foreground")}>
            {cvInTheWay ? <>{cvInTheWay} <Link className="underline underline-offset-2" href="/resume">Go to your CV</Link></>
              : followUp ? "Your first email is the place for your CV; add it here only if it's needed again."
                : draft.attachCv ? "Attached when Pentalamp sends this from Gmail. If you copy it or use your mail app, attach the file yourself."
                  : "This email goes out without your CV."}
          </p>
        </div>
      ) : null}
      <div className="flex flex-wrap items-center gap-2">
        {canSend ? (
          <Button size="sm" disabled={pending || changed || confirmSend || cvInTheWay !== null} onClick={() => setConfirmSend(true)}>
            <SendIcon aria-hidden="true" />Send from Gmail
          </Button>
        ) : null}
        <Button size="sm" variant="outline" disabled={pending || !changed || !content.trim()}
          onClick={() => void run(() => saveDraftText(draft.id, content, subject), "Edits saved.")}>Save edits</Button>
        <Button size="sm" variant="outline" onClick={() => void copy()}>Copy</Button>
        {mailto ? <Button size="sm" variant={canSend ? "outline" : "default"} asChild><a href={mailto}>Open in mail app</a></Button> : null}
        {ready && draft.recipient ? (
          <Button size="sm" variant="outline" disabled={pending || changed} onClick={() => void run(() => markDraftSent(draft.id), followUp ? "Marked as sent." : "Marked as sent, and tracked in Applications.")}>Mark as sent</Button>
        ) : null}
        {followUp ? null : (
          <Button size="sm" variant="ghost" disabled={pending} onClick={() => setRewriting((value) => !value)} aria-expanded={rewriting}>{rewriteLabel(draft)}</Button>
        )}
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => closeDraft(draft.id), "Closed.")}>Close</Button>
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => removeDraft(draft.id), "Removed.")}>Remove</Button>
        {copied ? <span role="status" className="text-xs text-muted-foreground">{copied}</span> : null}
      </div>
      {changed && ready ? <p className="text-xs text-muted-foreground">Save your edits before sending, opening the email in your mail app or marking it sent.</p> : null}
      {confirmSend && canSend && cvInTheWay === null && draft.recipient ? (
        <div className="space-y-2 rounded-lg border border-pumpkin bg-pumpkin/10 p-3 text-sm" role="group" aria-label="Confirm sending">
          <p>
            Send this email to <span className="font-medium break-all">{draft.recipient.email}</span>
            {sender?.from ? <> from <span className="font-medium break-all">{sender.from}</span></> : null}
            {draft.attachCv && cv ? <> with your CV, <span className="font-medium break-all">{cv.filename}</span></> : " without your CV"}?
          </p>
          <p className="text-xs text-muted-foreground">
            It goes out exactly as shown, with Pentalamp&apos;s footer, usually within a few minutes. You can cancel until then.
            {followUp ? "" : " Once it's sent, the job is tracked as applied in Applications."}
          </p>
          <div className="flex gap-2">
            <Button size="sm" disabled={sendBusy || pending} onClick={() => void send()}>{sendBusy ? "Adding…" : "Send"}</Button>
            <Button size="sm" variant="ghost" disabled={sendBusy} onClick={() => setConfirmSend(false)}>Don&apos;t send</Button>
          </div>
        </div>
      ) : null}
      {ready && draft.recipient && (sender?.gmail === "NOT_CONNECTED" || sender?.gmail === "RECONNECT") ? (
        <p className="text-xs text-muted-foreground">
          <Link className="underline underline-offset-2" href="/settings#inbox">
            {sender.gmail === "RECONNECT" ? "Reconnect Gmail" : "Connect Gmail"}
          </Link> to send from your own inbox.
        </p>
      ) : null}
      {rewriting ? (
        <div className="space-y-3 rounded-lg border p-3">
          <p className="text-sm font-medium">Rewrite this email</p>
          <p className="text-xs text-muted-foreground">Your edits are replaced. {draft.freeRewritesLeft > 0 ? `${draft.freeRewritesLeft} free ${draft.freeRewritesLeft === 1 ? "rewrite" : "rewrites"} left; after that each costs 1 credit.` : "This costs 1 credit."}</p>
          <StyleOptions value={style} onChange={setStyle} styles={styles} name={`rewrite-${draft.id}`} />
          <AiChoice options={options} useAi={useAi} consent={consent} onUseAi={setUseAi} onConsent={setConsent} />
          <div className="flex gap-2">
            <Button size="sm" disabled={pending || (useAi && !consent)} onClick={() => void rewrite()}>{pending ? "Writing…" : "Rewrite"}</Button>
            <Button size="sm" variant="ghost" onClick={() => setRewriting(false)}>Cancel</Button>
          </div>
          {pending && live ? (
            <p className="whitespace-pre-wrap rounded-lg bg-muted/30 p-3 text-sm text-muted-foreground" role="status">{livePreview(live).body}</p>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

function ReadOnly({ draft, open = false }: { draft: OutreachDraft; open?: boolean }) {
  return (
    <details className="rounded-lg border p-3 text-sm" open={open}>
      <summary className="cursor-pointer font-medium">{draft.subject ?? "Email"}</summary>
      <p className="mt-2 whitespace-pre-wrap text-muted-foreground">{draft.content}</p>
    </details>
  );
}

/**
 * What comes after a sent email: wait, write a follow-up, or say the employer answered. Lumio can't read the
 * candidate's mail, so it never claims to know whether there was an answer.
 */
function FollowUp({ draft, pending, run, onOpen }: { draft: OutreachDraft; pending: boolean; run: Run; onOpen: (id: string) => void }) {
  if (draft.bouncedAt) return null;
  const sent = draft.followUpsSent;
  const told = sent === 0 ? "" : `You've followed up ${sent === 1 ? "once" : `${sent} times`}. `;
  if (draft.repliedAt) {
    return (
      <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted/40 p-3 text-sm">
        <p className="min-w-0 flex-1">
          You said they answered. Move the job to its next stage in <Link className="underline underline-offset-2" href="/applications">Applications</Link>.
        </p>
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => markReplied(draft.id, false))}>They haven&apos;t answered</Button>
      </div>
    );
  }
  const due = followUpDue(draft);
  return (
    <div className={cn("flex flex-wrap items-center gap-2 rounded-lg border p-3 text-sm", due && "border-amber bg-amber/15")}>
      <p className="min-w-0 flex-1 basis-60">
        {told}
        {due ? "No answer yet? Write a short follow-up. You check it before anything is sent."
          : draft.followUpFrom ? `If they don't answer, you can follow up from ${new Date(draft.followUpFrom).toLocaleDateString()}.`
            : "Pentalamp can't see your inbox, so tell it when they answer."}
      </p>
      {due ? (
        <Button size="sm" disabled={pending} onClick={() => void run(async () => {
          const followUp = await writeFollowUp(draft.id);
          onOpen(followUp.id);
          return followUp;
        }, "Follow-up ready to check.")}>Write a follow-up</Button>
      ) : null}
      <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(() => markReplied(draft.id, true), "Marked as answered.")}>They answered</Button>
    </div>
  );
}

/** Reporting a bounce: the candidate's own sends to the address stop, and enough reports stop everyone's. */
function Bounce({ draft, pending, run }: { draft: OutreachDraft; pending: boolean; run: Run }) {
  const [confirming, setConfirming] = useState(false);
  if (!confirming) {
    return <Button size="sm" variant="ghost" disabled={pending} onClick={() => setConfirming(true)}>Mark as bounced</Button>;
  }
  return (
    <div className="basis-full space-y-2 rounded-lg border p-3 text-sm" role="group" aria-label="Mark as bounced">
      <p>Did this email come back undelivered? Pentalamp won&apos;t send to <span className="font-medium break-all">{draft.recipient?.email}</span> for you again.</p>
      <p className="text-xs text-muted-foreground">When more than one person reports the same address, Pentalamp stops all email to it.</p>
      <div className="flex gap-2">
        <Button size="sm" variant="destructive" disabled={pending}
          onClick={() => void run(() => markBounced(draft.id), "Marked as bounced.").then((ok) => { if (ok) setConfirming(false); })}>
          Mark as bounced
        </Button>
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => setConfirming(false)}>Cancel</Button>
      </div>
    </div>
  );
}
