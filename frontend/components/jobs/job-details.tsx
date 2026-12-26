"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";

import { CompanyLogo } from "@/components/app/company-logo";
import { ErrorState } from "@/components/common/error-state";
import { LoadingPanel } from "@/components/common/loading-panel";
import { PageHeader } from "@/components/common/page-header";
import { ReportListing } from "@/components/jobs/report-listing";
import { TailoredCvCard } from "@/components/jobs/tailored-cv-card";
import { AutoApplyButton } from "@/components/outreach/auto-apply";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import {
  companyContacts, companySizeText, createApplication, getJob, getJobAnalysis, headquartersText, reportContact, saveJob,
  submitFeedback, unsaveJob, wikidataUrl,
  type CompanyFacts, type Job, type JobAnalysis, type JobDetail, type PublicContact,
} from "@/lib/career-api";
import { attribution, freshness } from "@/lib/job-search";
import { eligibilityLabel, resultLabel, ruleLabel, scoreLabel } from "@/lib/match-labels";
import { pageCache } from "@/lib/page-cache";

const text = (problem: unknown, fallback: string) => problem instanceof Error ? problem.message : fallback;

export function JobDetails({ id }: { id: string }) {
  const router = useRouter();
  const key = `job:${id}`;
  const [value, setValue] = useState<JobDetail | null>(() => pageCache.get<JobDetail>(key));
  const [analysis, setAnalysis] = useState<JobAnalysis | null>(null);
  const [contacts, setContacts] = useState<PublicContact[]>([]);
  const [error, setError] = useState("");
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState("");

  useEffect(() => {
    let active = true;
    pageCache.load(key, () => getJob(id)).then((detail) => {
      if (!active) return;
      setValue(detail);
      // Extras: the page is complete without them, so a failure leaves them out.
      getJobAnalysis(id).then((facts) => { if (active) setAnalysis(facts); }).catch(() => undefined);
      companyContacts(detail.job.company).then((people) => { if (active) setContacts(people); }).catch(() => undefined);
    }).catch((problem: unknown) => { if (active) setError(text(problem, "Couldn't load this job.")); });
    return () => { active = false; };
  }, [id, key]);

  async function run(action: () => Promise<void>, fallback: string) {
    setPending(true);
    setMessage("");
    try {
      await action();
    } catch (problem) {
      setMessage(text(problem, fallback));
    } finally {
      setPending(false);
    }
  }

  if (error) {
    return <ErrorState title="Job unavailable" description={error}
      retry={<Button asChild variant="outline"><Link href="/jobs">Back to jobs</Link></Button>} />;
  }
  if (!value) return <LoadingPanel />;

  const { job } = value;
  const closed = job.status === "CLOSED";
  const toggleSaved = () => run(async () => {
    if (job.saved) await unsaveJob(id); else await saveJob(id);
    const next = { ...value, job: { ...job, saved: !job.saved } };
    pageCache.remember(key, next);
    setValue(next);
  }, "Couldn't save this job.");
  const track = () => run(async () => {
    await createApplication(id);
    router.push("/applications");
  }, "Couldn't add the application.");

  return (
    <div className="space-y-6">
      <div className="space-y-4">
        <PageHeader eyebrow={closed ? "Listing closed" : undefined} title={job.title}
          description={[job.company, job.location, freshness(job).label].filter(Boolean).join(" · ")} />
        <div className="flex flex-wrap items-center gap-2">
          <AutoApplyButton job={{ id, title: job.title, company: job.company, status: job.status, hasContact: value.hasContact === true }} />
          {closed ? null : (
            <Button variant="outline" asChild><a href={job.applyUrl} target="_blank" rel="noreferrer">Apply on their site</a></Button>
          )}
          <Button variant="ghost" disabled={pending || closed} onClick={() => void toggleSaved()}>{job.saved ? "Unsave" : "Save job"}</Button>
          <Button variant="ghost" disabled={pending} onClick={() => void track()}>Track application</Button>
        </div>
        {value.hasContact && !closed ? (
          <p className="text-sm text-muted-foreground">This employer publishes a hiring address, so an email can reach them.</p>
        ) : null}
        {message ? <p role="status" className="text-sm text-muted-foreground">{message}</p> : null}
      </div>
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_20rem]">
        {/* First on a phone, beside the description on a wider screen. */}
        <div className="space-y-4 lg:order-2">
          <FitOverview job={job} />
          <EmployerCard job={job} facts={value.company ?? null} />
        </div>
        <div className="space-y-4">
          <Card>
            <CardHeader><CardTitle>About the job</CardTitle></CardHeader>
            <CardContent className="space-y-4">
              {value.compensation ? <p className="text-sm font-medium">Pay stated by the employer: {value.compensation}</p> : null}
              <p className="text-sm leading-7 whitespace-pre-wrap">{value.description || "The source did not provide a description."}</p>
              {analysis ? <Extracted analysis={analysis} /> : null}
            </CardContent>
          </Card>
          <TailoredCvCard jobId={id} />
          {contacts.length > 0 ? <Contacts contacts={contacts} onMessage={setMessage} /> : null}
          <Rating jobId={id} />
        </div>
      </div>
    </div>
  );
}

