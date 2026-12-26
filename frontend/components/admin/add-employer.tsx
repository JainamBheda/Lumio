"use client";

import { useState, type FormEvent } from "react";

import { BoardSearch } from "@/components/admin/board-search";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { createSource, discoverBoards, importSourceRegistry, type BoardDiscovery } from "@/lib/career-api";
import { sourceLabel } from "@/lib/job-search";

const emptySource = { company: "", provider: "LEVER", boardId: "", careersUrl: "", website: "", industry: "" };

/** Platforms an operator can add, with what their board identifier looks like. */
export const PLATFORMS: [string, string, string][] = [
  ["LEVER", "Lever", "Board, as in jobs.lever.co/acme"],
  ["GREENHOUSE", "Greenhouse", "Board, as in job-boards.greenhouse.io/acme"],
  ["ASHBY", "Ashby", "Board, as in jobs.ashbyhq.com/acme"],
  ["SMARTRECRUITERS", "SmartRecruiters", "Company, as in jobs.smartrecruiters.com/Acme"],
  ["WORKABLE", "Workable", "Account, as in apply.workable.com/acme"],
  ["RECRUITEE", "Recruitee", "Subdomain, as in acme.recruitee.com"],
  ["PERSONIO", "Personio", "Subdomain, as in acme.jobs.personio.de, or the full .com host"],
  ["WORKDAY", "Workday (unofficial)", "Host and site, as in acme.wd3.myworkdayjobs.com/External"],
  ["KEKA", "Keka", "Subdomain, as in acme.keka.com/careers"],
  ["ZOHO_RECRUIT", "Zoho Recruit", "Host, as in acme.zohorecruit.in"],
  ["ORACLE", "Oracle Recruiting", "Host and site, as in acme.fa.us2.oraclecloud.com/CX_1"],
  ["JOBICY", "Jobicy feed", "A region such as india, or all"],
  ["REMOTE_OK", "Remote OK feed", "all"],
  ["ADZUNA", "Adzuna search (needs keys)", "all, keywords, or keywords@city"],
  ["JOOBLE", "Jooble search (needs a key)", "all, keywords, or keywords@city"],
  ["CAREERS_PAGE", "Company careers page", "The page address"],
];

const boardHint = (provider: string) => PLATFORMS.find(([value]) => value === provider)?.[2] ?? "Board identifier";
const summaryClass = "cursor-pointer font-medium";

