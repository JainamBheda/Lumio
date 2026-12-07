"use client";

import Link from "next/link";
import { useState } from "react";
import { ExternalLinkIcon, Loader2Icon, MailIcon, SendIcon } from "lucide-react";

import { AiChoice, StyleOptions } from "@/components/outreach/style-picker";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import type { OutreachOptions } from "@/lib/career-api";
import { monogram } from "@/lib/matches-api";
import {
  cancelSend, closeDraft, confidenceText, failureText, fullText, livePreview, mailtoLink, markBounced, markDraftSent, progressText,
  removeDraft, retryDraft, rewriteDraft, rewriteLabel, saveDraftText, setRecipient, SOURCE_TEXT, statusLabel, STYLE_COPY, wordCount,
  type EmailStyleId, type GmailState, type OutreachDraft, type StyleInfo,
} from "@/lib/outreach-api";
import { cn } from "@/lib/utils";

/** The candidate's Gmail as the card needs it; null while unknown. */
export type Sender = { gmail: GmailState; from: string | null; send: (ids: string[]) => Promise<boolean> };

const TONES: Record<ReturnType<typeof statusLabel>["tone"], string> = {
  ready: "border-emerald-500/40 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300",
  attention: "border-amber-500/40 bg-amber-500/10 text-amber-700 dark:text-amber-300",
  failed: "border-rose-500/40 bg-rose-500/10 text-rose-700 dark:text-rose-300",
  progress: "border-sky-500/40 bg-sky-500/10 text-sky-700 dark:text-sky-300",
  done: "border-border bg-muted/40 text-muted-foreground",
};

export type Run = (action: () => Promise<OutreachDraft | void>, done?: string) => Promise<boolean>;