/** Whether the job suits the candidate: the verdict first, the reasoning one click away. */
function FitOverview({ job }: { job: Job }) {
  return (
    <Card>
      <CardHeader><CardTitle>Fit overview</CardTitle></CardHeader>
      <CardContent className="space-y-4 text-sm">
        <div>
          <p className="font-medium">{eligibilityLabel(job.eligibility)}</p>
          <p className="text-muted-foreground">{scoreLabel(job.compatibilityScore)}</p>
        </div>
        <ul className="space-y-1">
          {job.eligibilityChecks.map((check) => (
            <li key={check.rule} className="flex justify-between gap-3">
              <span>{ruleLabel(check.rule)}</span>
              <span className={check.stated ? "font-medium" : "text-muted-foreground"}>{resultLabel(check.result, check.stated)}</span>
            </li>
          ))}
        </ul>
        {job.matchedSkills.length ? <p>Skills you have: {job.matchedSkills.join(", ")}</p> : null}
        {job.missingSkills.length ? <p>Not found in your resume: {job.missingSkills.join(", ")}</p> : null}
        <details>
          <summary className="cursor-pointer text-muted-foreground">How this was worked out</summary>
          <div className="mt-3 space-y-4">
            <ul className="space-y-2">
              {job.eligibilityChecks.map((check) => (
                <li key={check.rule}>
                  <p className="font-medium">{ruleLabel(check.rule)}</p>
                  <p className="text-muted-foreground">{check.reason}</p>
                  {check.evidence ? <p className="text-xs text-muted-foreground">Listing says: “{check.evidence}”</p> : null}
                </li>
              ))}
            </ul>
            <div>
              <p className="font-medium">Your preferences</p>
              <ul>
                {job.preferenceChecks.map((item) => (
                  <li key={item.preference}>{ruleLabel(item.preference)}: {resultLabel(item.result)}</li>
                ))}
              </ul>
              <p className="text-xs text-muted-foreground">Preferences never affect eligibility.</p>
            </div>
            <div>
              <p className="font-medium">The estimate</p>
              <p className="text-muted-foreground">{job.compatibilityExplanation}</p>
              {job.compatibilityScore !== null ? (
                <ul>{job.scoreBreakdown.map((part) => <li key={part.name}>{part.name}: {part.percent}%</li>)}</ul>
              ) : null}
              {job.missingData.length ? (
                <ul className="mt-1 text-xs text-muted-foreground">{job.missingData.map((item) => <li key={item}>{item}</li>)}</ul>
              ) : null}
            </div>
          </div>
        </details>
      </CardContent>
    </Card>
  );
}

/** The employer (headquarters and size only when Wikidata states them for its site) and where the listing came from. */
function EmployerCard({ job, facts }: { job: Job; facts: CompanyFacts | null }) {
  const headquarters = headquartersText(facts);
  const size = companySizeText(facts);
  const source = attribution(job);
  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-3">
          <CompanyLogo company={job.company} companyId={job.companyId} hasLogo={job.companyLogo} />
          <CardTitle>{job.company}</CardTitle>
        </div>
      </CardHeader>
      <CardContent className="space-y-2 text-sm">
        {facts?.website ? (
          <p><a className="link-brand" href={facts.website} target="_blank" rel="noreferrer">Employer website</a></p>
        ) : null}
        {headquarters ? <p>Headquarters: {headquarters}</p> : null}
        {size ? <p>Size: {size}</p> : null}
        {facts?.wikidataId && (headquarters || size) ? (
          <p className="text-xs text-muted-foreground">
            Headquarters and size from{" "}
            <a className="underline" href={wikidataUrl(facts.wikidataId)} target="_blank" rel="noreferrer">Wikidata</a>, matched by the employer&apos;s website.
          </p>
        ) : null}
        <div className="space-y-2 border-t pt-3 text-muted-foreground">
          <p>
            {job.source === "USER_SUBMITTED" ? "Your own link" : source.credit.replace(/^./, (letter) => letter.toUpperCase())}
            {job.workMode === "UNKNOWN" ? "" : ` · ${job.workMode.toLowerCase()}`}
          </p>
          <p><a className="link-brand" href={source.href} target="_blank" rel="noreferrer">{source.linkLabel}</a></p>
          <ReportListing jobId={job.id} />
        </div>
      </CardContent>
    </Card>
  );
}