/** Step 1 of getting jobs: name an employer and paste its careers page. Everything else is folded below. */
export function AddEmployer({ onAdded }: { onAdded: () => void }) {
  const [lookup, setLookup] = useState({ company: "", careersUrl: "" });
  const [found, setFound] = useState<BoardDiscovery | null>(null);
  const [form, setForm] = useState(emptySource);
  const [pending, setPending] = useState("");
  const [message, setMessage] = useState("");

  async function run(key: string, action: () => Promise<string>) {
    setPending(key);
    setMessage("");
    try {
      setMessage(await action());
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "That couldn't be completed.");
    } finally {
      setPending("");
    }
  }

  const added = (company: string, policyStatus: string) => {
    onAdded();
    return policyStatus === "APPROVED"
      ? `${company} added. Its jobs arrive with the next sync.`
      : `${company} added. Approve it under Needs approval below to get its jobs.`;
  };

  function find(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFound(null);
    void run("find", async () => {
      const result = await discoverBoards(lookup.careersUrl);
      setFound(result);
      return result.candidates.some((candidate) => candidate.postings !== null) ? "" : "No jobs could be read from that page.";
    });
  }

  function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void run("add", async () => {
      const created = await createSource(form);
      setForm(emptySource);
      return added(created.company, created.policyStatus);
    });
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>1. Add an employer</CardTitle>
        <CardDescription>Paste the page where they list their jobs. Pentalamp finds the job board behind it.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        <form onSubmit={find} className="grid gap-2 sm:grid-cols-[1fr_2fr_auto]">
          <Input required maxLength={200} aria-label="Employer's name" placeholder="Employer's name" value={lookup.company} onChange={(e) => setLookup({ ...lookup, company: e.target.value })} />
          <Input required type="url" aria-label="Careers page address" placeholder="https://company.com/careers" value={lookup.careersUrl} onChange={(e) => setLookup({ ...lookup, careersUrl: e.target.value })} />
          <Button type="submit" disabled={pending !== ""}>{pending === "find" ? "Reading the page…" : "Find jobs"}</Button>
        </form>
        {pending === "find" ? <p className="text-muted-foreground">This can take a minute when job pages are read one by one.</p> : null}
        {message ? <p role="status">{message}</p> : null}
        {found ? (
          <div className="space-y-2">
            {found.candidates.map((candidate) => (
              <div key={`${candidate.provider}-${candidate.boardId}`} className="flex flex-wrap items-center gap-3 rounded-lg border p-3">
                <p className="min-w-0 flex-1 break-all">
                  <span className="font-medium">{sourceLabel(candidate.provider)}</span> · {candidate.boardId} ·{" "}
                  {candidate.postings !== null
                    ? `${candidate.postings} open jobs${candidate.indiaPostings === null ? "" : `, ${candidate.indiaPostings} in India or open to India`}`
                    : candidate.error}
                </p>
                {candidate.postings !== null ? (
                  <Button size="sm" disabled={pending !== "" || !lookup.company.trim()} onClick={() => void run("add", async () => {
                    const created = await createSource({ company: lookup.company.trim(), provider: candidate.provider, boardId: candidate.boardId, careersUrl: found.pageUrl });
                    return added(created.company, created.policyStatus);
                  })}>Add</Button>
                ) : null}
              </div>
            ))}
            {found.note ? <p className="text-muted-foreground">{found.note}</p> : null}
          </div>
        ) : null}

        <div className="space-y-3 border-t pt-4">
          <p className="text-muted-foreground">Other ways to add employers</p>
          <details>
            <summary className={summaryClass}>Let Pentalamp search the web for many at once</summary>
            <div className="mt-3"><BoardSearch onChanged={onAdded} /></div>
          </details>
          <details>
            <summary className={summaryClass}>Add the employers that come with Pentalamp</summary>
            <div className="mt-3 flex flex-wrap items-center gap-3">
              <p className="min-w-0 flex-1 text-muted-foreground">Its checked list of job boards. Ones you already have are skipped.</p>
              <Button size="sm" variant="outline" disabled={pending !== ""} onClick={() => void run("import", async () => {
                const result = await importSourceRegistry();
                onAdded();
                return `${result.added} added, ${result.skipped} skipped.`;
              })}>{pending === "import" ? "Adding…" : "Add the list"}</Button>
            </div>
          </details>
          <details>
            <summary className={summaryClass}>Enter a job board or feed by hand</summary>
            <form onSubmit={add} className="mt-3 grid gap-3 sm:grid-cols-2">
              <Input required maxLength={200} aria-label="Company name" placeholder="Company name (for a feed, the feed's name)" value={form.company} onChange={(e) => setForm({ ...form, company: e.target.value })} />
              <select aria-label="Platform" className="h-9 rounded-lg border border-input bg-card px-3" value={form.provider} onChange={(e) => setForm({ ...form, provider: e.target.value })}>
                {PLATFORMS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
              <Input required maxLength={180} aria-label="Board identifier" placeholder={boardHint(form.provider)} value={form.boardId} onChange={(e) => setForm({ ...form, boardId: e.target.value })} />
              <Input type="url" aria-label="Careers page URL" placeholder="Careers page (optional)" value={form.careersUrl} onChange={(e) => setForm({ ...form, careersUrl: e.target.value })} />
              <Input type="url" aria-label="Company website" placeholder="Company website (optional)" value={form.website} onChange={(e) => setForm({ ...form, website: e.target.value })} />
              <Input maxLength={120} aria-label="Industry" placeholder="Industry (optional)" value={form.industry} onChange={(e) => setForm({ ...form, industry: e.target.value })} />
              <div className="sm:col-span-2"><Button type="submit" size="sm" disabled={pending !== ""}>Add</Button></div>
            </form>
          </details>
        </div>
      </CardContent>
    </Card>
  );
}