/** One styled email: its progress while Lumio works, then the address, the text and what can be done with it. */
export function EmailDraftCard({ draft, live, styles, options, pending, run, sender }: {
  draft: OutreachDraft; live: string | undefined; styles: StyleInfo[]; options: OutreachOptions | null; pending: boolean; run: Run;
  sender: Sender | null;
}) {
  const status = statusLabel(draft);
  const editable = draft.status === "READY" || draft.status === "NEEDS_USER";
  const sending = draft.status === "SENDING";
  const inProgress = draft.group === "IN_PROGRESS" && !sending;
  const finished = draft.group === "SENT" || draft.group === "CLOSED";
  const style = draft.style ? STYLE_COPY[draft.style] : null;
  const sentLine = draft.sentAt
    ? `${draft.sentVia === "GMAIL" ? "Sent from Gmail" : "Marked as sent"} ${new Date(draft.sentAt).toLocaleDateString()}`
    : null;

  return (
    <article className="rounded-xl border bg-card p-4 shadow-xs sm:p-5" aria-labelledby={`draft-${draft.id}`} aria-busy={inProgress}>
      <div className="flex gap-3 sm:gap-4">
        <div className="flex size-11 shrink-0 items-center justify-center rounded-lg bg-brand/10 text-sm font-semibold text-brand" aria-hidden="true">
          {monogram(draft.company)}
        </div>
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <h2 id={`draft-${draft.id}`} className="font-semibold leading-snug">{draft.jobTitle} <span className="font-normal text-muted-foreground">· {draft.company}</span></h2>
            <span className={cn("rounded-full border px-2 py-0.5 text-xs font-medium", TONES[status.tone])}>{status.text}</span>
          </div>
          <p className="text-xs text-muted-foreground">
            {[
              style?.label,
              inProgress || !draft.content ? null : draft.generator === "AI" ? `Written with AI (${draft.aiModel})` : "Written from a template",
              sentLine,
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
        {draft.notice && !inProgress ? <p role="status" className="text-sm text-amber-700 dark:text-amber-300">{draft.notice}</p> : null}
        {editable || sending || finished ? <Contact draft={draft} editable={editable} pending={pending} run={run} /> : null}
        {editable ? (
          <Editor key={`${draft.id}:${draft.updatedAt}`} draft={draft} live={live} styles={styles} options={options} pending={pending}
            run={run} sender={sender} />
        ) : null}
        {(sending || finished) && draft.content ? <ReadOnly draft={draft} open={sending} /> : null}
        {sending ? (
          <div className="flex flex-wrap items-center justify-end gap-2">
            <p className="mr-auto text-xs text-muted-foreground">You can cancel until it goes out.</p>
            <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(() => cancelSend(draft.id), "Sending cancelled.")}>Cancel sending</Button>
          </div>
        ) : null}
        {!editable && !inProgress && !sending ? (
          <div className="flex flex-wrap items-center justify-end gap-2">
            {draft.group === "SENT" && draft.recipient && !draft.bouncedAt ? <Bounce draft={draft} pending={pending} run={run} /> : null}
            <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => removeDraft(draft.id), "Removed.")}>Remove</Button>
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
  const preview = live ? livePreview(live) : null;
  return (
    <div className="space-y-3">
      <p className="flex items-center gap-2 text-sm" role="status">
        <Loader2Icon aria-hidden="true" className="size-4 animate-spin text-muted-foreground motion-reduce:animate-none" />
        {progressText(draft)}
      </p>
      {preview && (preview.subject || preview.body) ? (
        <div className="rounded-lg border bg-muted/30 p-3 text-sm">
          {preview.subject ? <p className="font-medium">{preview.subject}</p> : null}
          <p className="mt-2 whitespace-pre-wrap text-muted-foreground">{preview.body}</p>
          <p className="mt-2 text-xs text-muted-foreground">Lumio checks this against your details when it&apos;s done.</p>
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
          Use an address the employer published or gave you. Lumio checks it can receive mail and that the person hasn&apos;t asked not to be contacted.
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
        {editable && !changing ? <Button size="xs" variant="outline" onClick={() => setChanging(true)}>Change address</Button> : null}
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
  const range = styles.find((entry) => entry.id === draft.style);
  const words = wordCount(content);
  const changed = content !== draft.content || subject !== (draft.subject ?? "");
  const ready = draft.status === "READY";
  const mailto = ready && !changed ? mailtoLink(draft) : null;
  const canSend = ready && draft.recipient !== null && sender?.gmail === "CONNECTED";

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
      setCopied("Copied with Lumio's footer.");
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
      <p className={cn("text-xs", range && (words < range.minWords || words > range.maxWords) ? "text-amber-700 dark:text-amber-300" : "text-muted-foreground")}>
        {words} words{range ? ` · ${STYLE_COPY[range.id].label} aims for ${range.minWords}–${range.maxWords}` : ""}
      </p>
      {draft.footer ? (
        <div className="rounded-lg border border-dashed p-3 text-xs text-muted-foreground">
          <p className="font-medium text-foreground">Added below your email</p>
          <p className="mt-1">{draft.footer}</p>
        </div>
      ) : null}
      <div className="flex flex-wrap items-center gap-2">
        {canSend ? (
          <Button size="sm" disabled={pending || changed || confirmSend} onClick={() => setConfirmSend(true)}>
            <SendIcon aria-hidden="true" />Send from Gmail
          </Button>
        ) : null}
        <Button size="sm" variant="outline" disabled={pending || !changed || !content.trim()}
          onClick={() => void run(() => saveDraftText(draft.id, content, subject), "Edits saved.")}>Save edits</Button>
        <Button size="sm" variant="outline" onClick={() => void copy()}>Copy</Button>
        {mailto ? <Button size="sm" variant={canSend ? "outline" : "default"} asChild><a href={mailto}>Open in mail app</a></Button> : null}
        {ready && draft.recipient ? (
          <Button size="sm" variant="outline" disabled={pending || changed} onClick={() => void run(() => markDraftSent(draft.id), "Marked as sent.")}>Mark as sent</Button>
        ) : null}
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => setRewriting((value) => !value)} aria-expanded={rewriting}>{rewriteLabel(draft)}</Button>
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => closeDraft(draft.id), "Closed.")}>Close</Button>
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => removeDraft(draft.id), "Removed.")}>Remove</Button>
        {copied ? <span role="status" className="text-xs text-muted-foreground">{copied}</span> : null}
      </div>
      {changed && ready ? <p className="text-xs text-muted-foreground">Save your edits before sending, opening the email in your mail app or marking it sent.</p> : null}
      {confirmSend && canSend && draft.recipient ? (
        <div className="space-y-2 rounded-lg border border-brand/40 bg-brand/5 p-3 text-sm" role="group" aria-label="Confirm sending">
          <p>
            Send this email to <span className="font-medium break-all">{draft.recipient.email}</span>
            {sender?.from ? <> from <span className="font-medium break-all">{sender.from}</span></> : null}?
          </p>
          <p className="text-xs text-muted-foreground">
            It goes out exactly as shown, with Lumio&apos;s footer, usually within a few minutes. You can cancel until then.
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

/** Reporting a bounce: the candidate's own sends to the address stop, and enough reports stop everyone's. */
function Bounce({ draft, pending, run }: { draft: OutreachDraft; pending: boolean; run: Run }) {
  const [confirming, setConfirming] = useState(false);
  if (!confirming) {
    return <Button size="sm" variant="ghost" disabled={pending} onClick={() => setConfirming(true)}>Mark as bounced</Button>;
  }
  return (
    <div className="basis-full space-y-2 rounded-lg border p-3 text-sm" role="group" aria-label="Mark as bounced">
      <p>Did this email come back undelivered? Lumio won&apos;t send to <span className="font-medium break-all">{draft.recipient?.email}</span> for you again.</p>
      <p className="text-xs text-muted-foreground">When more than one person reports the same address, Lumio stops all email to it.</p>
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
