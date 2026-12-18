"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import { CircleAlertIcon, CircleCheckIcon, CircleMinusIcon, ExternalLinkIcon } from "lucide-react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import {
  BADGE_TEXT, clearCompanyDomain, confidenceText, contactTitle, discoverContact, discoveryStats, domainText, findListings,
  FLAG_TEXT, OUTCOME_TEXT, percent, setCompanyDomain, statusText, stepName, stepTone, TYPE_TEXT,
  type ContactView, type Discovery, type DiscoveryStats, type ListingBrief,
} from "@/lib/contacts-api";

const toneIcon = {
  good: <CircleCheckIcon className="size-4 text-success" aria-hidden="true" />,
  quiet: <CircleMinusIcon className="size-4 text-muted-foreground" aria-hidden="true" />,
  bad: <CircleAlertIcon className="size-4 text-destructive" aria-hidden="true" />,
};

function message(problem: unknown, fallback: string) {
  return problem instanceof Error ? problem.message : fallback;
}

/** Operator tool: run the published-contacts search for one listing and see every step. */
export function ContactFinder() {
  const [query, setQuery] = useState("");
  const [listings, setListings] = useState<ListingBrief[] | null>(null);
  const [result, setResult] = useState<Discovery | null>(null);
  const [stats, setStats] = useState<DiscoveryStats | null>(null);
  const [pending, setPending] = useState("");
  const [error, setError] = useState("");

  const loadStats = useCallback(async () => {
    try {
      setStats(await discoveryStats(30));
    } catch (problem) {
      setError(message(problem, "Hit rates are unavailable."));
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void loadStats(), 0);
    return () => clearTimeout(timer);
  }, [loadStats]);

  async function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending("search");
    setError("");
    try {
      setListings(await findListings(query));
    } catch (problem) {
      setError(message(problem, "Listings are unavailable."));
    } finally {
      setPending("");
    }
  }

  async function discover(jobId: string) {
    setPending(jobId);
    setError("");
    try {
      setResult(await discoverContact(jobId));
      await loadStats();
    } catch (problem) {
      setError(message(problem, "The search could not run."));
    } finally {
      setPending("");
    }
  }

  return (
    <>
      <Card>
        <CardHeader>
          <CardTitle>Contact finder</CardTitle>
          <CardDescription>
            Runs the contact search for one listing and shows each step. Addresses come only from the listing, the
            employer&apos;s own site or the Pentalamp team. Nothing is guessed.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4 text-sm">
          <form onSubmit={search} className="flex flex-wrap gap-2">
            <Input
              aria-label="Employer name"
              placeholder="Employer name"
              minLength={2}
              maxLength={200}
              required
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              className="max-w-xs"
            />
            <Button type="submit" variant="outline" disabled={pending === "search"}>
              {pending === "search" ? "Searching…" : "Find listings"}
            </Button>
          </form>
          {error ? <p role="alert" className="text-destructive">{error}</p> : null}
          {listings && listings.length === 0 ? <p className="text-muted-foreground">No public listings for that employer.</p> : null}
          {listings && listings.length > 0 ? (
            <ul className="divide-y rounded-lg border">
              {listings.map((listing) => (
                <li key={listing.jobId} className="flex flex-wrap items-center justify-between gap-3 p-3">
                  <div>
                    <p className="font-medium">{listing.title}</p>
                    <p className="text-muted-foreground">
                      {listing.company}{listing.location ? ` · ${listing.location}` : ""}{listing.status === "CLOSED" ? " · closed" : ""}
                    </p>
                  </div>
                  <Button size="sm" disabled={pending !== ""} onClick={() => void discover(listing.jobId)}>
                    {pending === listing.jobId ? "Searching…" : "Find contact"}
                  </Button>
                </li>
              ))}
            </ul>
          ) : null}
          {result ? <Trace result={result} onDomainChanged={(domain, source) => setResult({ ...result, domain, domainSource: source })} /> : null}
        </CardContent>
      </Card>
      <HitRates stats={stats} />
    </>
  );
}

function Trace({ result, onDomainChanged }: { result: Discovery; onDomainChanged: (domain: string | null, source: string | null) => void }) {
  return (
    <section aria-label="Search result" className="space-y-4 rounded-lg border p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <p className="font-medium">{result.company}</p>
          <p className="text-muted-foreground">Domain: {domainText(result.domain, result.domainSource)}</p>
        </div>
        <div className="flex items-center gap-2">
          <Badge variant={result.outcome === "NEEDS_USER" ? "outline" : "secondary"}>{OUTCOME_TEXT[result.outcome]}</Badge>
          <span className="text-muted-foreground">{result.durationMs} ms</span>
        </div>
      </div>
      <ol className="space-y-2">
        {result.steps.map((step, index) => (
          <li key={step.step} className="flex gap-3">
            <span className="mt-0.5">{toneIcon[stepTone(step.status)]}</span>
            <div className="min-w-0 flex-1">
              <p className="font-medium">
                {index + 1}. {stepName(step.step)} <span className="font-normal text-muted-foreground">· {statusText(step.status)} · {step.ms} ms</span>
              </p>
              <p className="text-muted-foreground">{step.detail}</p>
            </div>
          </li>
        ))}
      </ol>
      {result.best ? (
        <div className="space-y-2">
          <p className="font-medium">Suggested</p>
          <ContactRow contact={result.best} />
          {result.others.length > 0 ? <p className="pt-2 font-medium">Also found</p> : null}
          {result.others.map((contact) => <ContactRow key={contact.id} contact={contact} />)}
        </div>
      ) : (
        <p className="text-muted-foreground">No published address. The candidate will be asked to add one they found themselves.</p>
      )}
      <DomainEditor key={result.runId} result={result} onChanged={onDomainChanged} />
    </section>
  );
}