/** The requirements fixed rules read from the description, with the words they came from. */
function Extracted({ analysis }: { analysis: JobAnalysis }) {
  const { experience, salary } = analysis;
  const names = (skills: { value: string }[]) => skills.map((skill) => skill.value).join(", ");
  return (
    <details className="border-t pt-3 text-sm">
      <summary className="cursor-pointer text-muted-foreground">What Pentalamp read from this listing</summary>
      <div className="mt-2 space-y-2">
        <p>{experience
          ? `Experience: ${experience.minimumYears} years${experience.maximumYears ? ` to ${experience.maximumYears} years` : " or more"} (“${experience.evidence}”)`
          : "Experience is not stated clearly."}</p>
        <p>{analysis.requiredSkills.length ? `Required skills: ${names(analysis.requiredSkills)}` : "No required skills were found."}</p>
        {analysis.preferredSkills.length ? <p>Preferred skills: {names(analysis.preferredSkills)}</p> : null}
        {analysis.mentionedSkills.length ? <p>Also mentioned: {names(analysis.mentionedSkills)}</p> : null}
        <p>{salary ? `Salary: ${salary.value} (“${salary.evidence}”)` : "Salary is not stated."}</p>
        <p className="text-xs text-muted-foreground">Read by fixed rules, so check the listing before relying on it.</p>
      </div>
    </details>
  );
}

/** Contacts the Pentalamp team recorded from a public page. */
function Contacts({ contacts, onMessage }: { contacts: PublicContact[]; onMessage: (message: string) => void }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Public hiring contacts</CardTitle>
        <p className="text-sm text-muted-foreground">Recorded from public pages, with the page linked. Nothing is guessed.</p>
      </CardHeader>
      <CardContent className="space-y-3">
        {contacts.map((contact) => (
          <div key={contact.id} className="rounded-lg border p-3 text-sm">
            <p className="font-medium">{contact.displayName || contact.role || "Public company contact"}</p>
            {contact.publicEmail ? <p className="break-all">{contact.publicEmail}</p> : null}
            {contact.publicProfileUrl ? <a className="link-brand" href={contact.publicProfileUrl} target="_blank" rel="noreferrer">Public profile</a> : null}
            <p className="text-xs text-muted-foreground">
              Checked {new Date(contact.verifiedAt).toLocaleDateString()} · confidence {Math.round(contact.confidence * 100)}%
            </p>
            {contact.evidenceNote ? <p className="text-xs">{contact.evidenceNote}</p> : null}
            <a className="link-brand text-xs" href={contact.sourceUrl} target="_blank" rel="noreferrer">Where it was published</a>
            <button type="button" className="ml-3 text-xs text-muted-foreground underline"
              onClick={() => void reportContact(contact.id, "REMOVAL")
                .then(() => onMessage("Report sent. An operator will review this contact."))
                .catch(() => onMessage("The report could not be sent."))}>
              Report or ask to remove
            </button>
          </div>
        ))}
      </CardContent>
    </Card>
  );
}

function Rating({ jobId }: { jobId: string }) {
  const [rating, setRating] = useState(5);
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState("");
  async function send() {
    setPending(true);
    try {
      await submitFeedback({ category: "MATCH_QUALITY", rating, jobId });
      setMessage("Thanks. Your rating was recorded.");
    } catch (problem) {
      setMessage(text(problem, "Couldn't save your rating."));
    } finally {
      setPending(false);
    }
  }
  return (
    <div className="flex flex-wrap items-center gap-3 px-1 text-sm text-muted-foreground">
      <label htmlFor="match-rating">Was this match useful?</label>
      <select id="match-rating" className="h-9 rounded-lg border border-input bg-card px-3 text-foreground" value={rating}
        onChange={(event) => setRating(Number(event.target.value))}>
        {[5, 4, 3, 2, 1].map((value) => <option key={value} value={value}>{value} of 5</option>)}
      </select>
      <Button size="sm" variant="outline" disabled={pending} onClick={() => void send()}>Send rating</Button>
      {message ? <p role="status">{message}</p> : null}
    </div>
  );
}
