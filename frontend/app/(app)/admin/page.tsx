"use client";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { adminMetrics, approveListing, createVerifiedContact, listingsNeedingReview, type AdminMetrics, type ReviewListing } from "@/lib/career-api";
import { JobSources } from "@/components/admin/job-sources";
import { SupplyDashboard } from "@/components/admin/supply-dashboard";
import { Moderation } from "@/components/admin/moderation";
import { ContactFinder } from "@/components/admin/contact-finder";
import { BoardSearch } from "@/components/admin/board-search";
import { OutreachOperations } from "@/components/admin/outreach-operations";
import { PageHeader } from "@/components/common/page-header";
import { LoadingPanel } from "@/components/common/loading-panel";
import { ErrorState } from "@/components/common/error-state";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";

const blankContact = { company: "", displayName: "", role: "", publicEmail: "", publicProfileUrl: "", sourceUrl: "", evidenceNote: "", confidence: "0.8", verified: false };

export default function AdminPage() {
  const [metrics, setMetrics] = useState<AdminMetrics | null>(null);
  const [loading, setLoading] = useState(true);
  const [pending, setPending] = useState("");
  const [error, setError] = useState("");
  const [contact, setContact] = useState(blankContact);
  const [contactMessage, setContactMessage] = useState("");
  const [review, setReview] = useState<ReviewListing[]>([]);
  const load = useCallback(async () => {
    setLoading(true);
    try { const [summary, waiting] = await Promise.all([adminMetrics(), listingsNeedingReview()]); setMetrics(summary); setReview(waiting); setError(""); }
    catch (e) { setError(e instanceof Error ? e.message : "Admin data is unavailable."); }
    finally { setLoading(false); }
  }, []);
  useEffect(() => { const timer = setTimeout(() => void load(), 0); return () => clearTimeout(timer); }, [load]);
  async function approve(id: string) { setPending(id); try { await approveListing(id); setReview(curr => curr.filter(item => item.id !== id)); setError(""); } catch (e) { setError(e instanceof Error ? e.message : "Listing could not be approved."); } finally { setPending(""); } }
  const refreshReview = useCallback(() => { listingsNeedingReview().then(setReview).catch(() => undefined); }, []);
  async function addContact(event: FormEvent<HTMLFormElement>) { event.preventDefault(); setPending("contact"); setContactMessage(""); try { await createVerifiedContact({ ...contact, confidence: Number(contact.confidence), publicEmail: contact.publicEmail || undefined, displayName: contact.displayName || undefined, role: contact.role || undefined, publicProfileUrl: contact.publicProfileUrl || undefined }); setContact(blankContact); setContactMessage("Verified contact provenance saved."); } catch (e) { setContactMessage(e instanceof Error ? e.message : "Contact could not be saved."); } finally { setPending(""); } }

  return <div className="space-y-6">
    <PageHeader eyebrow="Operations" title="Admin" description="Job supply, source health, moderation, verified contacts and beta metrics. Admin APIs require an allowlist entry." />
    {error ? <ErrorState title="Admin workspace unavailable" description={error} retry={<Button variant="outline" onClick={() => void load()}>Retry</Button>} /> : null}
    {loading ? <LoadingPanel /> : <>
      {metrics ? <section className="grid gap-4 sm:grid-cols-3 lg:grid-cols-5">{Object.entries({ Accounts: metrics.accounts, Jobs: metrics.jobs, Sources: metrics.sources, Applications: metrics.applications, Feedback: metrics.feedbackResponses, "Verified contacts": metrics.verifiedContactRecords, "AI calls": metrics.aiCalls, "AI input tokens": metrics.aiInputTokens, "AI output tokens": metrics.aiOutputTokens, "Estimated AI cost": metrics.aiEstimatedCost }).map(([label, value]) => <Card key={label}><CardHeader><CardDescription>{label}</CardDescription><CardTitle>{value}</CardTitle></CardHeader></Card>)}</section> : null}
      <SupplyDashboard />
      <JobSources onChanged={refreshReview} />
      <BoardSearch onChanged={refreshReview} />
      <Moderation />
      <OutreachOperations />
      <ContactFinder />
      <Card><CardHeader><CardTitle>Listings awaiting duplicate review</CardTitle><CardDescription>Hidden from candidates until you confirm each one is a separate opening.</CardDescription></CardHeader><CardContent className="space-y-3">{review.length === 0 ? <p className="text-sm text-muted-foreground">Nothing is waiting for review.</p> : review.map(item => <div key={item.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border p-3 text-sm"><div className="space-y-1"><p className="font-medium">{item.title} · {item.company}</p><p className="text-muted-foreground">{item.location || "Location not stated"}</p><a className="text-primary underline" href={item.sourceUrl} target="_blank" rel="noreferrer">Original listing</a></div><Button variant="outline" disabled={pending === item.id} onClick={() => void approve(item.id)}>Show to candidates</Button></div>)}</CardContent></Card>
      <Card><CardHeader><CardTitle>Record a public hiring contact</CardTitle><CardDescription>Enter only details supported by the linked public source. The verified checkbox is an explicit operator review attestation.</CardDescription></CardHeader><CardContent><form onSubmit={addContact} className="grid gap-3 sm:grid-cols-2">
        <Input required maxLength={200} aria-label="Company" placeholder="Company name" value={contact.company} onChange={e => setContact(v => ({ ...v, company: e.target.value }))} />
        <Input maxLength={160} aria-label="Public contact name" placeholder="Public contact name" value={contact.displayName} onChange={e => setContact(v => ({ ...v, displayName: e.target.value }))} />
        <Input maxLength={160} aria-label="Public role" placeholder="Public hiring role" value={contact.role} onChange={e => setContact(v => ({ ...v, role: e.target.value }))} />
        <Input type="email" maxLength={254} aria-label="Public email" placeholder="Public email (optional)" value={contact.publicEmail} onChange={e => setContact(v => ({ ...v, publicEmail: e.target.value }))} />
        <Input type="url" maxLength={2048} aria-label="Public profile URL" placeholder="Public profile URL (optional)" value={contact.publicProfileUrl} onChange={e => setContact(v => ({ ...v, publicProfileUrl: e.target.value }))} />
        <Input required type="url" maxLength={2048} aria-label="Evidence source URL" placeholder="Evidence source URL" value={contact.sourceUrl} onChange={e => setContact(v => ({ ...v, sourceUrl: e.target.value }))} />
        <Input required maxLength={500} aria-label="What the source shows" placeholder="What does the source show? (for example, listed as recruiter)" value={contact.evidenceNote} onChange={e => setContact(v => ({ ...v, evidenceNote: e.target.value }))} />
        <label className="grid gap-1 text-sm">Confidence (0–1)<Input type="number" min="0" max="1" step="0.01" value={contact.confidence} onChange={e => setContact(v => ({ ...v, confidence: e.target.value }))} /></label>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={contact.verified} onChange={e => setContact(v => ({ ...v, verified: e.target.checked }))} />I reviewed the linked source and verified these details.</label>
        <div className="flex items-center gap-3 sm:col-span-2"><Button type="submit" disabled={pending === "contact" || !contact.verified}>{pending === "contact" ? "Saving…" : "Save verified contact"}</Button>{contactMessage ? <p role="status" className="text-sm text-muted-foreground">{contactMessage}</p> : null}</div>
      </form></CardContent></Card>
    </>}
  </div>;
}