function ContactRow({ contact }: { contact: ContactView }) {
  return (
    <div className="space-y-1 rounded-md bg-muted/40 p-3">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-medium">{contact.email}</span>
        {contact.badges.map((badge) => <Badge key={badge} variant="outline">{BADGE_TEXT[badge]}</Badge>)}
        {contact.flags.map((flag) => <Badge key={flag} variant="destructive">{FLAG_TEXT[flag]}</Badge>)}
      </div>
      <p className="text-muted-foreground">
        {contactTitle(contact)}{contact.name ? ` · ${TYPE_TEXT[contact.type].toLowerCase()}` : ""} · {confidenceText(contact.confidence)}
        {contact.fromThisListing ? " · in this listing" : ""}
      </p>
      {contact.evidence ? <p className="italic text-muted-foreground">“{contact.evidence}”</p> : null}
      <a className="inline-flex items-center gap-1 text-brand underline" href={contact.sourceUrl} target="_blank" rel="noreferrer">
        Where it was published <ExternalLinkIcon className="size-3" aria-hidden="true" />
      </a>
    </div>
  );
}

function DomainEditor({ result, onChanged }: { result: Discovery; onChanged: (domain: string | null, source: string | null) => void }) {
  const [value, setValue] = useState(result.domain ?? "");
  const [note, setNote] = useState("");
  const [saving, setSaving] = useState(false);

  async function run(action: () => Promise<{ domain: string | null; source: string | null }>, done: string) {
    setSaving(true);
    setNote("");
    try {
      const saved = await action();
      setValue(saved.domain ?? "");
      onChanged(saved.domain, saved.source);
      setNote(done);
    } catch (problem) {
      setNote(message(problem, "The domain could not be saved."));
    } finally {
      setSaving(false);
    }
  }

  return (
    <form
      className="flex flex-wrap items-center gap-2 border-t pt-3"
      onSubmit={(event) => {
        event.preventDefault();
        void run(() => setCompanyDomain(result.companyId, value), "Saved. Run the search again to use it.");
      }}
    >
      <label htmlFor={`domain-${result.companyId}`} className="text-muted-foreground">Employer&apos;s domain</label>
      <Input id={`domain-${result.companyId}`} className="max-w-56" placeholder="acme.com" maxLength={253} required value={value}
        onChange={(event) => setValue(event.target.value)} />
      <Button type="submit" size="sm" variant="outline" disabled={saving}>Set domain</Button>
      {result.domainSource === "OPERATOR" ? (
        <Button type="button" size="sm" variant="ghost" disabled={saving}
          onClick={() => void run(() => clearCompanyDomain(result.companyId), "Cleared. Pentalamp will work it out again.")}>
          Clear
        </Button>
      ) : null}
      {note ? <p role="status" className="w-full text-muted-foreground">{note}</p> : null}
    </form>
  );
}

function HitRates({ stats }: { stats: DiscoveryStats | null }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Contact search, last 30 days</CardTitle>
        <CardDescription>How often each step finds something, counted per run. No addresses are kept in these figures.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        {!stats ? (
          <div className="space-y-2" aria-hidden="true"><Skeleton className="h-4 w-2/3" /><Skeleton className="h-24 w-full" /></div>
        ) : stats.runs === 0 ? <p className="text-muted-foreground">No searches yet.</p> : (
          <>
            <p className="text-muted-foreground">
              {stats.runs} runs · {stats.found} found a contact · {stats.generic} an inbox only · {stats.needsUser} needed the candidate ·
              median {stats.p50Ms} ms, 95th percentile {stats.p95Ms} ms
            </p>
            <table className="w-full">
              <thead>
                <tr className="text-left text-muted-foreground">
                  <th className="py-1 font-normal">Step</th><th className="font-normal">Ran</th><th className="font-normal">Found</th>
                  <th className="font-normal">Skipped</th><th className="font-normal">Blocked</th><th className="font-normal">Failed</th>
                  <th className="font-normal">Hit rate</th>
                </tr>
              </thead>
              <tbody>
                {stats.steps.map((step) => (
                  <tr key={step.step} className="border-t">
                    <td className="py-1">{stepName(step.step)}</td><td>{step.ran}</td><td>{step.found}</td><td>{step.skipped}</td>
                    <td>{step.blocked}</td><td>{step.failed}</td><td>{step.ran === 0 ? "–" : percent(step.hitRate)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </CardContent>
    </Card>
  );
}
